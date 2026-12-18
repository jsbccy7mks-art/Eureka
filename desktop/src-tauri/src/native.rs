// Axon for Mac: the parts that touch the computer itself, using only the tools macOS already has
// (curl, ditto, hdiutil, codesign): getting the video player the first time, and updating the app.
// No Tauri in here, so it can be tested on its own.
use std::io::Read;
use std::path::{Path, PathBuf};
use std::process::{Command, Stdio};
use std::time::Duration;

/// Where the player and the app updates are published.
pub const REPO: &str = "jsbccy7mks-art/Eureka";

/// This app's build number (set when it was built; 0 for a build made by hand).
pub fn build() -> u64 {
    env!("AXON_BUILD").parse().unwrap_or(0)
}

fn release_url(file: &str) -> String {
    format!("https://github.com/{}/releases/download/mac-latest/{}", REPO, file)
}

fn run(prog: &str, args: &[&Path]) -> Result<String, String> {
    let out = Command::new(prog).args(args).output().map_err(|e| format!("{prog}: {e}"))?;
    if !out.status.success() {
        let err = String::from_utf8_lossy(&out.stderr);
        return Err(format!("{} didn't work: {}", prog, err.trim()));
    }
    Ok(String::from_utf8_lossy(&out.stdout).to_string())
}

/// Downloads `url` to `to` with curl, telling `progress` how many bytes there are so far.
pub fn download(url: &str, to: &Path, progress: &dyn Fn(u64)) -> Result<(), String> {
    let _ = std::fs::remove_file(to);
    let mut child = Command::new("/usr/bin/curl")
        .args(["-fL", "--retry", "3", "-sS", "-o"])
        .arg(to)
        .arg(url)
        .stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(Stdio::piped())
        .spawn()
        .map_err(|e| format!("Couldn't start the download: {e}"))?;
    loop {
        match child.try_wait() {
            Ok(Some(status)) => {
                if status.success() {
                    return Ok(());
                }
                let mut err = String::new();
                if let Some(mut e) = child.stderr.take() {
                    let _ = e.read_to_string(&mut err);
                }
                return Err(format!("Couldn't download it (check your connection). {}", err.trim()));
            }
            Ok(None) => {
                progress(std::fs::metadata(to).map(|m| m.len()).unwrap_or(0));
                std::thread::sleep(Duration::from_millis(400));
            }
            Err(e) => return Err(e.to_string()),
        }
    }
}

// ---------------------------------------------------------------- the video player (mpv)

/// mpv's program inside the folder it was unpacked to.
pub fn find_exe(root: &Path) -> Option<PathBuf> {
    fn walk(dir: &Path, depth: u32, out: &mut Vec<PathBuf>) {
        if depth == 0 {
            return;
        }
        let Ok(rd) = std::fs::read_dir(dir) else { return };
        for e in rd.flatten() {
            let p = e.path();
            if p.is_dir() {
                walk(&p, depth - 1, out);
            } else if p.file_name().map(|n| n == "mpv").unwrap_or(false) {
                out.push(p);
            }
        }
    }
    let mut found = Vec::new();
    walk(root, 6, &mut found);
    // The app bundle's own program first.
    found.sort_by_key(|p| !p.to_string_lossy().contains("Contents/MacOS"));
    found.into_iter().next()
}

/// What the player's state is, for the page: {"installed":true,"version":"mpv 0.41.0 …","lib":false,…}.
/// "installed" is mpv's own program (the separate window); "lib" is the library for playing inside Axon's window.
pub fn status(data: &Path) -> String {
    let root = data.join("mpv");
    let installed = find_exe(&root).is_some();
    let version = std::fs::read_to_string(root.join("axon-version.txt")).unwrap_or_default();
    let lib = lib_installed(data);
    let lib_version = std::fs::read_to_string(lib_dir(data).join("axon-version.txt")).unwrap_or_default();
    format!(
        "{{\"installed\":{},\"version\":{},\"build\":{},\"lib\":{},\"libVersion\":{}}}",
        installed,
        crate::player::json_str(version.trim()),
        build(),
        lib,
        crate::player::json_str(lib_version.trim())
    )
}

