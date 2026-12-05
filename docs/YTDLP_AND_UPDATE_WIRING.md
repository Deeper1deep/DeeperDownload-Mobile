# Wiring guide — yt-dlp support and in-app updates

Companion to the pure logic in `core/` (`MiniJson`, `YtDlpInfo`,
`YtDlpCommand`, `YtDlpProgress`, `MergePlan`, `AppUpdate`). Everything
there is platform-free and unit-tested; this page says how the engine and
the app shell should call it. Nothing in this PR wires anything yet.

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

A separate public repository, **DeeperDownload-Mobile-Updates**, holds
one file, `manifest.json`, on its default branch, read over HTTPS from
the raw URL:

```
https://raw.githubusercontent.com/Deeper1deep/DeeperDownload-Mobile-Updates/main/manifest.json
```

Each release publishes the APK as a GitHub Release asset **in that repo**
and updates `manifest.json` in the same commit. (The app repo itself
stays free of binaries.)

### The manifest format (exact)

```json
{
  "versionName": "2.4.0",
  "versionCode": 24,
  "apkUrl": "https://github.com/Deeper1deep/DeeperDownload-Mobile-Updates/releases/download/v2.4.0/app-release.apk",
  "sha256": "<lowercase hex SHA-256 of the APK file>",
  "sizeBytes": 8388608,
  "notes": "What changed, one or two lines.",
  "minVersionCode": 20,
  "publishedAt": "2026-12-01"
}
```

`versionName`, `versionCode`, `apkUrl`, `sha256` and `sizeBytes` are
required (the parser rejects the document without them); `notes`,
`minVersionCode` (default 0) and `publishedAt` are optional.
`parseReleaseManifest` in `core/AppUpdate.kt` reads exactly this shape.

### The check flow (app shell, later PR)

1. On app start (at most once a day), download `manifest.json` with the
   app's OkHttp client and `parseReleaseManifest` it. Any failure —
   offline, bad JSON — means "no update information", silently.
2. `decideUpdate(installedVersionCode, manifest)`:
   `UP_TO_DATE` → do nothing. `UPDATE_AVAILABLE` → show the update row
   in Settings (version name + notes). `FORCED` (install below
   `minVersionCode`) → the same row, not dismissible, worded as
   required.
3. On the user's tap, download `apkUrl` as a normal download item into
   the app's cache directory, showing `sizeBytes` as the expected total.
4. Before offering the install, verify the file:
   `verifySha256(apkInputStream, manifest.sha256)` must pass, and the
   APK's signing certificate must match the installed app's —
   read both fingerprints (installed: `PackageManager` signing info;
   the downloaded APK: `getPackageArchiveInfo` with signing flags) and
   compare them with `certFingerprintsMatch`. Either check failing
   deletes the file and shows an error; an APK signed with a different
   key must never reach the installer.
5. Hand the verified file to the system installer
   (`ACTION_VIEW` with a `FileProvider` URI, `application/vnd.android.package-archive`).
   Android itself re-checks the signature at install time; steps 4–5 are
   the app's own guarantee that what it downloaded is what the manifest
   promised.
