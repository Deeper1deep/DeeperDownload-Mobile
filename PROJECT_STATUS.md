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

## Branch `phase-3-ui` (not merged to main yet)

### Done (CI run 47324565358 green: unit tests, lint, debug APK, unsigned release/R8 check)
- Logo and icon used as supplied (launcher, adaptive, splash, in-app logo).
- Downloads dashboard, add-link flow (link type shown, magnet routed to Torrent), details.
- Browser: address bar, one WebView kept across tabs, host-based ad/tracker blocking with real counters, pop-up blocking without user gesture, media detection (network + DOM scan), media selection sheet, protection dashboard, allowed sites, filter-list status, clear browsing data, fullscreen video.
- Torrent: magnet and .torrent parsing (metadata only), dashboard and details, explicit "remove task" vs "remove task and delete files". No transfer engine; the UI says so.
- Settings groups, update section (latest.json, https-only, SHA-256 verify, re-verify before install, ARM64/ARM32 shown), file manager with category views.
- `magnet:` links and `.torrent` files open the app.
- Strings for ar (default), en, fr, es, de, pt, tr, ru.

### Not verified
- Nothing has been run on a device or emulator; no screenshots were inspected. Layout, RTL rendering, motion and WebView behaviour are unchecked.
- Translations other than Arabic and English are machine-quality and need a native review.
- The block-list download URL and the `latest.json` fetch were not exercised against live servers.
- Release signing was not exercised (unsigned release build only).

### Known gaps (by design, per brief)
- No yt-dlp-style extraction: YouTube/TikTok-type pages say extraction is unavailable.
- No torrent transfer engine, no multi-tab, no media quality/audio-format settings, no fullscreen menu item.

### Next
- Install the debug APK from the CI artifact and walk the flows on a device; fix visual issues against the mockup.
- Native review of translations; then merge phase-3-ui.