/// The subtitle font (Inter, the TV's own), put where the player can find it. Returns the folder.
pub fn ensure_fonts(data: &Path) -> Option<PathBuf> {
    const INTER: &[u8] = include_bytes!("../resources/Inter-Medium.otf");
    const LICENSE: &[u8] = include_bytes!("../resources/Inter-OFL.txt");
    let dir = data.join("fonts");
    std::fs::create_dir_all(&dir).ok()?;
    let font = dir.join("Inter-Medium.otf");
    if std::fs::metadata(&font).map(|m| m.len() as usize != INTER.len()).unwrap_or(true) {
        std::fs::write(&font, INTER).ok()?;
    }
    let lic = dir.join("Inter-OFL.txt");
    if !lic.exists() {
        let _ = std::fs::write(&lic, LICENSE);
    }
    Some(dir)
}

/// Where the library for playing inside the window is kept once it has been fetched.
pub fn lib_dir(data: &Path) -> PathBuf {
    data.join("libmpv")
}

pub fn lib_installed(data: &Path) -> bool {
    crate::embed::find_lib(&lib_dir(data)).is_some()
}

/// Gets the in-window player's library (libmpv and what it needs, put together by the build), unpacks it
/// and puts it in place. `progress` gets the megabytes downloaded so far.
pub fn install_lib(data: &Path, progress: &dyn Fn(u64)) -> Result<(), String> {
    std::fs::create_dir_all(data).map_err(|e| e.to_string())?;
    let zip = data.join("libmpv-download.zip");
    download(&release_url("libmpv-mac.zip"), &zip, &|b| progress(b / 1_048_576))?;
    let stage = data.join("libmpv-new");
    let _ = std::fs::remove_dir_all(&stage);
    std::fs::create_dir_all(&stage).map_err(|e| e.to_string())?;
    run("/usr/bin/ditto", &[Path::new("-x"), Path::new("-k"), &zip, &stage])?;
    let _ = std::fs::remove_file(&zip);
    let _ = run("/usr/bin/xattr", &[Path::new("-dr"), Path::new("com.apple.quarantine"), &stage]);
    if crate::embed::find_lib(&stage).is_none() {
        let _ = std::fs::remove_dir_all(&stage);
        return Err("The download didn't contain the player's library.".to_string());
    }
    let live = lib_dir(data);
    let _ = std::fs::remove_dir_all(&live);
    std::fs::rename(&stage, &live).map_err(|e| format!("Couldn't put the player's library in place: {e}"))?;
    Ok(())
}

/// Gets mpv from the Axon release (the official build, copied there by the build), unpacks it, checks it
/// starts, and puts it in place. `progress` gets the megabytes downloaded so far.
pub fn install_mpv(data: &Path, progress: &dyn Fn(u64)) -> Result<(), String> {
    std::fs::create_dir_all(data).map_err(|e| e.to_string())?;
    let asset = if cfg!(target_arch = "aarch64") { "mpv-arm64.zip" } else { "mpv-x64.zip" };
    let zip = data.join("mpv-download.zip");
    download(&release_url(asset), &zip, &|b| progress(b / 1_048_576))?;
    let stage = data.join("mpv-new");
    let _ = std::fs::remove_dir_all(&stage);
    std::fs::create_dir_all(&stage).map_err(|e| e.to_string())?;
    run("/usr/bin/ditto", &[Path::new("-x"), Path::new("-k"), &zip, &stage])?;
    let _ = std::fs::remove_file(&zip);
    let exe = find_exe(&stage).ok_or("The download didn't contain the player.")?;
    // Sign it on this Mac (needed on Apple chips) and clear any "downloaded" mark.
    let app_dir = stage.clone();
    let _ = run("/usr/bin/codesign", &[Path::new("--force"), Path::new("--deep"), Path::new("-s"), Path::new("-"), &app_dir.join("mpv.app")]);
    let _ = run("/usr/bin/xattr", &[Path::new("-dr"), Path::new("com.apple.quarantine"), &stage]);
    let version = Command::new(&exe).arg("--version").output().map_err(|e| format!("The player won't start: {e}"))?;
    if !version.status.success() {
        let _ = std::fs::remove_dir_all(&stage);
        return Err(format!("The player won't start here. {}", String::from_utf8_lossy(&version.stderr).trim()));
    }
    let first = String::from_utf8_lossy(&version.stdout).lines().next().unwrap_or("mpv").to_string();
    let live = data.join("mpv");
    let _ = std::fs::remove_dir_all(&live);
    std::fs::rename(&stage, &live).map_err(|e| format!("Couldn't put the player in place: {e}"))?;
    let _ = std::fs::write(live.join("axon-version.txt"), first);
    Ok(())
}

// ---------------------------------------------------------------- updating the app

