# Feasibility: yt-dlp in the app + merging separate video/audio

Design and feasibility study only — no code. Written against `phase-3-browser`
(minSdk 24, targetSdk 35). All options below are free and open source. Sources are
linked inline and listed at the end; checked December 2026.

---

## 1. Running yt-dlp on Android

yt-dlp is a Python program, so "running yt-dlp" means shipping a Python interpreter
plus the yt-dlp script and running it as a subprocess. There are three real ways:

### Option A — youtubedl-android library (yausername)

- A Kotlin library that bundles a trimmed Python runtime, the yt-dlp script, and
  optional FFmpeg and aria2c modules, per ABI. Actively maintained (repo pushed to in
  November 2025, not archived). License: **GPL-3.0** — this is the single biggest
  decision in this document (see Risks).
- **Updates are built in:** `updateYoutubeDL()` downloads newer yt-dlp at runtime
  from three channels — STABLE (roughly monthly), NIGHTLY (daily), MASTER (per push).
  This matters more than any other feature here (see "when a site changes").
- Size: the Python + yt-dlp core is unavoidable in every option. The FFmpeg module is
  the heavy part — a comparable current fork (youtubedl-boom, built on the same
  foundation) measures its bundled FFmpeg at ~35.6 MB per ABI in the APK and ~150 MB
  on the device in its full build, vs ~6.6 MB / ~14 MB for its "lite" FFmpeg.
  Mitigations: ship only `arm64-v8a` + `armeabi-v7a`, drop x86/x86_64 (emulator-only
  for this app's audience), and use ABI splits so a phone downloads one ABI, not four.
- minSdk 24 in the current forks — exactly this app's minSdk. No change needed.

### Option B — Bundle it yourself (Python + yt-dlp by hand)

- Technically the same pieces: a Python build for Android packaged as native
  libraries (Android only executes native code from the APK's lib directory, which is
  why the runtime ships disguised as `.zip.so` files), the yt-dlp zipapp as a raw
  resource, your own updater, your own process/progress plumbing.
- Verdict: this is re-creating Option A and then maintaining it alone — Python
  security updates, per-ABI builds, Android W^X and scoped-storage changes. Weeks of
  work to reach parity with a library that already exists, and every future break is
  yours alone. **Rejected**, except as the fallback if the GPL terms of Option A are
  unacceptable and the feature is still wanted.

### Option C — No yt-dlp: keep improving the built-in extractors

- The app already finds media itself (`MediaDetector`, `HtmlMedia`, `LinkAnalyzer`).
  That covers direct files and HLS, and never breaks all at once — but it will never
  cover the long tail of sites yt-dlp handles, nor sites that need request signing or
  JavaScript. This remains the right default path; yt-dlp would be an *additional*
  route for links the built-in path cannot resolve, not a replacement.

### When a site changes (the extractor treadmill)

- yt-dlp's own documentation is blunt: the STABLE channel "is often stale and prone
  to external breakage (sites changing things on their end)", and NIGHTLY is the
  channel recommended for regular users. A site change therefore means: users on an
  old yt-dlp see extraction errors for that site until they update. Design rules:
  default the app to the **NIGHTLY** channel, check for an update at most weekly and
  on Wi-Fi only, show the installed yt-dlp version in Settings, and when an
  extraction fails, offer "Update yt-dlp and retry" before reporting the link dead.
- One known gap, stated plainly: full YouTube support in current yt-dlp also needs a
  JavaScript runtime (the yt-dlp-ejs component, e.g. Deno). The Android libraries do
  not bundle one (size), so YouTube may offer fewer formats or fail where desktop
  yt-dlp succeeds. Treat YouTube as best-effort, other sites as the main win.
- License fine print: yt-dlp's own code is Unlicense (public domain), but its
  PyInstaller executables are GPLv3+ and the zipapp carries ISC/MIT pieces. Inside
  Option A this is academic — the library's GPL-3.0 already governs the combination.

## 2. Merging video + audio, and TS → MP4

Both jobs in this app are **stream-copy remuxes** (`-c copy`): join an HLS video
variant with its separate audio track, or repackage the `.ts` that `HlsDownloader`
produces as `.mp4`. No re-encoding is needed, which keeps every option fast and
battery-cheap — and means no GPL *encoder* (x264/x265) is ever required.

### Option 1 — FFmpegKit (arthenica): do not adopt

- **FFmpegKit was retired on 1 April 2025.** The repository is archived and the
  prebuilt binaries were removed from Maven Central, so builds that reference
  `com.arthenica:ffmpeg-kit-*` now fail outright. Any tutorial still recommending it
  is out of date. The official continuation, ffmpeg-kit-next, is source-only (no
  binary releases). A community fork, `ffmpegkit-maintained`, does publish binaries
  to Maven Central (LGPL-3.0, minSdk 24) and keeps the same Java API — but it covers
  only `arm64-v8a` + `x86_64` (no 32-bit ARM) and is a young, small-team fork:
  usable as a fallback, risky as a foundation.

### Option 2 — The FFmpeg inside youtubedl-android

- If Option A is adopted with its FFmpeg module, merging comes with it: yt-dlp
  itself uses FFmpeg to merge `bv+ba` formats, and the same binary can remux the
  app's own HLS results. Cost is the size above, and the "lite" FFmpeg builds may
  lack some muxers/filters — verify the exact build covers `mpegts` in, `mp4` out,
  AAC/H.264 copy before relying on it.

### Option 3 — Android platform remuxer (MediaExtractor + MediaMuxer): no FFmpeg at all

- The platform can extract samples from both inputs and write one MP4 with
  `MediaMuxer`, stream-copying — **zero APK growth, zero new licenses**, available
  since long before minSdk 24. This covers the app's concrete cases: H.264 + AAC
  from HLS (TS segments or a separate `.m4a` audio track) into MP4.
- Limits, honestly: MP4 output only; both codecs must be MP4-compatible (VP9/Opus
  pairs, AV1, or odd audio codecs will fail); `MediaExtractor`'s TS support varies
  by device; timestamp quirks in some streams produce files FFmpeg would have fixed.
  Every failure is detectable, and the fallback is today's behaviour (the
  separate-audio variant stays disabled, the `.ts` stays a `.ts`).

