# Deeper Download — project status

Package `com.deeper.download`, developer Deepe. Original code only. No account, no ads, no telemetry.

## Branch `phase-2-engine` (not merged to main yet)
Verified by GitHub Actions (tests, lint, debug APK, unsigned release/R8) and by a manual signed-release run
(`0.2.0-test`, versionCode 2, apksigner verification passed, nothing published to the Updates repo).

### Done
- Segmented range downloader (1–32 connections, pause/resume, If-Range validator, speed limit), link/page analyzer, JSON store, unit tests.
- Android layer: download engine (queue, concurrency, network loss/return), foreground service + notifications,
  MediaStore saving (API 29+) and legacy saving (API 24–28), share-sheet link intake.
- Design system: exact dark/light palettes, bundled IBM Plex Sans Arabic + Inter, logo vectors, 8 languages, light/dark/system.
- Screens: Downloads (summary, filters, search, multi-select, cards), add-link sheet, details, settings. Browser and Torrent tabs are honest "coming soon" screens.

### Not verified
- Nothing has been run on a device or emulator; no screenshots inspected. Translations are machine-quality.
- Light theme muted text (#8794A7) is below AA contrast; the UI uses secondary text for essential info.

### Next
1. Install the signed test APK on a phone and report problems.
2. Built-in browser (WebView) + filter-list ad protection.
3. Torrent, then yt-dlp wrapper, Grabber, bulk links, import/export, clipboard watch, cookies, in-app update (SHA-256), encrypted credentials.

## Phase 3 — browser, ad blocking, media detection, direct save (branch phase-3-browser)
CI green (unit tests, lint, debug, unsigned release). Not run on a device yet.
- Direct save: download is written straight into its final file (pending MediaStore entry on Android 10+, `name.part` renamed in place on 7-9); resume reopens the same file; only a tiny progress file lives in the app folder. SAF (custom folder) not built yet.
- Browser: WebView, address/search bar, back/forward/reload, fullscreen video, pop-up/redirect blocking, request blocking (EasyList/EasyPrivacy downloaded at runtime + built-in seed lists), cosmetic hiding, protection sheet (counters, lists with last update + update button, allowed sites).
- Media: detection from page requests and from page tags/links/og meta; floating download button + sheet with sizes; HLS quality choice; HLS downloader (pieces joined into .ts/.mp4, AES-128, resume per piece). Cookies and Referer sent for browser-found media.
- Known limits: HLS video with a separate audio stream is shown but disabled (needs FFmpeg merge); DASH/mpd, live, SAMPLE-AES/DRM not supported; blob: video not downloadable.
- Next: merge to main, torrent, then yt-dlp/FFmpeg extras. Nothing published to the Updates repo.
