// Axon for Mac: the Axon web version in its own window. The window opens desktop/dist/index.html,
// which hands over to the web app; the http plugin lets the web app download a backup from a link
// (a browser page can't, because most file hosts don't allow it).
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

fn main() {
    tauri::Builder::default()
        .plugin(tauri_plugin_http::init())
        .run(tauri::generate_context!())
        .expect("Axon couldn't start");
}
