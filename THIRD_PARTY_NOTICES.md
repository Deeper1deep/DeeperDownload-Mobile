# Third-party notices

Deeper Download is licensed under the GNU General Public License v3.0 (see
[LICENSE](LICENSE)). The libraries and fonts it uses keep their own
licenses, listed below. This list follows the dependencies declared in
`app/build.gradle.kts` and the license texts bundled in
`app/src/main/assets/licenses/`.

## Runtime libraries

| Component | Used for | License |
| --- | --- | --- |
| AndroidX — Core KTX, Activity Compose, Lifecycle (runtime, viewmodel-compose), Compose UI, Material 3, Material Icons Extended, AppCompat, Core Splashscreen (Google) | App framework and UI | Apache License 2.0 |
| Kotlin standard library (JetBrains) | The app's programming language runtime | Apache License 2.0 |
| Kotlinx Coroutines for Android (JetBrains) | Concurrency | Apache License 2.0 |
| OkHttp (Square) | HTTP client | Apache License 2.0 |
| libtorrent4j (Alden Torres) | Torrent engine bindings (torrent support in development) | MIT License — text in `app/src/main/assets/licenses/libtorrent4j-MIT.txt` |
| libtorrent (Arvid Norberg) | The native torrent library inside libtorrent4j | BSD 3-Clause License — text in `app/src/main/assets/licenses/libtorrent-BSD-3-Clause.txt` |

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
