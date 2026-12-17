# Axon for Mac

The Axon web version (the `web/` folder, published on GitHub Pages) in its own Mac window, made with Tauri.
`dist/index.html` is the window's start page: it opens the web version, or says there's no internet.
Because the app is the web version, it updates whenever the web version does; a new .dmg is only needed
when something in this folder changes.

The `Mac app` workflow builds a universal .dmg (Apple chips and Intel) and keeps the newest at
`https://github.com/jsbccy7mks-art/Eureka/releases/download/mac-latest/Axon.dmg`.

It isn't signed with a paid Apple developer account, so macOS asks once: System Settings, Privacy and
Security, "Open Anyway" (or `xattr -dr com.apple.quarantine /Applications/Axon.app`).
