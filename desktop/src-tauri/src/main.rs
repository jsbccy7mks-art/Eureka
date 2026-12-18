// Axon for Mac: the Axon web version in its own window, plus what a browser can't do: the video
// player (mpv, in its own window, so every format plays) and updating the app itself. The window
// opens desktop/dist/index.html, which hands over to the web app; the web app calls the commands
// below. The http plugin lets it download a backup from a link (a browser page can't, because most
// file hosts don't allow it).
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod native;
mod player;

use std::path::PathBuf;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use tauri::{AppHandle, Emitter, Manager};

/// The player that is open now, if any, and which start of it the page is listening to.
static SESSION: Mutex<Option<player::Session>> = Mutex::new(None);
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
        if let Ok(mut g) = SESSION.lock() {
            if let Some(mut s) = g.take() {
                s.reap();
            }
        }
    }
    say(app, json);
}

fn play_blocking(app: &AppHandle, url: &str, title: &str, start: f64) -> Result<(), String> {
    if !(url.starts_with("https://") || url.starts_with("http://")) {
        return Err("That isn't a web link.".to_string());
    }
    let data = data_dir(app)?;
    let exe = native::find_exe(&data.join("mpv")).ok_or("Axon's player isn't installed yet.")?;
    let mut guard = SESSION.lock().map_err(|_| "The player is busy.".to_string())?;
    let alive = match guard.as_mut() {
        Some(s) => {
            let a = s.alive();
            if !a {
                s.reap();
            }
            a
        }
        None => false,
    };
    if alive {
        // Still open: play the next one in the same window.
        return guard.as_ref().map(|s| s.load(url, title, start)).unwrap_or(Ok(()));
    }
    *guard = None;
    let gen = GEN.fetch_add(1, Ordering::SeqCst) + 1;
    let app2 = app.clone();
    let cb: player::Cb = Arc::new(move |ev| on_event(&app2, gen, ev));
    let s = player::Session::start(&exe, &data.join("run"), url, title, start, cb)?;
    *guard = Some(s);
    Ok(())
}

fn stop_player() {
    let taken = SESSION.lock().ok().and_then(|mut g| g.take());
    if let Some(mut s) = taken {
        s.stop();
    }
}

#[tauri::command]
fn app_info() -> String {
    // "cmd": this build can be steered by the page (mpv_cmd), so Axon's own controls work on the player.
    format!("{{\"build\":{},\"version\":{},\"cmd\":true}}", native::build(), player::json_str(env!("CARGO_PKG_VERSION")))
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
async fn mpv_play(app: AppHandle, url: String, title: String, start: f64) -> Result<(), String> {
    tauri::async_runtime::spawn_blocking(move || play_blocking(&app, &url, &title, start))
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
    tauri::Builder::default()
        .plugin(tauri_plugin_http::init())
        .invoke_handler(tauri::generate_handler![app_info, mpv_status, mpv_install, mpv_play, mpv_stop, mpv_osd, mpv_cmd, update_check, update_install])
        .build(tauri::generate_context!())
        .expect("Axon couldn't start")
        .run(|_app, event| {
            if let tauri::RunEvent::Exit = event {
                stop_player();
            }
        });
}
