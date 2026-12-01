# Deeper Download — Project Status

## Purpose
Android app (by Deepe) to download videos and files from a pasted link. Original code; the idea is similar to existing downloader apps but nothing is copied from them.

## Stack and fixed facts (do not lose)
- Kotlin 2.0.21, Jetpack Compose (BOM 2024.12.01), Material 3, AGP 8.7.3, Gradle 8.9 wrapper, JDK 17
- applicationId: `com.deeper.download` (debug builds add `.debug`)
- minSdk 26, target/compile 35
- Arabic is the default language (RTL), English in `values-en`
- Signing: release keystore is NOT in the repo. CI reads GitHub Secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` (`deeperdownload`), `KEY_PASSWORD`. Never regenerate this key: a different key breaks in-place updates.
- Update repo: `Deeper1deep/DeeperDownload-Updates` (releases + `latest.json`). Publishing needs secret `UPDATES_REPO_TOKEN` (fine-grained token, Contents: read/write on the Updates repo).
- Release APK signing certificate SHA-256: `19:AF:7A:0A:AB:E1:53:66:D3:0A:7C:63:22:A4:E6:AE:BF:3A:6B:9C:AB:21:C8:47:DA:54:EE:AE:38:BB:57:94`

## Done (phase 1: skeleton and CI)
- Gradle project, manifest, adaptive icon, dark/light theme
- Screens: Home (link field, paste, validation, analyze button), Downloads (empty state), Settings/About (developer Deepe, version)
- Unit test for link validation
- `.github/workflows/build.yml`: tests + lint + debug APK on every push/PR
- `.github/workflows/release.yml`: manual, builds signed release APK, verifies signature, optional publish to Updates repo

## Not verified yet
- Nothing has been compiled or run: the authoring environment has no Android SDK. First verification is the first GitHub Actions run.
- Release workflow has never run; no APK has been built, installed or published.

## Not built yet
- Download engine (link analysis, quality list, downloading, queue, pause/resume)
- Foreground service and notifications, storage handling
- In-app update check/install (reads `latest.json`)

## Next step
1. Add the four signing secrets (and `UPDATES_REPO_TOKEN` before publishing).
2. Confirm the first `Build and check` run is green; fix any error it reports.
3. Run `Signed release` with publish off, check the signature summary, then phase 2 (engine).
