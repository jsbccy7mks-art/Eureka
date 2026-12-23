// Axon for Mac: the Axon web version in its own window, plus what a browser can't do: the video
// player (mpv, in its own window or, as a beta, inside Axon's own window, so every format plays) and
// updating the app itself. The window
// opens desktop/dist/index.html, which hands over to the web app; the web app calls the commands
// below. The http plugin lets it download a backup from a link (a browser page can't, because most
// file hosts don't allow it).
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod embed;
mod native;
mod player;

use std::path::PathBuf;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use tauri::{AppHandle, Emitter, Manager};

/// The player that is open now: mpv in its own window, or mpv playing inside Axon's window (beta).
enum Player {
    Window(player::Session),
    Embed(embed::Embed),
}

impl Player {
    fn is_embed(&self) -> bool {
        matches!(self, Player::Embed(_))
    }
    fn load(&self, url: &str, title: &str, start: f64) -> Result<(), String> {
        match self {
            Player::Window(s) => s.load(url, title, start),
            Player::Embed(e) => e.load(url, title, start),
        }
    }
    fn command(&self, args: &[player::Arg]) -> Result<(), String> {
        match self {
            Player::Window(s) => s.command(args),
            Player::Embed(e) => e.command(args),
        }
    }
    fn osd(&self, text: &str) -> Result<(), String> {
        match self {
            Player::Window(s) => s.osd(text),
            Player::Embed(e) => e.osd(text),
        }
    }
    fn alive(&mut self) -> bool {
        match self {
            Player::Window(s) => s.alive(),
            Player::Embed(e) => e.alive(),
        }
    }
    fn stop(&mut self) {
        match self {
            Player::Window(s) => s.stop(),
            Player::Embed(e) => e.stop(),
        }
    }
    fn reap(&mut self) {
        match self {
            Player::Window(s) => s.reap(),
            Player::Embed(e) => e.reap(),
        }
    }
}

/// The player that is open now, if any, and which start of it the page is listening to.
static SESSION: Mutex<Option<Player>> = Mutex::new(None);
static GEN: AtomicU64 = AtomicU64::new(0);

fn data_dir(app: &AppHandle) -> Result<PathBuf, String> {
    app.path().app_data_dir().map_err(|e| e.to_string())
}

fn say(app: &AppHandle, json: String) {
    let _ = app.emit("axon-mpv", json);
}

/// What the player reports, passed on to the page as a line of JSON.
fn on_event(app: &AppHandle, gen: u64, ev: player::Ev) {
    if GEN.load(Ordering::SeqCst) != gen {
        return; // from a player that has since been replaced
    }
    let json = match &ev {
        player::Ev::Loaded => "{\"t\":\"loaded\"}".to_string(),
        player::Ev::Pos { t, d, paused } => format!("{{\"t\":\"pos\",\"time\":{:.2},\"dur\":{:.2},\"paused\":{}}}", t, d, paused),
        player::Ev::Eof => "{\"t\":\"eof\"}".to_string(),
        player::Ev::Error(m) => format!("{{\"t\":\"error\",\"msg\":{}}}", player::json_str(m)),
        player::Ev::Closed => "{\"t\":\"closed\"}".to_string(),
        player::Ev::Prop(raw) => format!("{{\"t\":\"mpv\",\"e\":{}}}", raw),
    };
    if let player::Ev::Closed = ev {
        let taken = SESSION.lock().ok().and_then(|mut g| g.take());
        if let Some(mut s) = taken {
            s.reap();
        }
    }
    say(app, json);
}

/// The window's own web page view and a way to reach the main thread: what playing inside the window needs.
fn embed_host(app: &AppHandle) -> Result<embed::Host, String> {
    let win = app.get_webview_window("main").ok_or("Axon's window isn't there.")?;
    let (tx, rx) = std::sync::mpsc::channel();
    win.with_webview(move |wv| {
        let _ = tx.send(wv.inner() as usize);
    })
    .map_err(|e| e.to_string())?;
    let web = rx.recv_timeout(std::time::Duration::from_secs(5)).map_err(|_| "Axon's window didn't answer.".to_string())?;
    let a = app.clone();
    Ok(embed::Host {
        run_main: Arc::new(move |f: Box<dyn FnOnce() + Send>| {
            let _ = a.run_on_main_thread(f);
        }),
        webview: web,
        need_see_through: true,
    })
}

