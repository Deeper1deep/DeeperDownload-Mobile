# Spec: scheduled downloads + link import

Two features for Deeper Download, designed against the code on `phase-3-browser`.
Design only — no code in this document. Class names below are the ones in the repo today;
anything marked **(new)** does not exist yet.

---

## 1. Scheduled downloads

### Choice: WorkManager, not AlarmManager

- **Survives restart.** WorkManager persists its jobs in its own database and re-runs them
  after a reboot by itself. AlarmManager alarms are wiped on reboot, so we would need our own
  `BOOT_COMPLETED` receiver and re-scheduling code to maintain.
- **Battery friendly.** WorkManager respects Doze and battery saver and batches wake-ups.
  An exact AlarmManager alarm (`setExactAndAllowWhileIdle`) fights Doze, and on Android 12+
  needs the `SCHEDULE_EXACT_ALARM` permission, which is hard to justify for a download.
- **Data-saver friendly.** A one-time `WorkRequest` can carry constraints
  (`NetworkType.UNMETERED` for "Wi-Fi only", `CONNECTED` otherwise), so a scheduled download
  waits for the right network instead of burning mobile data at 3 a.m.
- **Cost:** the start is not to-the-second. Under Doze it can slip by a few minutes.
  Acceptable for downloads; the UI says "starts at about 07:30", never an exact promise.
  The worker does **not** download anything itself — it only releases due items to the
  existing engine, which downloads through the existing foreground service.

### User flow

1. In the add-link sheet, after a link is analyzed: **Start: Now | Later**. "Later" opens a
   date + time picker (default: today 23:00). Start button becomes "Schedule".
2. The item appears in the Downloads list with a clock chip: "Starts Thu 07:30".
3. On the details screen the user can change the time, or tap **Start now** / **Cancel schedule**.
4. At the due time the item turns into a normal queued download; the usual progress
   notification appears. No separate "scheduled" notification is needed.

### Screens

- `AddLinkSheet`: Now/Later toggle + date/time picker under the existing start button.
- `DownloadsScreen`: clock chip on the card for scheduled items (no new tab or filter).
- `DetailsScreen`: shows the scheduled time, with Change / Start now / Cancel actions.
- `SettingsScreen`: one toggle, "Scheduled downloads on Wi-Fi only" (default on).

### Data to store

- `DownloadItem` gains `scheduledAt: Long? = null` (epoch ms, absolute instant).
- `DownloadStatus` gains `SCHEDULED`. A scheduled item is a normal item that the queue
  pump must skip until released.
- `DownloadStore` writes/reads `scheduledAt` in its JSON (`optLong`, so old files still load).
- `AppSettings` (via `SettingsRepository`) gains `scheduledWifiOnly: Boolean = true`.
- WorkManager side: one unique work request per item, named `schedule-<itemId>`, with the
  item id as input data. Nothing else is stored outside the item itself.

### How it runs

- New **(new)** `ScheduleWorker` (`CoroutineWorker`): loads the item by id; if it is still
  `SCHEDULED` and due, calls **(new method)** `DownloadEngine.releaseScheduled(id)`, which
  flips it to `QUEUED` and calls the existing `pump()`. From there everything is today's
  code path (`DownloadService`, `Notifier`, network-loss handling).
- Scheduling, editing, cancelling, removing, and "start now" all go through
  `DownloadEngine`, which enqueues / replaces / cancels the unique work in the same call —
  so the stored time and the WorkManager job can never disagree.
- `DeeperApp` only constructs the engine as today; WorkManager initialises itself.

### Edge cases

- **Phone off at the due time:** WorkManager runs the job shortly after boot; the download
  simply starts late. No catch-up logic of ours is needed.
- **No network at the due time:** with a network constraint the job waits for connectivity;
  even if released, the engine already parks items as `WAITING_NETWORK` and resumes them.
- **Time edited or item removed/paused:** replace/cancel the unique work in the same
  engine call; a worker that fires for a missing or no-longer-scheduled item does nothing.
- **Clock/timezone changes:** `scheduledAt` is an absolute instant, so travel only changes
  the displayed local time, not when it fires. Good enough; noted in the UI by showing the
  date as well as the time.
- **Restart restore:** `DownloadEngine.restore()` must leave `SCHEDULED` items scheduled
  (today it re-queues interrupted downloads; scheduled ones were never running).
- **Very large delay / app update:** WorkManager jobs survive app updates; if the app's
  data is cleared, items and jobs disappear together, consistently.

### Existing classes it touches