### Not a merge tool: NextLib

- NextLib (`nextlib-media3ext`, GPL-3.0, actively released) is sometimes suggested
  here. It provides FFmpeg *decoders* for Media3 playback — it does not mux or merge
  files. Wrong tool for this job; not considered further.

## 3. How it plugs into this app

- **Merge first, yt-dlp second.** The remuxer is a small **(new)** `Remuxer` used at
  the end of the existing stream path: `DownloadEngine.transfer()` already branches
  on `item.isStream`; after `HlsDownloader` finishes, a remux step converts the
  joined file before `FileSaver.finish(...)` publishes it — the same finish path
  every download uses, into the same MediaStore/legacy locations. With a muxer
  present, `HlsDownloader` stops skipping separate-audio variants (today it picks
  the first variant with `!separateAudio`) and `BrowserScreen` enables those rows:
  the engine downloads video and audio as two stream items and remuxes the pair.
- **yt-dlp as a third engine branch.** `DownloadItem` gains a marker for
  yt-dlp-handled items (alongside `isStream`). `DownloadEngine.run()` dispatches to
  a **(new)** `YtDlpRunner` that runs the library process with its working files in
  the app's existing progress directory, parses progress from its output into the
  same report callback the other downloaders use, and on completion hands the
  produced file to the same `FileSaver.finish(...)` step. Until that moment nothing
  is in the user's gallery, so a killed process leaves a partial file in the app
  folder — exactly like today's partial downloads.
- **Entry point:** when `LinkAnalyzer.analyze()` fails with `NO_MEDIA` or
  `STREAM_ONLY`, `AddLinkSheet` offers "Try yt-dlp" for the same link; the formats
  yt-dlp returns are presented as `Candidate`s in the same sheet. Extraction happens
  through yt-dlp, but where a format is a plain URL, the download itself still goes
  through `SegmentedDownloader` — keeping the app's resume, speed limits, queue and
  notifications, and keeping yt-dlp's own FFmpeg module unnecessary in phase 1.
  Only formats that exist solely inside yt-dlp (e.g. fragmented DASH it must fetch
  itself) are downloaded by the runner directly.
