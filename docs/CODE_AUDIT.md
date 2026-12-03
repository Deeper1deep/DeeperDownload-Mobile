# Code audit — Deeper Download (phase-3-browser @ 657a2f1)

An honest read of the app code as it stands on `phase-3-browser`, written for
the owner before any public release. Every finding below was verified by
reading the code; anything that is a judgement call rather than a fact is
marked *(guess)*. Findings are ranked by severity inside each section.

Scope read: the download engine and downloaders (`platform/DownloadEngine`,
`engine/SegmentedDownloader`, `engine/HlsDownloader`, `engine/Http`), file
and list storage (`platform/FileSaver`, `engine/DownloadStore`,
`browser/BrowserStore`), the service and notifications
(`platform/DownloadService`, `platform/Notifier`,
`platform/NetworkMonitor`), settings (`platform/SettingsRepository`), the
browser (`browser/BrowserController`, `ui/BrowserViewModel`), the add flows
(`ui/DownloadsViewModel`, `ui/AddLinkSheet`), `DeeperApp`, `MainActivity`,
and `AndroidManifest.xml`. The `torrent/` package was not audited in depth —
it is not wired into the app yet (the Torrent tab is a placeholder screen).

## 1. Bugs and risky spots in the code

### High

**H1. If the system kills the app, downloads never resume until the user
opens the app again.**
`platform/DownloadService.kt` returns `START_NOT_STICKY` from
`onStartCommand`, the manifest declares no `BOOT_COMPLETED` receiver, and
nothing else restarts the engine. `DownloadEngine.restore()` only runs when
the process is created (`DeeperApp.onCreate`), and it only re-queues items —
`pump()` then runs, but only inside a living process. On phones with
aggressive battery management (Xiaomi, Oppo, Samsung "device care"), a
killed process means queued and half-finished downloads sit untouched for
hours or days, which breaks the core promise of a download manager.
*Fix: add a boot receiver (and/or a periodic WorkManager check) that starts
the service when unfinished items exist, or make the service sticky and
start the engine's queue from `Application` only when work remains.*

**H2. HTTP failures are never retried automatically — not even transient
ones.**
In `DownloadEngine.run()` (`platform/DownloadEngine.kt`), an
`HttpStatusException` goes straight to `fail()`. Only `IOException`s retry
(3 times, linear 2s/4s/6s). So HTTP 429 (rate limited — the server is
literally asking for a retry later), 500, 502 and 503 all fail the download
permanently until the user taps Retry by hand. Servers that rate-limit
parallel connections are common, and this app opens up to 16 connections by
default, so this path will be hit in normal use.
*Fix: route retryable statuses (408, 429, 5xx) through the same retry loop
with a longer backoff — the pure decision logic already exists in
`core/RetryLogic.shouldRetry` (merged, not yet wired).*

