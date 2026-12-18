# Axon for Mac

The Axon web version (the `web/` folder, published on GitHub Pages) in its own Mac window, made with Tauri.
`dist/index.html` is the window's start page: it opens the web version, or says there's no internet.
Because the app is the web version, it updates whenever the web version does; a new .dmg is only needed
when something in this folder changes.

The `Mac app` workflow builds a universal .dmg (Apple chips and Intel) and keeps the newest at
`https://github.com/jsbccy7mks-art/Eureka/releases/download/mac-latest/Axon.dmg`.

It isn't signed with a paid Apple developer account, so macOS asks once: System Settings, Privacy and
Security, "Open Anyway" (or `xattr -dr com.apple.quarantine /Applications/Axon.app`).

## The video player

Browsers can't play most of what Axon finds (MKV files, DTS and TrueHD sound, HEVC, 10-bit), so the Mac app
plays video with **mpv**, in its own window (`src/player.rs`). The page asks for it with a few commands
(`mpv_play`, `mpv_stop`, `mpv_osd`, `mpv_status`, `mpv_install`, in `src/main.rs`), and mpv reports back over
its control socket (where it is up to, end of file, errors), which Axon turns into Continue watching, the
next episode and trying the next source when one fails. `web/mac.js` is the page's side of that.

Axon's own controls steer the player too. `mpv_cmd` passes a command from the page to mpv, but only a short
allow-list (`build_command` in `src/player.rs`: pause, seek, choose or delay a track, add subtitles or sound
from a web link, the subtitle look, a line of text); everything else mpv can do (running programs, opening
local files) is refused. Going the other way, mpv's track list, subtitle delay and picture details are
forwarded to the page as `{"t":"mpv","e":{…}}` events (the noisy ones once a second), which is what the
subtitle and sound menus and Stream info show. `app_info` says `"cmd": true`; a page talking to an older build
without it hides those controls and keeps just the slim bar. Axon picks the subtitle and sound tracks itself
(from Settings), so mpv's own `--slang`/`--alang` aren't passed.

By default the video is in mpv's own window. mpv on macOS can't draw into another process's window (the old
`--wid` route gives audio and a black picture), so playing **inside Axon's window** (a beta, off by default,
Settings, Axon for Mac) works differently (`src/embed.rs`): libmpv is loaded into Axon itself and draws each
picture with OpenGL (its render API) into an `NSOpenGLView` that is put into the window just *below* the web
view. While it plays the web view is made see-through (`_setDrawsBackground:`) and the page hides everything
but its player layer (`html.embedplay` in `web/index.html`), so Axon's controls, menus and subtitles are on
top of the video. The events and commands are the same lines as with the separate window (the embedded player
writes mpv's property changes as the same JSON lines and feeds `Reader` in `src/player.rs`; the page's commands
go through the same `build_command` allow-list), so `web/mac.js` and the player don't care which one plays. Full
screen is the whole window (`AxonDesktop.fullscreen`), because HTML full screen would move the page into
another window and hide the video. If the in-window player can't start (the library, OpenGL, the web view), the
page remembers why (Settings shows it), turns the beta off and plays in the player window instead.
`app_info` says `"embed": true` for builds that have it, and the web version hides the switch otherwise.

`embed.rs` uses only the standard library (libmpv is opened with `dlopen`, the Objective-C runtime is called
by hand), so it can be tested on its own: `desktop/ci/harness` plays a test picture through it (with no
window, and in a real window) and the `libs` job in the workflow runs that before anything is published.

The library comes from IINA's release (https://github.com/iina/iina, GPL v3): `desktop/ci/relocate.py` copies
`libmpv.2.dylib` and the libraries it needs into one folder, points each at its neighbours with `@loader_path`
and signs them (ad hoc), `desktop/ci/smoke.c` starts it, and the workflow keeps it on `mac-latest` as
`libmpv-mac.zip` (universal). The app downloads it the first time the beta is turned on (`lib_install`).
Hardened runtime is off in `tauri.conf.json` (library validation would refuse to load libraries signed ad hoc).

The first time something plays, Axon downloads the player: the official mpv macOS build for the right kind of
Mac, which the `Mac app` workflow checks and keeps on the `mac-latest` release as `mpv-arm64.zip` and
`mpv-x64.zip`. mpv is free software under the GPL v2 or later (https://github.com/mpv-player/mpv); it runs as
a separate program and isn't part of the app itself.

## Updating the app

Each build carries its build number (`AXON_BUILD`, the workflow's run number). When a build is published the
workflow also writes `mac-version.json` to the release. Settings, Axon for Mac, compares the two, and
"Update and restart" (`src/native.rs`) downloads the new .dmg with curl, opens it, copies the app out, then a
small script waits for Axon to close, swaps the new one in and opens it. Nothing is downloaded through a
browser, so macOS doesn't ask "Open Anyway" again after an update.
