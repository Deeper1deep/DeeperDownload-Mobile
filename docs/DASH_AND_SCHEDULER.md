# Wiring guide — DASH parser and download scheduler

Both pieces in this PR are pure, tested logic with **no wiring**. This page
says exactly how to connect each one when the engine work is scheduled.

## DASH — `core/DashManifest.kt`

Entry points:

- `parseDashManifest(xml: String, manifestUrl: String): DashManifest?` —
  null on malformed XML or a non-MPD root. XML parsing is a small built-in
  parser inside the same file: the platform parsers (javax.xml) are
  stubbed in JVM unit tests — the same reason this project feeds tests a
  real org.json — so the built-in one is what behaves identically in
  tests, in CI and on the device. It has no DTD support at all, hence no
  XXE surface; no new dependency.
- `pickBestVideoAndAudio(manifest, maxHeight, preferredAudioLanguage?)` —
  the representations to download.
- `expandDashTemplate(template, representationId, number, time, bandwidth)` —
  SegmentTemplate URL building.

How the reviewer should wire it, mirroring the existing HLS path
(`HlsDownloader` / `HlsPlaylist` in `engine/`):

1. **Detection.** Where `.m3u8` is recognised today (LinkAnalyzer /
   MediaDetector — reviewer is reworking those files), also recognise
   `.mpd` URLs and the `application/dash+xml` content type. Fetch the
   manifest text with the existing `Http` client, then
   `parseDashManifest(text, finalUrlAfterRedirects)`.
2. **Choosing tracks.** Pick with `pickBestVideoAndAudio`, using the same
   height policy the HLS flow uses for variant choice; the audio language
   preference can come from the app locale.
3. **Building segment URLs**, per representation:
   - `Template` — for a duration-based template, segment *n* (from
     `startNumber`) is at time `(n - startNumber) * durationUnits`; for a
     timeline template, walk `timeline` entries (each `S` covers
     `repeat + 1` segments starting at `startTime`, stepping `duration`;
     `repeat = -1` runs to the period end — bound it by the manifest
     duration). Expand `mediaTemplate` with `expandDashTemplate`, then
     resolve against the representation's `baseUrl`. The initialization
     segment is `initializationTemplate` expanded with number/time zero.
   - `SegmentList` — initialization and segment URLs are already absolute.
   - `SegmentBase` — one media file: the representation's `baseUrl`, with
     an optional separate initialization URL.
   - `None` — a single file at the representation's `baseUrl`.
   Concatenate the chosen video's and audio's segments the way
   `HlsDownloader` concatenates TS parts (a DASH downloader is mostly that
   class with a different segment source).
4. **Limits to know about.**
   - Only the **first Period** is expanded; `periodCount` tells you when a
     manifest has more. Multi-period VOD will silently lose later periods
     until the model grows.
   - **DRM is not handled.** `ContentProtection` elements are ignored by
     the parser: an encrypted representation parses fine, but its segments
     are undecryptable without a Widevine licence flow. Do not offer DASH
     downloads for manifests whose chosen representations are protected —
     detecting that is wiring work (check for `ContentProtection` in the
     raw XML or extend the model).
   - Dynamic (`type="dynamic"`, live) manifests parse, but nothing here
     refreshes them; treat live DASH as unsupported until a refresher
     exists.

## Scheduler — `core/DownloadScheduler.kt`

Entry points (all times are epoch milliseconds; the time zone is an
explicit `utcOffsetMinutes` parameter, and the math is plain epoch
arithmetic, so it works on minSdk 24 without java.time):

- `shouldRun(schedule, epochMs, utcOffsetMinutes, onWifi)` — the gate.
- `nextStart(schedule, epochMs, utcOffsetMinutes)` — for display and for
  scheduling a wake-up.
- `isInScheduleWindow(...)` — the window test without the Wi-Fi gate.

Semantics that matter (also in the model's KDoc): a window belongs to the
day it **starts**; an end at or before the start crosses midnight; a null
end runs until midnight; equal start and end mean 24 hours.

How the reviewer should wire it:

1. **Storage.** `DownloadItem` has no schedule field today. Add a nullable
   `DownloadSchedule` (or its four fields) to the item and to
   `DownloadStore`'s JSON, plus a global default schedule in
   `AppSettings` if per-download schedules are too much for the first cut.
   The stored `wifiOnly` setting (SettingsRepository, added in PR #31) is
   the natural global companion flag.
2. **The gate.** In `DownloadEngine.pump()` / the per-item start decision,
   skip items whose schedule says no: compute the device offset once per
   check (`java.util.TimeZone.getDefault().getOffset(now) / 60000`), and
   `onWifi` from `NetworkMonitor` (it currently exposes only online state —
   it needs a metered/unmetered signal, which is also what the audit's
   metered-connection finding asks for). Skipped items stay QUEUED; do not
   fail or pause them.
3. **Waking up.** When items are waiting only on the clock, use
   `nextStart` to schedule the re-check: an inexact alarm or a WorkManager
   one-off at that moment, re-armed after each firing and on boot. Note
   the audit finding that the app currently has no BOOT_COMPLETED receiver
   — scheduled downloads that must survive reboots need one.
4. **UI copy.** `nextStart` also drives any "starts at 21:00" label; it
   returns the current moment when already inside a window, and null only
   for a schedule with no allowed days.
