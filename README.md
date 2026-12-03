# Deeper Download

**Deeper Download** is a free Android download manager: resumable downloads, a
built-in browser that finds the media on a page, HLS stream downloads, and
torrent support on the way. No account, no ads, no telemetry — your downloads
stay on your phone.

The app is translated into 8 languages (Arabic, English, German, Spanish,
French, Portuguese, Russian, Turkish) and follows your system theme
(light / dark / system).

العربية: [README.ar.md](README.ar.md)

## Features

What is in the app today:

- **Download engine** — segmented downloads with up to 32 connections per
  file, pause and resume that survives network loss and app restarts, a
  queue with a concurrency limit, per-file and global speed limits, and a
  foreground service with progress notifications.
- **Link and page analyzer** — paste a file link or a page link; the app
  probes it and lists the downloadable files it finds.
- **Built-in browser** — a real browser tab with Google as home page and
  search engine, back/forward/reload, and fullscreen video.
- **History and bookmarks** — the pages you visit are kept in a local
  history (newest first, with a clear-all option), and a star in the toolbar
  bookmarks the current page. Both are stored on the device only.
- **Ad and tracker blocking** — an EasyList/EasyPrivacy-format filter engine
  with cosmetic hiding, per-site allowances, block counters, and lists that
  update at runtime.
- **Media detection** — videos, audio, images and files on a page are
  detected from its requests and its content, and offered in one sheet,
  with the page's cookies and referer sent along.
- **HLS downloads** — playlist parsing with quality (variant) choice,
  segments joined into a single file, AES-128 decryption, and resume per
  segment.
- **Downloads management** — search, filters (active, completed, videos,
  torrents), multi-select pause/resume/remove, and per-download details.
- **Batch import** — paste many links at once, or any text containing
  links: the app shows the valid unique links it found, warns about and
  skips the ones already in your downloads, and adds the rest in one go.
  The single-link flow warns about duplicates too.
- **8 languages** and light/dark/system themes.

Planned (not in the app yet):

- **Torrent** — magnet links and `.torrent` files (the Torrent tab is
  currently a "coming soon" screen).
- **Browser tabs.**
- **Scheduled downloads** — start a download at a chosen time.
- **Expired-link refresh** — re-resolving links that fail with HTTP 403/410.
- **yt-dlp integration and audio merge** for sites and streams the built-in
  engine cannot handle alone.

Project status in detail: [PROJECT_STATUS.md](PROJECT_STATUS.md).

## Building

You need Android Studio (or a standalone Android SDK) with:

- JDK 17
- Android SDK platform 35 and build tools

Then:

```sh
./gradlew assembleDebug
```

Run the unit tests with:

```sh
./gradlew testDebugUnitTest
```

## License

Deeper Download is free software, released under the
**GNU General Public License v3.0** — see [LICENSE](LICENSE) for the full
text. You may use, study, share and modify it under the terms of that
license.

The libraries and fonts the app uses keep their own licenses; they are
listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md), and the license
texts bundled with the app live in `app/src/main/assets/licenses/`.

## Credits

Created by **Deeper** — [t.me/llil7y](https://t.me/llil7y)
