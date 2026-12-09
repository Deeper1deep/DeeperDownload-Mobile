# Release Notes — Deeper Download 1.6.0

**Version:** 1.6.0 (versionCode 160)
**License:** GNU General Public License v3.0 (GPL-3.0)

## New

- MPEG-DASH (`.mpd`) downloads: pick a quality; picture and sound are joined.
  Live, DRM-protected and multi-period streams are refused with a message.
- Picture and sound pieces (HLS, DASH, YouTube) are joined with Android's own muxer when they are
  H.264/AAC; ffmpeg handles the rest and is stopped if it stalls.
- Torrents run in their own foreground service with a notification, show upload
  speed and connections, and follow *Wi-Fi only*.

## Fixed

- A passing timeout or DNS failure no longer fails a download for good.
- Pausing at the last moment no longer leaves a download stuck in "saving".
- A new file never replaces an existing one with the same name.
- A damaged download or torrent list no longer leads to files being deleted.
- A public network's sign-in page is no longer treated as a working connection.
- Downloads started by a private tab no longer send your normal cookies.
- Downloads come back after the app is updated.

## Under the hood

yt-dlp and its Python packages are pinned; at most two page readings run at once.

---

# Release Notes — Deeper Download 0.1.0

**Version:** 0.1.0 (versionCode 1)
**Date:** 2026-12-03
**License:** GNU General Public License v3.0 (GPL-3.0)

The first release of Deeper Download: a download manager with a
built-in browser, made to be fast, private and honest. No accounts,
no ads, no tracking — everything stays on your phone.

## Highlights

- **A download engine that does not give up.** Files are downloaded
  in parallel parts (up to 32 connections), paused and resumed at
  will, and resumed after the app or the phone restarts. Links can
  be added by pasting, by sharing from any app, in batches, or from
  the built-in browser.
- **A real little browser.** Tabs (up to 20, restored between
  sessions), incognito tabs, per-tab desktop mode, find in page,
  text size, history with search and clear-by-range, and bookmarks
  with folders plus HTML import/export (Chrome/Firefox format).
- **Ad and tracker blocking.** EasyList and EasyPrivacy, per-list
  switches, your own custom rules, an allowed-sites list with
  counters, and privacy toggles for third-party cookies and
  Do Not Track.
- **Media downloads with a quality picker.** Pages are scanned for
  videos, audio and files; when several qualities exist you pick
  one, and the file is named after the page title.
- **Torrents, without the baggage.** Magnet links and `.torrent`
  files, progress with peers and seeds, automatic export of
  finished files to `Download/Deeper/Torrents`, and an optional
  Wi-Fi-only gate. No seeding, by design.
- **Your data stays yours.** Export your download links (text or
  JSON), import link lists, and read the full story in
  `docs/PRIVACY.md`. A local diagnostics log (Settings → About →
  Diagnostics) records the app's own errors to help with problems;
  it is never sent anywhere.
- **Considered details.** A short first-run intro, notifications
  asked for at the first download (never at launch), a "What's New"
  note after updates, dark and light themes with accent colors,
  full Arabic and English interfaces plus German, Spanish, French,
  Portuguese, Russian and Turkish.

## Known limits in this release

- A custom save folder can be chosen in Settings and is stored,
  but the engine does not use it yet; files go to
  `Download/Deeper`.
- Incognito tabs clear history and traces, but Android gives the
  app one shared cookie store, so cookies are not fully isolated
  per tab.
- Downloads do not retry failed HTTP requests automatically yet;
  tap Resume to retry.

## Documentation

- User Guide: `docs/USER_GUIDE.md` (Arabic: `docs/USER_GUIDE.ar.md`)
- FAQ: `docs/FAQ.md` (Arabic: `docs/FAQ.ar.md`)
- Privacy: `docs/PRIVACY.md`
