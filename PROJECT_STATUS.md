# Deeper Download — project status

Package `com.deeper.download`. Kotlin + Compose, Android 7.0+, `arm64-v8a`. No account, no ads, no telemetry.
Everything described here is on `main`; releases are published in
[DeeperDownload-Updates](https://github.com/Deeper1deep/DeeperDownload-Updates/releases).

## 1.6.0 — core engine overhaul

- Download engine: retries with growing delays for temporary failures, only certificate errors fail at once;
  safe pause/cancel races; size check before completion; list written at once after user actions; no duplicate
  jobs; no overwriting of existing files; cleanup is skipped when the saved list could not be read.
- Network: one monitor for the app; captive portals count as offline; Wi-Fi only also covers torrents.
- Torrents: own foreground service; recovery after restart; a damaged list never deletes downloaded data.
- MPEG-DASH: static, single-period, unprotected manifests (template, timeline, list, base).
- Private tabs: downloads started by a private page no longer carry the normal profile's cookies.
- yt-dlp and its Python packages are pinned (see `docs/DEPENDENCIES.md`).

## Implemented

Segmented downloads, queue, speed limits, schedule windows, link refresh, HLS, DASH (as above), YouTube
(NewPipe Extractor) and video pages (yt-dlp), FFmpeg merge / MP3 / trim, torrents, browser with tabs, private
tabs, history, bookmarks, reading list and blocking, media player, custom save folder, in-app update check,
8 languages.

## Partial

- Background work: restored whenever Android allows it. Android 15+ limits data-sync services and does not let
  them start at boot, so a notification asks you to tap to continue. Some makers restrict more.
- Private tabs need a WebView that supports separate profiles.
- A private download that needs the private tab's sign-in is fetched without cookies and may be refused.

## Not supported

DRM, live DASH, multi-period DASH, 32-bit and x86 phones.

## Verification

- **Build and check** (unit and integration tests, lint, debug and release builds, ABI check) and
  **Emulator test** (Android 14 x86_64 emulator running the arm64 build) in GitHub Actions.
- Not automated: Android 15 behaviour, a real phone, Wi-Fi to real mobile networks, torrent transfers with
  real peers, SAF permission revocation, a full disk.

## Release

Run the **Release** workflow with the new `version_name` and a higher `version_code`. It signs with the
existing key from the repository secrets and refuses to publish without it. Never replace that key: installed
apps could no longer update.
