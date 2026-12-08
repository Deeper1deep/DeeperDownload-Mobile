# DASH downloads and the download scheduler

## DASH

`core/DashManifest.kt` reads the manifest with a small parser of its own (no DTD
support, so no XXE surface). `engine/DashDownloader.kt` fetches it (at most a
bounded size), downloads the chosen picture and sound representations segment by
segment, several at a time and written in order, and keeps a progress file so a
stopped download continues from the next segment. `FfmpegTool` joins the tracks.
`LinkAnalyzer` offers one choice per quality.

Supported: static manifests with one period — SegmentTemplate (number or
timeline), SegmentList (with byte ranges) and SegmentBase.

Refused with a message: DRM (`ContentProtection`), live (`type="dynamic"`) and
multi-period manifests.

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

Wired in `DownloadEngine` (the start decision), `ScheduleAlarm` / `ScheduleReceiver` (waking up)
and `BootReceiver` (re-arming after a reboot or update).
