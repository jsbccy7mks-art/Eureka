fn main() {
    // The build number (from the build service) is kept in the app, so it can tell when a newer one is out.
    println!("cargo:rerun-if-env-changed=AXON_BUILD");
    let build = std::env::var("AXON_BUILD").unwrap_or_else(|_| "0".to_string());
    println!("cargo:rustc-env=AXON_BUILD={}", build);
    // The web version calls these commands, so each needs a permission (see capabilities/main.json).
    let commands: &'static [&'static str] = &["app_info", "session_save", "session_load", "mpv_status", "mpv_install", "mpv_play", "mpv_stop", "mpv_osd", "mpv_cmd", "cursor_hide", "keep_awake", "lib_install", "update_check", "update_install"];
    tauri_build::try_build(tauri_build::Attributes::new().app_manifest(tauri_build::AppManifest::new().commands(commands)))
        .expect("failed to run the Tauri build step");
}
