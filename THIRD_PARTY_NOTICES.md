# Third-party notices

Deeper Download is licensed under the GNU General Public License v3.0 (see
[LICENSE](LICENSE)). The libraries and fonts it uses keep their own
licenses, listed below. This list follows the dependencies declared in
`app/build.gradle.kts` and the license texts bundled in
`app/src/main/assets/licenses/`.

## Runtime libraries

| Component | Used for | License |
| --- | --- | --- |
| AndroidX — Core KTX, Activity Compose, Lifecycle (runtime, viewmodel-compose), Compose UI, Material 3, Material Icons Extended, AppCompat, Core Splashscreen, WebKit, WorkManager (Google) | App framework and UI | Apache License 2.0 |
| Kotlin standard library (JetBrains) | The app's programming language runtime | Apache License 2.0 |
| Kotlinx Coroutines for Android (JetBrains) | Concurrency | Apache License 2.0 |
| OkHttp (Square) | HTTP client | Apache License 2.0 |
| NewPipe Extractor v0.27.1 (Team NewPipe) | YouTube stream extraction (via JitPack) | GNU General Public License v3.0 — see the compatibility note below |
| libtorrent4j (Alden Torres) | Torrent engine bindings (torrent support in development) | MIT License — text in `app/src/main/assets/licenses/libtorrent4j-MIT.txt` |
| libtorrent (Arvid Norberg) | The native torrent library inside libtorrent4j | BSD 3-Clause License — text in `app/src/main/assets/licenses/libtorrent-BSD-3-Clause.txt` |
| AndroidX Browser (Google) | Chrome Custom Tabs, used to open a page in Chrome | Apache License 2.0 |
| yt-dlp (the yt-dlp contributors) | Reads video pages of many sites and lists their formats; runs inside the app through Chaquopy | The Unlicense (public domain) |
| FFmpegKit, maintained continuation (dev.ffmpegkit-maintained) and FFmpeg (the FFmpeg developers) | Joins VP9, AV1 and WebM pictures with sound, and turns sound into MP3 (LAME), without re-encoding pictures; linked as a separate shared library | GNU Lesser General Public License 3.0 — text in `app/src/main/assets/licenses/ffmpeg-kit-LGPL-3.0.txt` |
| Chaquopy (Chaquo Ltd) | Runs Python inside the app | MIT License |
| Python (Python Software Foundation) | The interpreter that runs yt-dlp | PSF License Agreement |
| certifi | Certificate bundle used by yt-dlp's Python HTTPS | Mozilla Public License 2.0 |
| requests | HTTP library used by yt-dlp | Apache License 2.0 |
| urllib3 | HTTP library used by requests | MIT License |
| websockets | WebSocket library used by yt-dlp | BSD 3-Clause License |

### Licence compatibility — NewPipe Extractor

NewPipe Extractor is licensed under the GNU General Public License
version 3.0, the same licence as Deeper Download itself (see
[LICENSE](LICENSE), whose full text is the GPL-3.0 text and also
covers the extractor — no separate copy is bundled). The extractor is
used unmodified as a library dependency; no GPL-incompatible
dependency was added with it. Its transitive runtime dependencies
(jsoup, protobuf-javalite, Rhino, nanojson) ship with the app through
the extractor's own dependency metadata.

## Filter lists (downloaded at runtime)

The ad and tracker blocker downloads these lists from easylist.to; they
are not bundled in the app. Both are used under the GPL v3-or-later option
of their dual licence. Full details: [docs/FILTER_LISTS_LICENSES.md](docs/FILTER_LISTS_LICENSES.md).

| List | License |
| --- | --- |
| EasyList (The EasyList authors) | Dual: GNU GPL v3 or later, or CC BY-SA 3.0 or later |
| EasyPrivacy (The EasyList authors) | Dual: GNU GPL v3 or later, or CC BY-SA 3.0 or later |

The two small starter lists bundled in `app/src/main/assets/filters/`
(seed_ads.txt, seed_trackers.txt) are Deeper Download's own files and are
covered by the app's GPL-3.0 licence.

## Fonts bundled in the app

| Font | License |
| --- | --- |
| Inter (The Inter Project Authors) | SIL Open Font License 1.1 — text in `app/src/main/assets/licenses/Inter-OFL.txt` |
| IBM Plex Sans Arabic (IBM) | SIL Open Font License 1.1 — text in `app/src/main/assets/licenses/IBMPlexSansArabic-OFL.txt` |

## Test-only libraries

These are used by the unit tests only and are not part of the shipped app.

| Component | License |
| --- | --- |
| JUnit 4 | Eclipse Public License 1.0 |
| MockWebServer (Square) | Apache License 2.0 |
| Kotlinx Coroutines Test (JetBrains) | Apache License 2.0 |
| org.json (JSON.org) | The JSON License |

The full text of the Apache License 2.0 is available at
<https://www.apache.org/licenses/LICENSE-2.0>.
