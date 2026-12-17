// Axon for Mac: the video player. It runs mpv (a free player that plays every format) as a separate
// window and talks to it over mpv's own control socket: it asks mpv to report where it is up to, and
// tells it which file to load. Nothing here depends on Tauri, so it can be tested on its own.
use std::fs::File;
use std::io::{BufRead, BufReader, Write};
use std::os::unix::net::UnixStream;
use std::path::{Path, PathBuf};
use std::process::{Child, Command, Stdio};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

/// What the player tells the app.
#[derive(Clone, Debug, PartialEq)]
pub enum Ev {
    /// A file opened and is about to play.
    Loaded,
    /// Where it is up to (at most once a second, and straight away when paused or resumed).
    Pos { t: f64, d: f64, paused: bool },
    /// The file played to its end.
    Eof,
    /// The file couldn't be opened or played.
    Error(String),
    /// The player window was closed (or mpv stopped).
    Closed,
}

pub type Cb = Arc<dyn Fn(Ev) + Send + Sync>;

pub struct Session {
    child: Child,
    writer: Arc<Mutex<UnixStream>>,
    sock: PathBuf,
}

// ---------------------------------------------------------------- a little JSON, enough for mpv's messages

/// A string as a JSON string, quotes included.
pub fn json_str(s: &str) -> String {
    let mut o = String::with_capacity(s.len() + 2);
    o.push('"');
    for c in s.chars() {
        match c {
            '"' => o.push_str("\\\""),
            '\\' => o.push_str("\\\\"),
            '\n' => o.push_str("\\n"),
            '\r' => o.push_str("\\r"),
            '\t' => o.push_str("\\t"),
            c if (c as u32) < 0x20 => o.push_str(&format!("\\u{:04x}", c as u32)),
            c => o.push(c),
        }
    }
    o.push('"');
    o
}

/// The raw text of `"key":value` in one line of JSON (a string keeps its quotes).
fn raw_value<'a>(line: &'a str, key: &str) -> Option<&'a str> {
    let pat = format!("\"{}\":", key);
    let i = line.find(&pat)? + pat.len();
    let rest = line[i..].trim_start();
    if rest.starts_with('"') {
        let b = rest.as_bytes();
        let mut j = 1;
        while j < b.len() {
            if b[j] == b'\\' {
                j += 2;
                continue;
            }
            if b[j] == b'"' {
                return Some(&rest[..=j]);
            }
            j += 1;
        }
        None
    } else {
        let end = rest.find(|c| c == ',' || c == '}').unwrap_or(rest.len());
        Some(rest[..end].trim())
    }
}

fn unquote(s: &str) -> String {
    let s = s.trim();
    let inner = s.strip_prefix('"').and_then(|x| x.strip_suffix('"')).unwrap_or(s);
    let mut o = String::with_capacity(inner.len());
    let mut it = inner.chars();
    while let Some(c) = it.next() {
        if c != '\\' {
            o.push(c);
            continue;
        }
        match it.next() {
            Some('n') => o.push('\n'),
            Some('t') => o.push('\t'),
            Some('r') => o.push('\r'),
            Some(x) => o.push(x),
            None => {}
        }
    }
    o
}

// ---------------------------------------------------------------- reading mpv's messages

struct Reader {
    t: f64,
    d: f64,
    paused: bool,
    last_emit: Instant,
    eof_sent: bool,
}

impl Reader {
    fn new() -> Reader {
        Reader { t: 0.0, d: 0.0, paused: false, last_emit: Instant::now() - Duration::from_secs(5), eof_sent: false }
    }

    /// One line from mpv in, the events it means out.
    fn line(&mut self, line: &str, out: &mut Vec<Ev>) {
        let event = match raw_value(line, "event") {
            Some(e) => unquote(e),
            None => return, // an answer to one of our commands
        };
        match event.as_str() {
            "file-loaded" => {
                self.eof_sent = false;
                out.push(Ev::Loaded);
            }
            "end-file" => {
                let reason = raw_value(line, "reason").map(unquote).unwrap_or_default();
                if reason == "error" {
                    let why = raw_value(line, "file_error").map(unquote).unwrap_or_default();
                    out.push(Ev::Error(if why.is_empty() { "mpv couldn't play that".to_string() } else { why }));
                } else if reason == "eof" && !self.eof_sent {
                    self.eof_sent = true;
                    out.push(Ev::Eof);
                }
            }
            "property-change" => {
                let name = raw_value(line, "name").map(unquote).unwrap_or_default();
                let data = raw_value(line, "data").unwrap_or("null");
                let mut changed = false;
                let mut now = false;
                match name.as_str() {
                    "time-pos" => {
                        if let Ok(v) = data.parse::<f64>() {
                            self.t = v;
                            changed = true;
                        }
                    }
                    "duration" => {
                        if let Ok(v) = data.parse::<f64>() {
                            self.d = v;
                            changed = true;
                        }
                    }
                    "pause" => {
                        let p = data == "true";
                        if p != self.paused {
                            self.paused = p;
                            changed = true;
                            now = true;
                        }
                    }
                    "eof-reached" => {
                        if data == "true" && !self.eof_sent {
                            self.eof_sent = true;
                            out.push(Ev::Eof);
                        }
                    }
                    _ => {}
                }
                if changed && (now || self.last_emit.elapsed() >= Duration::from_millis(1000)) {
                    self.last_emit = Instant::now();
                    out.push(Ev::Pos { t: self.t, d: self.d, paused: self.paused });
                }
            }
            _ => {}
        }
    }
}

