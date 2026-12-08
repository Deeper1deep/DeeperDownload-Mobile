# Deeper Download

**Deeper Download** is a free Android download manager with a built-in
browser, stream downloads and torrents. No account, no ads, no telemetry —
your downloads stay on your phone.

The app is translated into 8 languages (Arabic, English, German, Spanish,
French, Portuguese, Russian, Turkish) and follows your system theme.

العربية: [README.ar.md](README.ar.md)

## Features

- **Download engine** — up to 32 connections per file, pause and resume that
  survives network loss, app restarts, updates and reboots, retries with
  growing delays, a size check before a file is shown as finished, a queue,
  speed limits and scheduled start windows.
- **Network rules** — one view of the connection for the whole app. A sign-in
  (captive portal) page counts as offline. *Wi-Fi only* covers file, stream
  and torrent transfers.
- **Browser** — tabs, private tabs (on devices whose WebView supports separate
  profiles), history, bookmarks, reading list, ad and tracker blocking.
- **Media detection** and a quality picker; pages of video sites are read by
  yt-dlp and NewPipe Extractor.
- **Streams** — HLS (including AES-128) and static MPEG-DASH; picture and sound
  are joined with FFmpeg. Optional MP3 conversion and trimming.
- **Torrents** — magnet links and `.torrent` files in their own foreground
  service, with pause/resume, recovery, and export to `Download/Deeper`.
  A finished torrent seeds until its share ratio reaches 1.0, then is saved.
- **Storage** — `Download/Deeper` or a folder you choose; existing files are
  never overwritten.

## Limitations

- Phones with 64-bit ARM (`arm64-v8a`) only; Android 7.0 or newer.
- No DRM-protected content. No live DASH, and no DASH with more than one
  period: both are refused with a message, not saved incomplete.
- Android and phone makers can stop background work. The app restores its
  downloads when the system lets it run again; it cannot promise to run
  without interruption. On Android 15 and newer the system limits how long a
  download may run in the background, and after a reboot you may have to tap
  the notification to continue.
- Private tabs' downloads are made without your normal cookies, so a file that
  needs a sign-in done in a private tab may be refused by the server.

Project status in detail: [PROJECT_STATUS.md](PROJECT_STATUS.md).

## Building and testing

JDK 17, Android SDK 35 and Python 3.11 (for the embedded yt-dlp).

```sh
./gradlew testDebugUnitTest lintDebug   # tests and lint
./gradlew assembleDebug                 # debug APK
```

In GitHub Actions:

- **Build and check** — unit and integration tests, lint, debug and release
  builds, native library check.
- **Emulator test** — drives the app on an Android 14 emulator, including
  DASH, recovery after closing, updating and rebooting, network loss,
  Wi-Fi only and the torrent service.
- **Release** — builds the signed APK with the repository's signing secrets,
  verifies it and publishes it to
  [DeeperDownload-Updates](https://github.com/Deeper1deep/DeeperDownload-Updates/releases).

Pinned packages and how to update yt-dlp: [docs/DEPENDENCIES.md](docs/DEPENDENCIES.md).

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
