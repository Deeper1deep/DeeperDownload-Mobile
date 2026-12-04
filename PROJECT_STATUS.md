# Deeper Download — project status

Package `com.deeper.download`, developer Deepe. Original code only. No account, no ads, no telemetry.

Current state is on branch `phase-3-browser` (phase 2 is merged to `main`; phase 3 is not).

## Done

- **Download engine** — segmented downloader (up to 32 connections, pause/resume, speed limit), queue with a concurrency limit and network loss/return handling, foreground service with notifications, link/page analyzer, JSON persistence. Downloads are saved directly into the final file (MediaStore on Android 10+, a `.part` file renamed in place on 7–9) and resume reopens the same file.
- **In-app browser** — WebView (Google as home page and search engine), back/forward/reload, fullscreen video, and pop-up/redirect blocking. It is a real tab in the app, not a placeholder. The address/search bar is fixed in code, not yet confirmed on a real device.
- **Ad and tracker blocking** — filter-list engine in the EasyList/EasyPrivacy format (lists downloaded at runtime, plus built-in seed lists), cosmetic hiding, and a protection sheet with block counters, list updates, and allowed sites.
- **Media detection** — video and other media are detected from page requests and from the page itself (tags, links, Open Graph), with a floating download button and a sheet listing what was found. Cookies and Referer are sent for browser-found media.
- **HLS** — playlist parser and downloader: quality (variant) choice, segments joined into one file, AES-128 decryption, resume per segment.
- Screens for Downloads, Browser, and Settings; design system with 8 languages and light/dark/system themes. Unit tests cover the engine, HLS, the filter engine, and media detection, and an emulator workflow in the repo walks the main flow, including browser detection and MP4 + HLS downloads.

## In progress: WebView engine modernization (branch `feature/webview-engine-modernization`, not merged)

Code written but **not yet compiled or tested on CI or a device**: AndroidX WebKit 1.18.0 dependency, provider detection and
Settings engine page, real user agent, profile-based private tabs, renderer-crash recovery, explicit security policy.
See `docs/BROWSER_ENGINE.md` for what is and is not done.

## Found on device

- The user installed the app on a phone: the browser start screen had no visible search bar. (The fix is in code; see the browser line above.)

## Not done yet

- **Torrent** — no torrent engine and no magnet support. The Torrent tab is still a "coming soon" screen; only a torrent file category/filter exists.
- **yt-dlp** — not integrated; no extractor-based site downloads.
- **Audio merge** — no FFmpeg. HLS variants whose audio is a separate stream are skipped, because video and audio cannot be merged yet.
- **Scheduling** — downloads cannot be set to start at a chosen time; the engine only pumps its queue immediately, up to the concurrency limit.
- **Browser tabs and history** — the browser holds a single page; there are no multiple tabs, no browsable history, and no bookmarks.
- **Batch download** — links are added one at a time in the add-link sheet (a single URL field, first URL taken from the clipboard).
- **Link import** — no importing a list of links from a file, and no export.
- **Expired-link refresh** — if a link expires (e.g. HTTP 403/410), it is not re-resolved automatically; the link has to be added again.

## Known limits

- HLS: DASH (`.mpd`), live streams, and SAMPLE-AES/DRM are not supported; `blob:` video cannot be downloaded.
- SAF custom folder not built yet.
- Nothing published to the Updates repo.
- Light theme muted text (#8794A7) is below AA contrast; the UI uses secondary text for essential info. Translations are machine-quality.
