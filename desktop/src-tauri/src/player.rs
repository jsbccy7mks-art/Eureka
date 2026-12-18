// Axon for Mac: the video player. It runs mpv (a free player that plays every format) as a separate
// window and talks to it over mpv's own control socket: it asks mpv to report where it is up to, and
// tells it which file to load. Nothing here depends on Tauri, so it can be tested on its own.
use std::collections::HashMap;
use std::fs::File;
use std::io::{BufRead, BufReader, Write};
use std::os::unix::net::UnixStream;
use std::path::{Path, PathBuf};
use std::process::{Child, Command, Stdio};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

/// Where the subtitle font (Inter, as on the TV) is kept, given to mpv as its fonts folder. Set by the app before
/// each play; the build's own tests set it from the environment.
static FONTS: Mutex<Option<PathBuf>> = Mutex::new(None);

pub fn set_fonts_dir(p: Option<PathBuf>) {
    if let Ok(mut g) = FONTS.lock() {
        *g = p;
    }
}

pub fn fonts_dir() -> Option<PathBuf> {
    if let Some(p) = FONTS.lock().ok().and_then(|g| g.clone()) {
        return Some(p);
    }
    std::env::var("AXON_FONTS_DIR").ok().filter(|s| !s.is_empty()).map(PathBuf::from)
}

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
    /// mpv reported a change to something the page shows (tracks, subtitle delay, picture details…):
    /// mpv's own one-line JSON, passed on as it is.
    Prop(String),
}

/// What the page can ask mpv to change. Anything else is refused: the page is a website, so it only
/// gets the handful of things the player's own controls need.
#[derive(Clone, Debug, PartialEq)]
pub enum Arg {
    Str(String),
    Num(f64),
    Bool(bool),
}

/// Things mpv is asked to tell us about, besides where it is up to (the page's track menus and the
/// Stream info panel read these).
pub(crate) const WATCHED: &[&str] = &[
    "track-list", "aid", "sid", "sub-delay", "video-params", "video-codec", "hwdec-current", "audio-codec-name", "audio-params",
    "estimated-vf-fps", "video-bitrate", "audio-bitrate", "frame-drop-count", "decoder-frame-drop-count", "demuxer-cache-duration",
];
/// The ones that change all the time: passed on once a second at most.
const NOISY: &[&str] = &["estimated-vf-fps", "video-bitrate", "audio-bitrate", "frame-drop-count", "decoder-frame-drop-count", "demuxer-cache-duration"];

const SETTABLE: &[&str] = &[
    "pause", "sid", "aid", "sub-delay", "audio-delay", "volume", "mute", "speed", "sub-visibility",
    "sub-font-size", "sub-color", "sub-font", "sub-pos", "sub-border-style", "sub-border-size", "sub-border-color",
    "sub-shadow-offset", "sub-shadow-color", "sub-back-color", "sub-scale",
];
const ADDABLE: &[&str] = &["sub-delay", "audio-delay", "volume"];
const CYCLABLE: &[&str] = &["pause", "mute"];
const SEEK_MODES: &[&str] = &["absolute", "relative", "absolute+exact", "relative+exact", "absolute-percent"];
const LOAD_FLAGS: &[&str] = &["select", "auto", "cached"];

fn text<'a>(a: &'a Arg, what: &str, max: usize) -> Result<&'a str, String> {
    match a {
        Arg::Str(s) if s.chars().count() <= max && !s.chars().any(|c| (c as u32) < 0x20) => Ok(s),
        _ => Err(format!("Not allowed: {what}")),
    }
}

fn num(a: &Arg, what: &str) -> Result<f64, String> {
    match a {
        Arg::Num(n) if n.is_finite() && n.abs() < 1e9 => Ok(*n),
        _ => Err(format!("Not allowed: {what}")),
    }
}

fn value(a: &Arg) -> Result<String, String> {
    Ok(match a {
        Arg::Str(_) => json_str(text(a, "value", 200)?),
        Arg::Num(_) => fmt_num(num(a, "value")?),
        Arg::Bool(b) => b.to_string(),
    })
}

pub(crate) fn fmt_num(n: f64) -> String {
    if n.fract() == 0.0 && n.abs() < 1e15 {
        format!("{}", n as i64)
    } else {
        format!("{}", n)
    }
}