fn play_blocking(app: &AppHandle, url: &str, title: &str, start: f64, inside: bool) -> Result<(), String> {
    if !(url.starts_with("https://") || url.starts_with("http://")) {
        return Err("That isn't a web link.".to_string());
    }
    let data = data_dir(app)?;
    player::set_fonts_dir(native::ensure_fonts(&data));
    let mut guard = SESSION.lock().map_err(|_| "The player is busy.".to_string())?;
    if let Some(s) = guard.as_mut() {
        let alive = s.alive();
        if !alive {
            s.reap();
        } else if s.is_embed() == inside {
            // Still open: play the next one in the same window.
            return s.load(url, title, start);
        } else {
            // The other kind of player is open: close it first.
            s.stop();
        }
    }
    *guard = None;
    let gen = GEN.fetch_add(1, Ordering::SeqCst) + 1;
    let app2 = app.clone();
    let cb: player::Cb = Arc::new(move |ev| on_event(&app2, gen, ev));
    let p = if inside {
        if !native::lib_installed(&data) {
            return Err("The in-window player isn't downloaded yet.".to_string());
        }
        let host = embed_host(app)?;
        Player::Embed(embed::Embed::start(&native::lib_dir(&data), host, url, title, start, cb)?)
    } else {
        let exe = native::find_exe(&data.join("mpv")).ok_or("Axon's player isn't installed yet.")?;
        Player::Window(player::Session::start(&exe, &data.join("run"), url, title, start, cb)?)
    };
    *guard = Some(p);
    Ok(())
}

/// macOS's own `caffeinate`, running while a film plays: the screensaver and display sleep wait. It also ends by
/// itself when Axon does (-w), however that happens.
static AWAKE: Mutex<Option<std::process::Child>> = Mutex::new(None);

fn set_awake(on: bool) {
    let Ok(mut g) = AWAKE.lock() else { return };
    let running = g.as_mut().map(|c| matches!(c.try_wait(), Ok(None))).unwrap_or(false);
    if on && !running {
        *g = std::process::Command::new("/usr/bin/caffeinate").args(["-d", "-i", "-w", &std::process::id().to_string()]).spawn().ok();
    } else if !on {
        if let Some(mut c) = g.take() {
            let _ = c.kill();
            let _ = c.wait();
        }
    }
}

fn stop_player() {
    set_awake(false);
    let taken = SESSION.lock().ok().and_then(|mut g| g.take());
    if let Some(mut s) = taken {
        s.stop();
    }
}

/// The web version's sign-in, kept in a file of its own as well. It is written and flushed to disk before this returns, so the
/// app quitting for an update right after a renewal can't leave the page's storage holding a key Axon has already used up.
#[tauri::command]
fn session_save(app: AppHandle, json: String) -> Result<(), String> {
    use std::io::Write;
    let dir = data_dir(&app)?;
    let dest = dir.join("session.json");
    if json.is_empty() {
        let _ = std::fs::remove_file(&dest);
        return Ok(());
    }
    if json.len() > 20_000 {
        return Err("That sign-in is too big to keep.".to_string());
    }
    std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    let tmp = dir.join("session.json.tmp");
    let mut opts = std::fs::OpenOptions::new();
    opts.write(true).create(true).truncate(true);
    #[cfg(unix)]
    {
        use std::os::unix::fs::OpenOptionsExt;
        opts.mode(0o600);
    }
    let mut f = opts.open(&tmp).map_err(|e| e.to_string())?;
    f.write_all(json.as_bytes()).map_err(|e| e.to_string())?;
    f.sync_all().map_err(|e| e.to_string())?;
    drop(f);
    std::fs::rename(&tmp, &dest).map_err(|e| e.to_string())
}

/// The sign-in kept by [session_save] ("" when there is none).
#[tauri::command]
fn session_load(app: AppHandle) -> String {
    data_dir(&app).ok().and_then(|d| std::fs::read_to_string(d.join("session.json")).ok()).unwrap_or_default()
}

#[tauri::command]
fn app_info() -> String {
    // "cmd": this build can be steered by the page (mpv_cmd), so Axon's own controls work on the player.
    // "embed": it can also play inside its own window (beta).
    format!("{{\"build\":{},\"version\":{},\"cmd\":true,\"embed\":true}}", native::build(), player::json_str(env!("CARGO_PKG_VERSION")))
}

#[tauri::command]
async fn mpv_status(app: AppHandle) -> Result<String, String> {
    let data = data_dir(&app)?;
    Ok(native::status(&data))
}

#[tauri::command]
async fn mpv_install(app: AppHandle) -> Result<(), String> {
    let data = data_dir(&app)?;
    tauri::async_runtime::spawn_blocking(move || {
        native::install_mpv(&data, &|mb| say(&app, format!("{{\"t\":\"install\",\"mb\":{}}}", mb)))
    })
    .await
    .map_err(|e| e.to_string())?
}

