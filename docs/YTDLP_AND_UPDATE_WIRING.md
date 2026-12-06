# Wiring guide — yt-dlp support and in-app updates

Companion to the pure logic in `core/` (`MiniJson`, `YtDlpInfo`,
`YtDlpCommand`, `YtDlpProgress`, `MergePlan`, `AppUpdate`). Everything
there is platform-free and unit-tested; this page says how the engine and
the app shell should call it. Part 1 (yt-dlp) is not wired yet; Part 2
(in-app updates) is wired in `platform/AppUpdateChecker`,
`platform/AppUpdateInstall`, and `ui/AppUpdateViewModel`.

## Part 1 — yt-dlp downloads

### Getting the info

1. Run yt-dlp once per URL with `-J` (add `--no-playlist` for a single
   video, or `--flat-playlist` when only the entry list is needed) and
   feed stdout to `parseYtDlpJson`. The result is a `YtVideoInfo`:
   metadata, `formats` (with sizes — exact or approximate, flagged),
   merged subtitle languages, and playlist `entries` (1-based index, id,
   title, URL).
2. Show the quality picker from `formats` (the browser's
   `core/QualityOptions` labelling works for these too: height +
   `Format.bytes`).

### Downloading

1. Build the arguments with `buildYtDlpArgs(YtDlpOptions(...))` and run
   them as an argument array (`ProcessBuilder(binaryPath, *args)`) —
   never through a shell. The builder already emits `--newline` (one
   progress event per line), the format selector
   (`bestvideo[height<=H]+bestaudio/best`, or `bestaudio` + `-x` for
   audio-only), the output template `<dir>/<cleaned title>.%(ext)s`,
   subtitle flags, `--referer` / `--user-agent` / `--cookies` when the
   page needs them (take them from the browser session, like the media
   detector's `RequestHeaders`), playlist range/items, and
   `--limit-rate` from the app's speed-limit setting.
2. Read stdout line by line and pass each line to
   `parseYtDlpProgress`: percent / bytes / speed / ETA while
   downloading, then the MERGING and POSTPROCESSING stages. Map them onto
   the `DownloadItem` the same way the segmented downloader reports
   progress; a null result means the line is chatter — log it, ignore it.
3. The process's exit code decides success; the final file name comes
   from the output template (list the directory or capture the
   `[download] Destination:` / `[Merger]` lines — the parser marks the
   former as a DOWNLOADING-stage event).

### Merging separate video + audio

When the chosen format pair lands as two files, call
`planMerge(videoTrack, audioTrack)` with the files' names, durations
(from the `YtFormat`s or a `MediaExtractor` probe) and codecs:

- `muxerCanMerge == true` (h264 + aac → mp4): merge in-process with
  `MediaMuxer` — no external tool needed.
- Otherwise `needsExternalMuxer == true`: let yt-dlp itself do the merge
  (do not pass `-x`/separate formats; its ffmpeg step handles it), with
  the plan's `container` as the target (`--merge-output-format`).
  A large `durationMismatchMs` means the pair is probably wrong — fail
  loudly instead of producing an out-of-sync file.

This follows the order set in `docs/SPEC_ytdlp_and_merge.md`: platform
remuxer first, yt-dlp/ffmpeg second.

## Part 2 — In-app updates

### Where the manifest lives

A separate public repository, **DeeperDownload-Updates**, holds one
file, `latest.json`, on its default branch, read over HTTPS from the
raw URL:

```
https://raw.githubusercontent.com/Deeper1deep/DeeperDownload-Updates/main/latest.json
```

Each release publishes the APK as a GitHub Release asset **in that repo**
and updates `latest.json` in the same commit. (The app repo itself
stays free of binaries.) The release workflow
(`.github/workflows/release.yml` in the app repo) writes exactly the
fields below — it never writes `notes`, `minVersionCode`, or
`publishedAt`, so a release-published manifest cannot trigger a forced
update until the workflow is changed to write `minVersionCode`. The
parser and the forced-update logic are implemented anyway, for when it
does.

### The manifest format (exact)

```json
{
  "versionName": "2.4.0",
  "versionCode": 24,
  "apkUrl": "https://github.com/Deeper1deep/DeeperDownload-Updates/releases/download/v2.4.0/DeeperDownload-2.4.0.apk",
  "sha256": "<lowercase hex SHA-256 of the APK file>",
  "sizeBytes": 8388608,
  "signingCertSha256": "<lowercase hex SHA-256 of the release signing certificate>"
}
```

`versionName`, `versionCode`, `apkUrl`, `sha256` and `sizeBytes` are
required (the parser rejects the document without them);
`signingCertSha256`, `notes`, `minVersionCode` (default 0) and
`publishedAt` are optional and default to empty/zero when absent.
`parseReleaseManifest` in `core/AppUpdate.kt` reads exactly this shape.
`signingCertSha256` is parsed for the record only: installation is
never gated on it (see step 4).

### The check flow (app shell, wired in `ui/AppUpdateViewModel` and `platform/AppUpdateChecker`)

1. On app start (at most once per 12 hours, throttled by the pure
   `shouldCheckUpdate` in `core/AppUpdate.kt` with the last-check time
   stored in `SettingsRepository`), fetch `latest.json` with a bare
   OkHttp client (no browser request context, no WebView cookies) and
   `parseReleaseManifest` it. Any failure — offline, timeout, HTTP
   error, a redirect away from `raw.githubusercontent.com`, bad JSON —
   means "no update information", silently. A manual "Check for
   updates" row in Settings always fetches (bypassing the throttle)
   and shows the result.
2. `decideUpdate(installedVersionCode, manifest)`:
   `UP_TO_DATE` → do nothing. `UPDATE_AVAILABLE` → a dismissible
   banner on the Downloads tab (dismissed per version, stored in
   `SettingsRepository`) and an update row in Settings (version name +
   size + Update button). `FORCED` (install below `minVersionCode`) →
   a non-dismissible blocking dialog that offers the Update action and
   never strands the user: a failed download or a missing install
   permission shows its error and a Retry / open-Settings action
   inside the same flow.
3. Nothing downloads without the user tapping Update. A confirmation
   dialog shows the size (and a mobile-data warning when the current
   network is metered and not Wi-Fi, from `NetworkMonitor`). The APK
   is then downloaded into the app's internal cache directory
   (`cacheDir/updates/`, shared with the installer through a
   `cache-path` entry in `file_paths.xml`) — never as a normal
   download item, so it never appears in the Downloads list — with
   progress and cancel; a partial file is deleted on cancel or
   failure. Only `https` URLs on `github.com`,
   `objects.githubusercontent.com`, or `release-assets.githubusercontent.com`
   are accepted, on both the initial URL and the final URL after
   redirects (`isAllowedUpdateUrl` / `isAllowedUpdateHost` in
   `core/AppUpdate.kt`), and downloading aborts if more bytes arrive
   than `sizeBytes` promises.
4. Before offering the install, verify the file: its size must equal
   `sizeBytes` and `verifySha256(apkInputStream, manifest.sha256)`
   must pass (`verifyApkFile` in `core/AppUpdate.kt`). Either check
   failing deletes the file and shows an error; an unverified file
   must never reach the installer. The manifest's `signingCertSha256`
   is not compared: Android's installer already enforces same-signer
   updates for release builds, and debug builds use a different
   (debug) certificate, so gating on it would block debug flows.
   (`certFingerprintsMatch` remains available in `core/AppUpdate.kt`
   for fingerprint comparison if a future flow needs it.)
5. Hand the verified file to the system installer
   (`ACTION_VIEW` with a `FileProvider` URI, `application/vnd.android.package-archive`,
   `REQUEST_INSTALL_PACKAGES` in the manifest). If installs from
   unknown sources are not allowed for this app, the user is shown
   an explanation and sent to
   `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` for this package;
   the permission is re-checked on return. There is no silent
   install. Android itself re-checks the signature at install time;
   steps 3–5 are the app's own guarantee that what it downloaded is
   what the manifest promised.