/// The control line for a command from the page, or why it isn't allowed. Only what the player's own
/// controls need is: pausing, seeking, choosing and delaying tracks, adding subtitles and sound from a
/// web link, the subtitle look, a line of text on the picture. mpv can do far more (run programs, open
/// local files); none of that is reachable from here.
pub fn build_command(args: &[Arg]) -> Result<String, String> {
    let name = match args.first() {
        Some(Arg::Str(s)) => s.as_str(),
        _ => return Err("Not allowed: empty command".to_string()),
    };
    let mut parts: Vec<String> = vec![json_str(name)];
    match name {
        "set_property" => {
            if args.len() != 3 {
                return Err("Not allowed: set_property needs a name and a value".to_string());
            }
            let p = text(&args[1], "property", 40)?;
            if !SETTABLE.contains(&p) {
                return Err(format!("Not allowed: {p}"));
            }
            parts.push(json_str(p));
            parts.push(value(&args[2])?);
        }
        "add" => {
            if args.len() != 3 {
                return Err("Not allowed: add needs a name and a number".to_string());
            }
            let p = text(&args[1], "property", 40)?;
            if !ADDABLE.contains(&p) {
                return Err(format!("Not allowed: {p}"));
            }
            parts.push(json_str(p));
            parts.push(fmt_num(num(&args[2], "number")?));
        }
        "cycle" => {
            if args.len() != 2 {
                return Err("Not allowed: cycle needs a name".to_string());
            }
            let p = text(&args[1], "property", 40)?;
            if !CYCLABLE.contains(&p) {
                return Err(format!("Not allowed: {p}"));
            }
            parts.push(json_str(p));
        }
        "seek" => {
            if args.len() < 2 || args.len() > 3 {
                return Err("Not allowed: seek needs a time".to_string());
            }
            parts.push(fmt_num(num(&args[1], "time")?));
            if let Some(m) = args.get(2) {
                let m = text(m, "seek mode", 20)?;
                if !SEEK_MODES.contains(&m) {
                    return Err(format!("Not allowed: {m}"));
                }
                parts.push(json_str(m));
            }
        }
        "sub-add" | "audio-add" => {
            if args.len() < 2 || args.len() > 5 {
                return Err(format!("Not allowed: {name} arguments"));
            }
            let url = text(&args[1], "link", 2000)?;
            if !(url.starts_with("https://") || url.starts_with("http://")) {
                return Err("Not allowed: only web links".to_string());
            }
            parts.push(json_str(url));
            if let Some(f) = args.get(2) {
                let f = text(f, "flag", 12)?;
                if !LOAD_FLAGS.contains(&f) {
                    return Err(format!("Not allowed: {f}"));
                }
                parts.push(json_str(f));
            }
            if let Some(t) = args.get(3) {
                parts.push(json_str(text(t, "title", 80)?));
            }
            if let Some(l) = args.get(4) {
                parts.push(json_str(text(l, "language", 12)?));
            }
        }
        "show-text" => {
            if args.len() < 2 || args.len() > 3 {
                return Err("Not allowed: show-text arguments".to_string());
            }
            parts.push(json_str(text(&args[1], "text", 300)?));
            if let Some(ms) = args.get(2) {
                parts.push(fmt_num(num(ms, "time")?));
            }
        }
        _ => return Err(format!("Not allowed: {name}")),
    }
    Ok(format!("{{\"command\":[{}]}}", parts.join(",")))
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

pub(crate) struct Reader {
    t: f64,
    d: f64,
    paused: bool,
    last_emit: Instant,
    eof_sent: bool,
    last_prop: HashMap<String, Instant>,
}

impl Reader {
    pub(crate) fn new() -> Reader {
        Reader { t: 0.0, d: 0.0, paused: false, last_emit: Instant::now() - Duration::from_secs(5), eof_sent: false, last_prop: HashMap::new() }
    }

    /// One line from mpv in, the events it means out.
    pub(crate) fn line(&mut self, line: &str, out: &mut Vec<Ev>) {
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
                    n if WATCHED.contains(&n) => {
                        let quiet = !NOISY.contains(&n) || self.last_prop.get(n).map_or(true, |t| t.elapsed() >= Duration::from_millis(1000));
                        if quiet && line.starts_with('{') && line.trim_end().ends_with('}') {
                            if NOISY.contains(&n) {
                                self.last_prop.insert(n.to_string(), Instant::now());
                            }
                            out.push(Ev::Prop(line.trim().to_string()));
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
            .arg("--sub-auto=fuzzy")
            .arg("--cache=yes")
            .arg("--demuxer-max-bytes=300MiB")
            .arg("--demuxer-readahead-secs=90")
            .arg("--save-position-on-quit=no")
            .arg("--msg-level=all=warn");
        if let Some(d) = fonts_dir() {
            cmd.arg(format!("--sub-fonts-dir={}", d.display()));
            cmd.arg("--sub-font=Inter Medium");
        }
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
            // Where it is up to, then the things the page's menus and Stream info read.
            for (i, p) in ["time-pos", "duration", "pause", "eof-reached"].iter().chain(WATCHED.iter()).enumerate() {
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

    /// A command from the page (checked by `build_command`).
    pub fn command(&self, args: &[Arg]) -> Result<(), String> {
        self.send(&build_command(args)?)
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

    fn s(x: &str) -> Arg {
        Arg::Str(x.to_string())
    }

    #[test]
    fn page_commands_are_limited() {
        assert_eq!(build_command(&[s("cycle"), s("pause")]).unwrap(), r#"{"command":["cycle","pause"]}"#);
        assert_eq!(build_command(&[s("seek"), Arg::Num(95.5), s("absolute")]).unwrap(), r#"{"command":["seek",95.5,"absolute"]}"#);
        assert_eq!(build_command(&[s("seek"), Arg::Num(120.0), s("absolute")]).unwrap(), r#"{"command":["seek",120,"absolute"]}"#);
        assert_eq!(build_command(&[s("set_property"), s("sid"), Arg::Num(3.0)]).unwrap(), r#"{"command":["set_property","sid",3]}"#);
        assert_eq!(build_command(&[s("set_property"), s("sid"), s("no")]).unwrap(), r#"{"command":["set_property","sid","no"]}"#);
        assert_eq!(build_command(&[s("set_property"), s("sub-color"), s("#FFFFFF")]).unwrap(), r##"{"command":["set_property","sub-color","#FFFFFF"]}"##);
        assert_eq!(build_command(&[s("add"), s("sub-delay"), Arg::Num(-0.1)]).unwrap(), r#"{"command":["add","sub-delay",-0.1]}"#);
        assert_eq!(
            build_command(&[s("sub-add"), s("https://x.test/a b.vtt"), s("select"), s("online 1"), s("en")]).unwrap(),
            r#"{"command":["sub-add","https://x.test/a b.vtt","select","online 1","en"]}"#
        );
        assert_eq!(build_command(&[s("show-text"), s("Hi \"there\""), Arg::Num(3000.0)]).unwrap(), r#"{"command":["show-text","Hi \"there\"",3000]}"#);
    }

    #[test]
    fn page_cannot_run_things() {
        for bad in [
            vec![s("run"), s("/bin/sh"), s("-c"), s("echo hi")],
            vec![s("loadfile"), s("/etc/passwd")],
            vec![s("script-binding"), s("x")],
            vec![s("set_property"), s("script-opts"), s("x=y")],
            vec![s("set_property"), s("input-ipc-server"), s("/tmp/x")],
            vec![s("set_property"), s("sid")],
            vec![s("sub-add"), s("/Users/me/secret.srt")],
            vec![s("sub-add"), s("file:///etc/passwd")],
            vec![s("audio-add"), s("ftp://x.test/a.mka")],
            vec![s("sub-add"), s("https://x.test/a.srt"), s("weird")],
            vec![s("cycle"), s("fullscreen")],
            vec![s("add"), s("time-pos"), Arg::Num(1.0)],
            vec![s("seek"), Arg::Num(f64::NAN)],
            vec![s("seek"), Arg::Num(5.0), s("keyframes;quit")],
            vec![s("show-text"), s("a\nb")],
            vec![],
            vec![Arg::Num(1.0)],
        ] {
            assert!(build_command(&bad).is_err(), "should refuse {:?}", bad);
        }
    }

    #[test]
    fn page_gets_track_and_picture_changes() {
        let list = r#"{"event":"property-change","id":5,"name":"track-list","data":[{"id":1,"type":"audio","lang":"eng","selected":true}]}"#;
        let ev = feed(&[list, r#"{"event":"property-change","id":7,"name":"sid","data":2}"#, r#"{"event":"property-change","id":9,"name":"sub-delay","data":0.5}"#]);
        assert_eq!(ev.len(), 3);
        assert_eq!(ev[0], Ev::Prop(list.to_string()));
        // things that change all the time are passed on once a second at most
        let busy = r#"{"event":"property-change","id":14,"name":"frame-drop-count","data":3}"#;
        let ev = feed(&[busy, busy, busy]);
        assert_eq!(ev.len(), 1);
        // pause and position are still handled on their own
        assert!(feed(&[r#"{"event":"property-change","id":1,"name":"time-pos","data":null}"#]).is_empty());
    }

    #[test]
    fn json_roundtrip() {
        assert_eq!(json_str("a\"b\\c\nd"), "\"a\\\"b\\\\c\\nd\"");
        assert_eq!(unquote(&json_str("S1E2 \"x\" \\ y")), "S1E2 \"x\" \\ y");
        let line = r#"{"event":"end-file","reason":"error","file_error":"a \"quoted\" thing"}"#;
        assert_eq!(unquote(raw_value(line, "file_error").unwrap()), "a \"quoted\" thing");
    }
}