- **Updates:** `DeeperApp` initialises the library at startup; the weekly,
  Wi-Fi-only update check is scheduled like other background work and stored via
  `SettingsRepository` / `AppSettings` (channel = NIGHTLY, last-check time, and an
  on/off toggle), with the yt-dlp version shown in `SettingsScreen`.
- **Size and data discipline:** arm64-v8a + armeabi-v7a only, ABI splits on;
  no FFmpeg module in phase 1 (merge is Option 3); yt-dlp updates are ~a few MB,
  Wi-Fi only, at most weekly, and never auto-applied on mobile data; extraction
  results are cached per URL for the session so format lists are not re-fetched.

## Recommendation

1. **Build the platform remuxer first** (Option 3, §2). It unblocks HLS
   separate-audio and TS → MP4 — features already promised by the current UI —
   at zero size, license and maintenance cost.
2. **Then adopt youtubedl-android without its FFmpeg module** (Option A, §1),
   NIGHTLY channel, as an opt-in fallback for links the built-in extractors cannot
   resolve — *if* the owner accepts GPL-3.0 for the app (see Risks). Revisit the
   FFmpeg module only if real-world formats prove the platform remuxer insufficient.
3. **Do not** adopt the original FFmpegKit (retired, binaries gone), do not bundle
   Python by hand, and do not use NextLib for merging.

## Risks

- **Licensing is the gating decision.** youtubedl-android is GPL-3.0; shipping it
  means distributing the whole app under GPL-3.0 terms (source availability for
  recipients). The app currently states no license. The owner's call, before any code.
- **Size creep.** Even without FFmpeg, Python + yt-dlp adds tens of MB across ABIs
  and a large on-device footprint; with a full FFmpeg, ~150 MB on device has been
  measured in a comparable build. ABI splits and dropping x86 are mandatory, and
  some of that cost lands on exactly the weak phones this app targets.
- **Breakage treadmill.** Sites change constantly; between yt-dlp updates some
  sites will fail, and the app inherits a support burden it cannot fix itself —
  only ship an update. If GitHub (the update source) is unreachable for a user,
  their extractors age in place.
- **YouTube specifically** may under-deliver without a bundled JavaScript runtime.
- **Runtime-updated code** (the yt-dlp script) is normal for this app's own
  distribution channel, but would be a policy problem for Google Play if the app
  ever goes there.
- **Platform remuxer variance.** MediaExtractor/MediaMuxer behaviour differs across
  devices and Android versions; a test matrix on real low-end devices is required,
  and some files will fall back to unmerged.
- **Process weight.** A Python subprocess plus the app on a 2 GB phone can be
  evicted mid-download; the runner must treat its output files as resumable state,
  not as a transaction.

## Sources

- youtubedl-android (repo, GPL-3.0, maintenance): https://github.com/yausername/youtubedl-android
- Its architecture and updater channels: https://deepwiki.com/yausername/youtubedl-android and https://deepwiki.com/yausername/youtubedl-android/2.3-updater-system
- yt-dlp licensing and update channels (stable goes stale; nightly recommended): https://pypi.org/project/yt-dlp/2026.11.14.232655.dev0/
- Bundled-FFmpeg sizes, minSdk 24, and the missing JS runtime for YouTube: https://socket.dev/maven/package/io.github.farimarwat/youtubedl-boom
- FFmpegKit retirement (1 Apr 2025, binaries removed) and the maintained fork: http://dev.to/lucquebec/ffmpegkit-is-retired-heres-how-to-fix-your-android-build-ndk-r26c-patch-35j0
- Fork status table (original archived, -next source-only, maintained fork shipping binaries, minSdk 24): https://www.nuget.org/packages/FFmpegKit.Net.Min.Android/8.1.7.3
- NextLib (Media3 decoder extension, GPL-3.0, current releases): https://mvnrepository.com/artifact/io.github.anilbeesetti/nextlib-media3ext