**H3. Browser history/bookmarks can be wiped by a save race.**
`BrowserViewModel.persistBrowserData()` (`ui/BrowserViewModel.kt`, added in
PR #24) launches a **new coroutine for every change** on `Io.dispatcher`,
which is an unbounded cached thread pool (`engine/Http.kt`), so two saves
regularly run at the same time. `BrowserStore.save()`
(`browser/BrowserStore.kt`) always writes to the **same** temp path
(`browser_data.json.tmp`) and then renames it. Overlapping saves interleave
writes to that one file, so a torn JSON can land in `browser_data.json` —
and the next `load()` treats it as corrupt, renames it to `.bad`, and the
user's whole history and bookmarks are gone. Browsing produces a save on
every visit and every title change, so the overlap window is not exotic.
*Fix: serialise saves — a `Mutex` in the view model, a single-thread
dispatcher for the store, or debouncing (save at most once per second).*

### Medium

**M1. Download-list state can roll back if the process is killed at the
wrong moment.**
`DownloadEngine` persists through a conflated channel with a 2-second
throttle (`SAVE_INTERVAL_MS`, dirty loop in `init`). A kill inside that
window loses the newest transitions — including `targetRef` and completion
state. `restore()` re-queues the item, and `transfer()`'s "assembled" check
rescues a finished-but-unsaved download **only if** an earlier save already
recorded its `targetRef`. The realistic worst cases: a completed download
re-downloads, or a just-removed download reappears.
*Fix: save synchronously (or flush the channel) on terminal transitions —
completed, failed, removed — and keep the throttled saves for progress.*

**M2. Network handovers flap the whole queue.**
`NetworkMonitor` (`platform/NetworkMonitor.kt`) sets `online = false` the
moment `onLost` fires for the default network — including the instant of a
Wi-Fi→mobile handover, before the replacement network reports in.
`DownloadEngine.onNetwork(false)` reacts by **cancelling every running
job** and marking everything `WAITING_NETWORK`. The downloads do recover
(segment metadata survives), but each flap throws away in-flight chunk
progress and can burn the chunk-level retries. The monitor also treats any
network with `NET_CAPABILITY_INTERNET` as online, without
`NET_CAPABILITY_VALIDATED`, so a captive-portal Wi-Fi counts as "online"
and downloads fail against a login page instead of waiting.
*Fix: debounce going offline by a second or two, and prefer VALIDATED when
deciding "online".*

**M3. The engine's I/O thread pool is unbounded.**
`Io.dispatcher` (`engine/Http.kt`) is `Executors.newCachedThreadPool`.
Between segmented workers (default 16 connections per file, several files
at once), probes, HLS, store saves and list updates, a busy session can
spawn a very large number of threads *(guess: hundreds on a big queue)* —
each with its own stack — on exactly the weak phones this app targets.
*Fix: cap the pool (a fixed size, or `limitedParallelism` on a bounded
dispatcher) sized for the max connection count.*

**M4. On Android 7–9 the first download can land in the app-private folder
even if the user then grants the storage permission.**
`MainActivity.afterDownloadStarted()` asks for `WRITE_EXTERNAL_STORAGE`
only **after** a download has started (via `AppRoot`'s `onAdded`), while
`FileSaver.createLegacy()` decides public-vs-app folder at file-creation
time. The app does show a snackbar explaining the fallback, but the file
stays in the app folder: invisible in the Files/Downloads apps and deleted
if the app is uninstalled.
*Fix: on API < 29, request the permission before the first download starts,
or offer to move the finished file after the grant.*

**M5. No metered-connection awareness.**
Nothing in the code checks `NET_CAPABILITY_NOT_METERED` or
`isActiveNetworkMetered` (verified by search). The engine will happily pull
gigabytes over metered mobile data the moment Wi-Fi drops and mobile takes
over (see M2), and there is no "Wi-Fi only" setting. For the app's target
users this can cost real money.
*Fix: at minimum a settings toggle that pauses the queue on metered
networks; the scheduling spec (PR #2) already assumes a Wi-Fi-only concept.*

### Low

**L1. Finishing a download on Android 7–9 deletes a same-named file.**
`FileSaver.finish()` (legacy path): `if (finalFile.exists())
finalFile.delete()` before the rename. Creation already uniquifies names,
so this only bites when a file with the target name appears between create
and finish — but then it is silently deleted.
*Fix: uniquify again at finish time instead of deleting.*

**L2. Comment/code mismatch on pending-file lifetime, and partials linger.**
`FileSaver.createScoped()` comments that pending MediaStore entries are
"cleaned up after a week", but `PENDING_KEEP_SECONDS` is 365 days.
Abandoned partial downloads therefore sit as hidden pending entries in the
user's Downloads for up to a year.
*Fix: pick the intended lifetime (a week is plenty) and make code and
comment agree.*

**L3. A corrupt store file silently empties the corresponding list.**
Both `DownloadStore.load()` and `BrowserStore.load()` rename an
unparseable file to `.bad` and start empty. The safety behaviour is right,
but the downloaded files stay on disk, orphaned and unlisted, with no way
back from inside the app. (Per-entry corruption is handled well — single
broken entries are skipped.)
*Fix: keep one rotating backup (`downloads.json.bak`) and fall back to it
before giving up.*

**L4. Non-resumable servers make big files fragile.**
When a server ignores range requests, `SegmentedDownloader.single()`
deletes the metadata and restarts from byte zero on every interruption, and
the result is honestly reported as not resumable. Combined with H2, a
large file from such a server, on a flaky connection, may effectively
never finish.
*Fix: none cheap — this is a server limitation; the UI already shows
resumable state. Listed so the owner knows the behaviour is deliberate.*

**L5. HTTP 416 with a changed file is a dead end.**
`SegmentedDownloader.probe()` turns a 416 with a non-zero total into
`HttpStatusException(416)`, shown to the user as `http:416`. If the file
on the server changed size since the download was added, the only remedy
is removing and re-adding the download by hand.
*Fix: on 416, clear the saved validator/meta and re-probe once before
failing.*

## 2. Where a real phone can behave differently from the tests

- **Process death and OEM battery killers** — see H1. The unit tests never
  kill the process; on a Xiaomi or Samsung phone the app can be dead within
  minutes of the screen turning off unless the user exempts it from battery
  optimisation. The app never asks for that exemption.
- **Android 15's data-sync foreground-service cap (~6 hours)** — this one
  is handled: `DownloadService.onTimeout()` pauses everything cleanly.
  But a download that needs more than ~6 hours of service time will pause
  and wait for the next launch.
- **Notification permission (Android 13+)** — `POST_NOTIFICATIONS` is
  requested only after the first download starts. If the user denies it,
  downloads still run, but there is no visible progress or completion
  notification, which reads as "the app does nothing".
- **Android version spread** — three different storage worlds are live in
  the code: MediaStore pending entries (10+), `.part` files with a runtime
  permission (7–9), and the app-folder fallback without it. The 7–9 path is
  the least exercised and holds M4/L1. Android 10's scoped storage also
  means a "completed" file can be renamed by MediaStore on name clashes,
  so the name shown in the app can differ from the name on disk.
- **Storage pressure** — a full disk is detected (`looksLikeFullDisk` →
  a "storage" failure), but on Android 10+ the half-written file remains
  as a pending MediaStore entry (L2), still consuming space until it
  expires or the download is removed from the list.
- **Captive portals, VPNs and proxies** — see M2; a hotel/airport Wi-Fi
  login page will make probes and downloads fail with confusing HTTP
  errors rather than a "sign in to the network" state.
- **Metered and slow networks** — see M5, plus: the HTTP read timeout is
  30 s (`engine/Http.kt`), so a server drip-feeding slower than ~2 KB/s
  per connection will keep timing out and cycling chunk retries.
- **Weak hardware** — see M3; also the default is 16 connections per file
  (`ChunkPlan.DEFAULT_CONNECTIONS`), which is heavy for low-RAM phones
  with several downloads running.

## 3. What would stop a safe public release

1. **No license in the repo on this branch.** Until PR #26
   (GPL-3.0 `LICENSE`, READMEs, third-party notices) is merged, the
   project is publicly visible with **no license at all** — legally that
   means "all rights reserved", the opposite of the owner's decision.
   Merge PR #26 before announcing the open-sourcing.
2. **No privacy statement.** The app is privacy-friendly in fact
   (`allowBackup="false"`, no analytics, everything stored locally), but
   two behaviours need a written policy for a public release, and a Play
   data-safety declaration: (a) the shared HTTP client attaches the
   browser's cookies for a host to downloads from that host
   (`DeeperApp`'s cookie interceptor) — by design, but users should be
   told; (b) browsing history is stored on the device (PR #24). Neither
   ever leaves the device except to the site itself; say so in writing.
3. **Cleartext traffic is allowed app-wide.**
   `AndroidManifest.xml` sets `usesCleartextTraffic="true"`. Plain-HTTP
   downloads are a legitimate feature for a download manager, but the same
   allowance covers the browser and the cookie-carrying client (M3 in
   section 1 is related). Expect store review questions; consider a
   network-security config that keeps cleartext for downloads while
   tightening the rest, and never send cookies over cleartext.
4. **H1/H3 as release risks.** Neither is a crash, but both are the kind
   of "the app lost my downloads / forgot my pages" behaviour that draws
   one-star reviews in the first week. H3 is a small fix; do it before
   release.
5. **Crash risk overall is low** — worth stating plainly: no force
   unwraps (`!!`) anywhere in the app code (verified by search), store
   parsing is defensive, and the downloaders validate ranges, validators
   and lengths before trusting them. The main un-tested surface is the
   Compose UI of the newest features (PRs #24/#25), which has only had
   JVM-level tests for its pure parts.