#[tauri::command]
async fn lib_install(app: AppHandle) -> Result<(), String> {
    let data = data_dir(&app)?;
    tauri::async_runtime::spawn_blocking(move || {
        native::install_lib(&data, &|mb| say(&app, format!("{{\"t\":\"install\",\"mb\":{}}}", mb)))
    })
    .await
    .map_err(|e| e.to_string())?
}

#[tauri::command]
async fn mpv_play(app: AppHandle, url: String, title: String, start: f64, embed: Option<bool>) -> Result<(), String> {
    let inside = embed.unwrap_or(false);
    tauri::async_runtime::spawn_blocking(move || play_blocking(&app, &url, &title, start, inside))
        .await
        .map_err(|e| e.to_string())?
}

#[tauri::command]
async fn mpv_stop() -> Result<(), String> {
    tauri::async_runtime::spawn_blocking(stop_player).await.map_err(|e| e.to_string())
}

#[tauri::command]
async fn mpv_osd(text: String) -> Result<(), String> {
    let g = SESSION.lock().map_err(|_| "busy".to_string())?;
    match g.as_ref() {
        Some(s) => s.osd(&text),
        None => Ok(()),
    }
}

/// One of the few things the page may ask mpv to do (see player::build_command): seek, pause, choose or
/// delay a track, add subtitles from a web link, the subtitle look.
fn to_arg(v: &serde_json::Value) -> Result<player::Arg, String> {
    match v {
        serde_json::Value::String(s) => Ok(player::Arg::Str(s.clone())),
        serde_json::Value::Bool(b) => Ok(player::Arg::Bool(*b)),
        serde_json::Value::Number(n) => n.as_f64().map(player::Arg::Num).ok_or_else(|| "Not allowed: number".to_string()),
        _ => Err("Not allowed: argument".to_string()),
    }
}

#[tauri::command]
async fn mpv_cmd(args: Vec<serde_json::Value>) -> Result<(), String> {
    let list = args.iter().map(to_arg).collect::<Result<Vec<_>, _>>()?;
    let g = SESSION.lock().map_err(|_| "busy".to_string())?;
    match g.as_ref() {
        Some(s) => s.command(&list),
        None => Ok(()),
    }
}

/// The controls have gone: the mouse pointer goes too, until it moves.
#[tauri::command]
fn cursor_hide(app: AppHandle) -> Result<(), String> {
    app.run_on_main_thread(embed::hide_cursor).map_err(|e| e.to_string())
}

/// Holds the screensaver and display sleep off while a film is playing (not while it's paused).
#[tauri::command]
async fn keep_awake(on: bool) -> Result<(), String> {
    tauri::async_runtime::spawn_blocking(move || set_awake(on)).await.map_err(|e| e.to_string())
}

#[tauri::command]
async fn update_check() -> Result<String, String> {
    tauri::async_runtime::spawn_blocking(native::update_check).await.map_err(|e| e.to_string())?
}

#[tauri::command]
async fn update_install(app: AppHandle) -> Result<(), String> {
    let data = data_dir(&app)?;
    let app2 = app.clone();
    let data2 = data.clone();
    let (staged, dest) = tauri::async_runtime::spawn_blocking(move || {
        native::update_stage(&data2, &|mb| say(&app2, format!("{{\"t\":\"update\",\"mb\":{}}}", mb)))
    })
    .await
    .map_err(|e| e.to_string())??;
    stop_player();
    native::update_swap(&data, &staged, &dest)?;
    app.exit(0);
    Ok(())
}

fn main() {
    // The build service starts the finished app this way to check it can load and use the in-window player.
    let args: Vec<String> = std::env::args().skip(1).collect();
    if args.first().map(|a| a == "--axon-self-test").unwrap_or(false) {
        std::process::exit(embed::testkit::self_test(&args[1..]));
    }
    tauri::Builder::default()
        .plugin(tauri_plugin_http::init())
        .on_window_event(|_window, event| {
            // The window changed size: draw the picture again at the new size (if it is playing inside it).
            if let tauri::WindowEvent::Resized(_) = event {
                if let Ok(g) = SESSION.try_lock() {
                    if let Some(Player::Embed(e)) = g.as_ref() {
                        e.poke();
                    }
                }
            }
        })
        .invoke_handler(tauri::generate_handler![app_info, session_save, session_load, mpv_status, mpv_install, lib_install, mpv_play, mpv_stop, mpv_osd, mpv_cmd, cursor_hide, keep_awake, update_check, update_install])
        .build(tauri::generate_context!())
        .expect("Axon couldn't start")
        .run(|_app, event| {
            if let tauri::RunEvent::Exit = event {
                stop_player();
            }
        });
}