/// The newest build's details: {"build":N,"dmg":"…"} (read from the Axon release).
pub fn update_check() -> Result<String, String> {
    let out = Command::new("/usr/bin/curl")
        .args(["-fsSL", "--max-time", "15", "--retry", "2", &release_url("mac-version.json")])
        .output()
        .map_err(|e| e.to_string())?;
    if !out.status.success() {
        return Err("Couldn't check for updates (check your connection).".to_string());
    }
    Ok(String::from_utf8_lossy(&out.stdout).to_string())
}

/// This app's own folder: /Applications/Axon.app.
pub fn app_bundle() -> Result<PathBuf, String> {
    let exe = std::env::current_exe().map_err(|e| e.to_string())?;
    let app = exe.ancestors().find(|p| p.extension().map(|x| x == "app").unwrap_or(false)).ok_or("Axon isn't running from an app folder.")?;
    Ok(app.to_path_buf())
}

/// Downloads the newest .dmg, opens it and copies the app out of it. Returns (the new app, where to put it).
pub fn update_stage(data: &Path, progress: &dyn Fn(u64)) -> Result<(PathBuf, PathBuf), String> {
    let dest = app_bundle()?;
    let shown = dest.to_string_lossy().to_string();
    if shown.contains("AppTranslocation") || shown.starts_with("/Volumes/") {
        return Err("Move Axon into your Applications folder first (drag it there from the disk image), open it from there, then update.".to_string());
    }
    // Can the app's folder be changed?
    let parent = dest.parent().ok_or("No folder.")?;
    let probe = parent.join(".axon-write-test");
    std::fs::write(&probe, b"x").map_err(|_| format!("Axon can't change {}. Update by downloading the new .dmg instead.", parent.display()))?;
    let _ = std::fs::remove_file(&probe);

    let work = data.join("update");
    let _ = std::fs::remove_dir_all(&work);
    std::fs::create_dir_all(&work).map_err(|e| e.to_string())?;
    let dmg = work.join("Axon.dmg");
    download(&release_url("Axon.dmg"), &dmg, &|b| progress(b / 1_048_576))?;
    let mnt = work.join("mnt");
    std::fs::create_dir_all(&mnt).map_err(|e| e.to_string())?;
    run("/usr/bin/hdiutil", &[Path::new("attach"), Path::new("-nobrowse"), Path::new("-readonly"), Path::new("-noverify"), Path::new("-noautoopen"), Path::new("-mountpoint"), &mnt, &dmg])?;
    let staged = work.join("Axon.app");
    let result = (|| -> Result<(), String> {
        let src = std::fs::read_dir(&mnt)
            .map_err(|e| e.to_string())?
            .flatten()
            .map(|e| e.path())
            .find(|p| p.extension().map(|x| x == "app").unwrap_or(false))
            .ok_or("The update didn't contain the app.")?;
        run("/usr/bin/ditto", &[&src, &staged])?;
        Ok(())
    })();
    let _ = run("/usr/bin/hdiutil", &[Path::new("detach"), &mnt, Path::new("-force")]);
    result?;
    let _ = run("/usr/bin/xattr", &[Path::new("-cr"), &staged]);
    let _ = std::fs::remove_file(&dmg);
    Ok((staged, dest))
}

/// Starts a little helper that waits for this app to close, swaps in the new one and opens it.
pub fn update_swap(data: &Path, staged: &Path, dest: &Path) -> Result<(), String> {
    let script = data.join("update").join("swap.sh");
    let text = r#"#!/bin/sh
# Waits for Axon to close, replaces it with the new one, opens it.
PID="$1"; NEW="$2"; DEST="$3"
while kill -0 "$PID" 2>/dev/null; do sleep 0.3; done
rm -rf "$DEST.old"
if mv "$DEST" "$DEST.old"; then
  if ditto "$NEW" "$DEST"; then rm -rf "$DEST.old"; else rm -rf "$DEST"; mv "$DEST.old" "$DEST"; fi
fi
xattr -cr "$DEST" 2>/dev/null
open "$DEST"
rm -rf "$(dirname "$NEW")"
"#;
    std::fs::write(&script, text).map_err(|e| e.to_string())?;
    let line = format!(
        "nohup /bin/sh '{}' {} '{}' '{}' >/dev/null 2>&1 &",
        script.display(),
        std::process::id(),
        staged.display(),
        dest.display()
    );
    Command::new("/bin/sh").arg("-c").arg(line).stdin(Stdio::null()).stdout(Stdio::null()).stderr(Stdio::null()).status().map_err(|e| format!("Couldn't start the update: {e}"))?;
    Ok(())
}