`DownloadEngine` (skip scheduled in `pump()`, release + work bookkeeping), `DownloadItem`,
`DownloadStatus`, `DownloadEvent` (a `scheduled` event code for the details history),
`DownloadStore`, `SettingsRepository` / `AppSettings`, `AddLinkSheet`, `DetailsScreen`,
`DownloadsScreen`, `DownloadsViewModel`, `DeeperApp`. Plus `app/build.gradle.kts`
(add `androidx.work:work-runtime-ktx`) — no manifest change is needed for WorkManager.

---

## 2. Importing links (text file or clipboard)

### User flow

1. Entry points: **Import links** in the Downloads screen menu, and a **Paste all** action
   in the add-link sheet next to today's single-link Paste. Shared text that contains
   several links (it already arrives via `MainActivity`'s `ACTION_SEND` intake) also
   offers "Import all" instead of silently taking only the first link.
2. Pick a `.txt` file in the system file picker, or the clipboard text is read directly.
   No storage permission is requested; the picker grants one read of that one file.
3. A **preview list** opens before anything starts: one row per found link with a
   checkbox, the file name and size once probed, and a status for problem rows
   (duplicate / invalid / could not be checked). Duplicates and invalid rows start
   unchecked. Header: "24 links — 3 duplicates skipped, 2 invalid".
4. **Download N files** starts everything selected at once; the sheet closes and the
   items are in the Downloads list like any others.

### Screens

- **(new)** `ImportPreviewSheet` — the preview list, probing progress, select all/none,
  and the start button. Reuses the add sheet's row styling and the existing
  "Download N files" string pattern.
- `DownloadsScreen`: one new menu entry. `AddLinkSheet`: the "Paste all" entry point.

### Parsing and de-duplication

- New `extractAllUrls(text)` in `core/Links.kt`, next to `extractFirstUrl`: it reuses the
  same URL regex and the same trailing-punctuation cleanup, and validates each match with
  the existing `isValidLink`. Non-link lines are ignored.
- De-dupe inside the import by exact URL string after trimming. Then de-dupe against the
  current download list (`DownloadEngine.items`): a URL that is already queued, running,
  or completed is shown as "already in the list" and unchecked; a `FAILED` one is offered
  again (importing it is its retry). Name collisions between different URLs are already
  solved by `DownloadEngine`'s existing unique-name logic.
- Probing reuses `LinkAnalyzer.analyze()` per selected link and feeds the preview the
  resulting `Candidate`s — the same objects `DownloadEngine.add()` already accepts, so
  starting the batch is one existing call (`DownloadsViewModel.start(...)` →
  `engine.add(candidates)`). Page links that contain several files expand to their
  candidates, exactly as in the single-link flow.

### Data to store

- Nothing new is persisted for the import itself. The preview (found URLs, checkbox
  state, probe results) is transient state in `DownloadsViewModel`. The file's content
  and the clipboard text are never saved; only the downloads the user confirms are
  stored, through the existing `DownloadStore` path.

### Edge cases

- **Caps:** at most 200 links and a 1 MB text file; anything over is cut off and the
  preview says so. Probing runs a few links at a time, not all at once.
- **No valid links:** the preview is replaced by a plain message (same style as today's
  "clipboard has no link" message) and nothing is queued.
- **Probe failures** (offline, HTTP error, expired link): the row stays in the list,
  marked with the failure and unchecked; the user can still check it to try anyway —
  the URL itself is known even when its size is not (`Candidate` already allows an
  unknown size).
- **Direct stream links:** `LinkAnalyzer` rejects a bare HLS link with `STREAM_ONLY` in
  the single-link flow; in the preview such rows are marked "stream — not importable"
  and excluded, until imports learn to build stream candidates like the browser does.
- **Duplicates with different names:** de-duping is by URL only; if the same file is
  wanted twice under two URLs, both rows stay and the engine renames the second file.
- **Huge clipboard / non-text clipboard:** treated as "no links found"; reading the
  clipboard never blocks the UI (parse on a background dispatcher).

### Existing classes it touches

`core/Links.kt` (`extractAllUrls`), `LinkAnalyzer` / `Candidate`, `DownloadsViewModel`
(preview state + start), `DownloadEngine` (read-only: its `items` for de-duping, and the
existing `add()`), `AddLinkSheet`, `DownloadsScreen`, `MainActivity` (offer import when
shared text holds more than one link). No engine, store, or manifest changes.

---

## Order of work

1. Import first: it reuses today's analyze → add path almost entirely, and its batch
   start makes scheduling more useful.
2. Scheduling second: it adds a status, a stored field, and one worker — small, but it
   changes the queue pump, so it lands on its own with tests for `pump()` skipping and
   releasing scheduled items.
