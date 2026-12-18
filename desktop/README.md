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

The video is in mpv's window, not inside Axon's. mpv on macOS can't draw into another process's window (the
old `--wid` route gives audio and a black picture), so video inside the Axon window would mean linking
libmpv into the app and compositing it under a transparent web view. That isn't built.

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