// ---------------------------------------------------------------- the player

fn tail(path: &Path, n: usize) -> String {
    let text = std::fs::read_to_string(path).unwrap_or_default();
    let lines: Vec<&str> = text.lines().filter(|l| !l.trim().is_empty()).collect();
    lines[lines.len().saturating_sub(n)..].join(" / ")
}

impl Session {
    /// Starts mpv on `url` (from `start` seconds) and begins listening to it.
    /// `exe` is mpv's program, `dir` a folder for its control socket and log.
    pub fn start(exe: &Path, dir: &Path, url: &str, title: &str, start: f64, cb: Cb) -> Result<Session, String> {
        std::fs::create_dir_all(dir).map_err(|e| format!("Couldn't prepare the player: {e}"))?;
        let sock = dir.join(format!("mpv-{}.sock", std::process::id()));
        let _ = std::fs::remove_file(&sock);
        let log_path = dir.join("mpv.log");
        let log = File::create(&log_path).map_err(|e| format!("Couldn't write the player's log: {e}"))?;
        let log2 = log.try_clone().map_err(|e| e.to_string())?;

        let mut cmd = Command::new(exe);
        cmd.arg("--no-config")
            .arg(format!("--input-ipc-server={}", sock.display()))
            .arg("--force-window=yes")
            .arg("--keep-open=yes")
            .arg(format!("--title={}", title.replace('$', "$$")))
            .arg(format!("--force-media-title={}", title))
            .arg("--ytdl=no")
            .arg("--hwdec=auto-safe")
            .arg("--autofit=80%x80%")
            .arg("--alang=en,eng,orig")
            .arg("--slang=en,eng")
            .arg("--sub-auto=fuzzy")
            .arg("--cache=yes")
            .arg("--demuxer-max-bytes=300MiB")
            .arg("--demuxer-readahead-secs=90")
            .arg("--save-position-on-quit=no")
            .arg("--msg-level=all=warn");
        if start > 1.0 {
            cmd.arg(format!("--start={:.3}", start));
        }
        cmd.arg("--").arg(url);
        cmd.stdin(Stdio::null()).stdout(Stdio::from(log)).stderr(Stdio::from(log2));
        let mut child = cmd.spawn().map_err(|e| format!("Couldn't start the player: {e}"))?;

        // Wait for its control socket (or for it to give up).
        let t0 = Instant::now();
        let stream = loop {
            if let Ok(Some(status)) = child.try_wait() {
                let why = tail(&log_path, 4);
                return Err(format!("The player stopped straight away ({status}). {why}"));
            }
            if sock.exists() {
                if let Ok(s) = UnixStream::connect(&sock) {
                    break s;
                }
            }
            if t0.elapsed() > Duration::from_secs(20) {
                let _ = child.kill();
                let _ = child.wait();
                return Err(format!("The player didn't start in time. {}", tail(&log_path, 4)));
            }
            std::thread::sleep(Duration::from_millis(60));
        };

        let reader_stream = stream.try_clone().map_err(|e| e.to_string())?;
        let writer = Arc::new(Mutex::new(stream));
        {
            let mut w = writer.lock().unwrap();
            for (i, p) in ["time-pos", "duration", "pause", "eof-reached"].iter().enumerate() {
                let _ = writeln!(w, "{{\"command\":[\"observe_property\",{},\"{}\"]}}", i + 1, p);
            }
            let _ = w.flush();
        }
        std::thread::spawn(move || {
            let mut rd = Reader::new();
            let mut lines = BufReader::new(reader_stream).lines();
            let mut out = Vec::new();
            while let Some(Ok(line)) = lines.next() {
                out.clear();
                rd.line(&line, &mut out);
                for ev in out.drain(..) {
                    cb(ev);
                }
            }
            cb(Ev::Closed);
        });
        Ok(Session { child, writer, sock })
    }

