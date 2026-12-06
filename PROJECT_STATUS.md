# Deeper Download — project status

Package `com.deeper.download`, developer Deepe. No account, no ads, no telemetry.

Current state is on branch `phase-3-browser` (phase 2 is merged to `main`; phase 3 is not).

## Browser redesign (branch `phase-4-browser-design`, from `fix/arm64-only`, not merged)

- New browser UI (start page, bottom bar, menu sheet, full-screen tabs, bookmarks/reading list/history) plus security indicator, site icons, editable shortcuts, add to home screen, exit, reading list (links only). Downloads and torrent code unchanged; signing, applicationId and updater untouched.
- Verified on CI (2026-12-05): unit tests, lint, debug and release builds; emulator run (API 34 x86_64) passed all 10 steps.
- Not verified: real device, visual check of light/dark, accents, RTL, screen sizes, landscape; certificate-error indicator; exit while downloads are running.
- Known, older than this branch: onboarding "Skip" sits under the status bar (no status-bar inset in `OnboardingScreen`).

## Done

- **Download engine** — segmented downloader (up to 32 connections, pause/resume, speed limit), queue with a concurrency limit and network loss/return handling, foreground service with notifications, link/page analyzer, JSON persistence. Downloads are saved directly into the final file (MediaStore on Android 10+, a `.part` file renamed in place on 7–9) and resume reopens the same file.
- **In-app browser** — WebView (Google as home page and search engine), back/forward/reload, fullscreen video, and pop-up/redirect blocking. It is a real tab in the app, not a placeholder. The address/search bar is fixed in code, not yet confirmed on a real device.
- **Ad and tracker blocking** — filter-list engine in the EasyList/EasyPrivacy format (lists downloaded at runtime, plus built-in seed lists), cosmetic hiding, and a protection sheet with block counters, list updates, and allowed sites.
- **Media detection** — video and other media are detected from page requests and from the page itself (tags, links, Open Graph), with a floating download button and a sheet listing what was found. Cookies and Referer are sent for browser-found media.
- **Video pages (yt-dlp)** — yt-dlp runs inside the app (Chaquopy) for pages of known video sites and for YouTube playlists. Picture and sound that come as separate files are downloaded and joined with Android's own muxer (MP4 with H.264 and AAC only). Not yet tested on a real device.
- **HLS** — playlist parser and downloader: quality (variant) choice, segments joined into one file, AES-128 decryption, resume per segment.
- **YouTube** — NewPipe Extractor v0.27.1 (see THIRD_PARTY_NOTICES.md): a pasted watch / Shorts / `youtu.be` link is extracted before the generic HTML probe and offers combined video+sound qualities plus sound-only streams, downloaded with the existing segmented downloader; on a YouTube page in the browser the video itself is listed as detected media with the same choices. Combined formats only — picture-only tracks are shown disabled, because there is still no merge (see "Audio merge" below). Not supported: live broadcasts, playlists, DASH, and videos that need signing in (age-restricted, private, paid, geo-blocked); those fail with a clear message instead of "no media found". Device checklist below.
- Screens for Downloads, Browser, and Settings; design system with 8 languages and light/dark/system themes. Unit tests cover the engine, HLS, the filter engine, and media detection, and an emulator workflow in the repo walks the main flow, including browser detection and MP4 + HLS downloads.

## In progress: WebView engine modernization (branch `feature/webview-engine-modernization`, not merged)

Code written but **not yet compiled or tested on CI or a device**: AndroidX WebKit 1.18.0 dependency, provider detection and
Settings engine page, real user agent, profile-based private tabs, renderer-crash recovery, explicit security policy.
See `docs/BROWSER_ENGINE.md` for what is and is not done.

## Found on device

- The user installed the app on a phone: the browser start screen had no visible search bar. (The fix is in code; see the browser line above.)

## Not done yet

- **Torrent** — the engine, magnet support and the Torrent tab exist on branch `phase-3-browser-ui` (see `torrent/`); this status file previously said otherwise.
- **yt-dlp** — not integrated; the `YtDlp*` builders in `core/` are still dead code with no runner or binary. YouTube downloads use NewPipe Extractor instead (see above); yt-dlp is not needed for them.
- **Audio merge** — no FFmpeg and no MediaMuxer merge path. HLS variants whose audio is a separate stream are skipped, and YouTube picture-only tracks are shown disabled, because video and audio cannot be merged yet. Combined YouTube formats (up to 720p in practice) need no merge.
- **Scheduling** — downloads cannot be set to start at a chosen time; the engine only pumps its queue immediately, up to the concurrency limit.
- **Browser tabs and history** — exist on branch `phase-3-browser-ui` (tabs, history and bookmarks in `core/` + `BrowserStore`); this status file previously said otherwise.
- **Batch download** — exists on branch `phase-3-browser-ui` (batch import sheet + `startBatch`); this status file previously said otherwise.
- **YouTube playlists** — a playlist link is refused with a clear message; only single videos download.
- **YouTube live and DASH** — live broadcasts and DASH manifests are not downloaded; the app has a DASH manifest parser but no DASH downloader.
- **Link import** — no importing a list of links from a file, and no export.
- **Expired-link refresh** — if a link expires (e.g. HTTP 403/410), it is not re-resolved automatically; the link has to be added again.

## Known limits

- HLS: DASH (`.mpd`), live streams, and SAMPLE-AES/DRM are not supported; `blob:` video cannot be downloaded.
- YouTube: only combined (picture + sound) formats and sound-only streams download; picture-only tracks need a merge that does not exist yet, so the highest downloadable combined quality is what YouTube offers combined (usually 720p or lower). Live, playlists, DASH, and sign-in-only videos are not supported (see above).
- SAF custom folder not built yet.
- Nothing published to the Updates repo.
- Light theme muted text (#8794A7) is below AA contrast; the UI uses secondary text for essential info. Translations are machine-quality.

## Device test checklist — YouTube (not run in CI; run on a real phone)

CI only proves the code compiles and the unit tests pass. Before calling
YouTube done, run each of these on a phone and confirm the result:

1. **Watch link** (`youtube.com/watch?v=…`) pasted in Add link: qualities are offered, the chosen one downloads with sound, and the file plays.
2. **Shorts link** (`youtube.com/shorts/…`): same as a watch link.
3. **`youtu.be` link**: same as a watch link.
4. **Playlist link** (`youtube.com/playlist?list=…`): refused with the playlist message, no crash, no hang.
5. **Age-restricted / sign-in video**: refused with the "not available without signing in" message (the app has no sign-in; this must fail cleanly, not hang).
6. **1080p**: the 1080p picture-only track is shown disabled in the browser sheet with the separate-audio note, and is not offered in the add-link sheet; the best combined quality downloads with sound. A merged 1080p file with sound is NOT expected in this version.
7. **Live broadcast**: reported as stream-only / unsupported, no crash, no endless loading.
8. **Browser capture**: open a YouTube video in the browser tab, open the media sheet — the video is listed with its qualities; downloading one saves it under the video title.
9. **Regression**: a direct MP4 link and an HLS link still download exactly as before.
10. **Re-extraction**: after the first download, paste the same link again later — a fresh extraction must still work (stream addresses expire).