    fn send(&self, json: &str) -> Result<(), String> {
        let mut w = self.writer.lock().map_err(|_| "player busy".to_string())?;
        writeln!(w, "{}", json).map_err(|e| format!("The player isn't answering: {e}"))?;
        w.flush().map_err(|e| e.to_string())
    }

    /// Plays another file in the same window.
    pub fn load(&self, url: &str, title: &str, start: f64) -> Result<(), String> {
        self.send(&format!("{{\"command\":[\"set_property\",\"force-media-title\",{}]}}", json_str(title)))?;
        self.send(&format!(
            "{{\"command\":[\"loadfile\",{},\"replace\",-1,\"start={:.3}\"]}}",
            json_str(url),
            if start > 1.0 { start } else { 0.0 }
        ))
    }

    /// A line of text on the picture.
    pub fn osd(&self, text: &str) -> Result<(), String> {
        self.send(&format!("{{\"command\":[\"show-text\",{},6000]}}", json_str(text)))
    }

    pub fn alive(&mut self) -> bool {
        matches!(self.child.try_wait(), Ok(None))
    }

    /// Closes the player (politely, then firmly) and tidies up.
    pub fn stop(&mut self) {
        let _ = self.send("{\"command\":[\"quit\"]}");
        let t0 = Instant::now();
        while t0.elapsed() < Duration::from_millis(1500) {
            if let Ok(Some(_)) = self.child.try_wait() {
                break;
            }
            std::thread::sleep(Duration::from_millis(50));
        }
        if let Ok(None) = self.child.try_wait() {
            let _ = self.child.kill();
        }
        let _ = self.child.wait();
        let _ = std::fs::remove_file(&self.sock);
    }

    /// After it has quit by itself: collect the process.
    pub fn reap(&mut self) {
        let _ = self.child.wait();
        let _ = std::fs::remove_file(&self.sock);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn feed(lines: &[&str]) -> Vec<Ev> {
        let mut r = Reader::new();
        let mut out = Vec::new();
        for l in lines {
            r.line(l, &mut out);
        }
        out
    }

    #[test]
    fn loaded_and_positions() {
        let ev = feed(&[
            r#"{"event":"file-loaded"}"#,
            r#"{"event":"property-change","id":2,"name":"duration","data":3600.5}"#,
            r#"{"event":"property-change","id":1,"name":"time-pos","data":12.25}"#,
        ]);
        assert_eq!(ev[0], Ev::Loaded);
        // the duration comes straight after the first position is allowed; only one position per second
        assert!(ev.iter().any(|e| matches!(e, Ev::Pos { t, d, .. } if (*t - 12.25).abs() < 1e-9 || (*d - 3600.5).abs() < 1e-9)));
    }

    #[test]
    fn pause_is_immediate() {
        let mut r = Reader::new();
        let mut out = Vec::new();
        r.line(r#"{"event":"property-change","id":1,"name":"time-pos","data":5.0}"#, &mut out);
        out.clear();
        r.line(r#"{"event":"property-change","id":3,"name":"pause","data":true}"#, &mut out);
        assert!(matches!(out.as_slice(), [Ev::Pos { paused: true, .. }]));
    }

    #[test]
    fn errors_and_eof() {
        let ev = feed(&[r#"{"event":"end-file","reason":"error","file_error":"loading failed"}"#]);
        assert_eq!(ev, vec![Ev::Error("loading failed".to_string())]);
        let ev = feed(&[r#"{"event":"property-change","id":4,"name":"eof-reached","data":true}"#, r#"{"event":"end-file","reason":"eof"}"#]);
        assert_eq!(ev, vec![Ev::Eof]); // only once
        assert!(feed(&[r#"{"event":"end-file","reason":"stop"}"#]).is_empty());
        assert!(feed(&[r#"{"error":"success","data":null,"request_id":0}"#]).is_empty());
    }

    #[test]
    fn json_roundtrip() {
        assert_eq!(json_str("a\"b\\c\nd"), "\"a\\\"b\\\\c\\nd\"");
        assert_eq!(unquote(&json_str("S1E2 \"x\" \\ y")), "S1E2 \"x\" \\ y");
        let line = r#"{"event":"end-file","reason":"error","file_error":"a \"quoted\" thing"}"#;
        assert_eq!(unquote(raw_value(line, "file_error").unwrap()), "a \"quoted\" thing");
    }
}
