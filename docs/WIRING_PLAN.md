# Wiring plan — connecting the pure `core/` helpers to the app

The helpers built over the last days (PRs #6–#20) are pure, tested, and **not
called by anything yet**. This plan says, for each one: which existing class or
screen should call it, what it replaces or adds, how risky the change is, and
the order to do it in. Nothing here is wired by this document.

Status at the time of writing (branch `phase-3-browser`, cd0fee5): all helpers
are merged except `FileTypeLogic` (PR #18), `DuplicateLogic` (PR #19) and
`ProgressLogic` (PR #20), which are still open — wire those after they merge.

Risk scale: **Low** = display or decision swap, one call site, easy to revert.
**Medium** = changes engine behaviour for real downloads. **High** = new
storage, new Android components, or WebView lifecycle changes.

## Per helper

### `Links.extractAllUrls` (merged, PR #6)
- **Caller:** `ui/AddLinkSheet` (its clipboard button today uses
  `extractFirstUrl` for a single link) and the share intake.
- **Adds:** "paste everything" — a clipboard or shared text with many links
  fills the sheet's candidate list instead of just the first link.
- **Risk: Low.** Pure addition; single-link behaviour untouched.

### `BatchImport.parseBatchInput` / `dedupeAgainst` (merged, PR #16)
- **Caller:** the import flow from `docs/SPEC_scheduling_and_import.md` —
  `AddLinkSheet` collects the links, `DownloadsViewModel.analyze()` probes
  them, `DownloadsViewModel.start()` → `DownloadEngine.add()` starts them.
  `dedupeAgainst` filters against the URLs already in `DownloadEngine.items`.
- **Adds:** the whole multi-link import feature (preview list included in the
  spec). `parseBatchInput` is just `extractAllUrls`, so no new parsing rules.
- **Risk: Low–Medium.** New UI flow, but it reuses the existing analyze/start
  path; nothing about single downloads changes.

### `AddressInput.resolveAddressInput` (merged, PR #9)
- **Caller:** `browser/BrowserController.load()`, which today calls
  `browser/UrlInput.resolve()`.
- **Replaces:** the internals of `UrlInput.resolve` — `AddressInput` is its
  core twin with identical rules. One adaptation is needed: `UrlInput` returns
  null for blank input (the controller then does nothing), while
  `resolveAddressInput` returns an empty search URL, so the controller must
  keep its own blank check before delegating.
- **Risk: Low.** One call site, behaviour already matched and tested.

### `DuplicateLogic.isDuplicateDownload` (PR #19, pending)
- **Caller:** `DownloadsViewModel.start()` or `DownloadEngine.add()` —
  compare each candidate's URL against the URLs of existing items.
- **Adds:** duplicate protection. Today the engine only de-duplicates file
  *names* (in `add()`), so the same URL can be downloaded twice under two
  names. This is the URL-level check, with spelling differences (host case,
  default port, fragment, trailing slash) already normalised.
- **Risk: Low.** A warning/skip decision at add time; downloads themselves
  are untouched.

### `RefreshLogic.shouldRefreshLink` (merged, PR #8)
- **Caller:** `ui/DownloadsScreen` / `ui/DetailsScreen` failed-item actions:
  parse the code out of `DownloadItem.errorCode` (`"http:403"`) and show a
  **Refresh** action when the function says true (403/410, or a passed expiry).
- **Adds:** the entry point of the refresh flow in
  `docs/SPEC_batch_and_link_refresh.md`. Showing the button is only half of
  it — the action itself needs `DownloadEngine.refreshAndResume()` from that
  spec, which does not exist yet.
- **Risk: Low** for the display gating alone; **Medium–High** for the full
  refresh-and-resume flow.

### `SpeedLimitLogic.effectiveSpeedLimit` (merged, PR #17)
- **Caller:** `platform/DownloadEngine`, where the limiters are set up: the
  app-wide `globalLimiter` and the per-item limiters (`itemLimiters`, fed
  from `DownloadItem.speedLimitBps`), with values coming from
  `AppSettings.globalSpeedLimitBps` and the per-item picker in
  `ui/DetailsScreen`.
- **Replaces:** whatever ad-hoc combination of global vs per-item limits is
  used when a limiter is created, with one rule: the smaller non-zero limit
  wins, 0 means unlimited.
- **Risk: Low.** One decision point; `RateLimiter` itself is untouched.
- **Note:** `bytesAllowedForInterval` has **no caller** — `core/RateLimiter`
  works by reservation wait-times, not interval allowances. Leave it unwired
  unless `RateLimiter` is ever rewritten.

### `ProgressLogic.progressPercent` / `isResumable` (PR #20, pending)
- **Callers:** `progressPercent` fits `ui/DownloadsScreen`'s `SizeLine`, which
  today prints `(item.progress * 100)` from the engine-computed Float — the
  pure function can own that math instead (exact at any file size).
  `isResumable` fits `ui/DetailsScreen` ("Resumable: yes/no") and mirrors
  what `engine/LinkAnalyzer` already computes loosely
  (`Accept-Ranges` *contains* "bytes"); the pure version is stricter
  (exactly "bytes", plus validator and known total).
- **Risk: Low.** Display-level; the engine's actual resume path in
  `SegmentedDownloader` keeps its own checks either way.

### `RetryLogic.nextRetryDelayMs` / `shouldRetry` (merged, PR #15)
- **Caller:** the retry loop in `DownloadEngine.run()` — today it retries
  `IOException`s up to `MAX_AUTO_RETRIES` with a **linear** `delay(2000L *
  attempt)`.
- **Replaces:** that linear delay with `nextRetryDelayMs(attempt)`
  (exponential, capped at 60s). `shouldRetry` can also gate the loop — and,
  as a deliberate behaviour change, could let 408/429/5xx HTTP failures retry
  too: today an `HttpStatusException` fails the download immediately with no
  retry at all.
- **Risk: Medium.** It changes timing and possibly which failures recover on
  their own; real downloads are affected. Test on a phone with a cut
  connection (see the phone checklist).

### `QueueLogic.pickNextToStart` (merged, PR #13)
- **Caller:** `DownloadEngine.pump()` — today it filters `QUEUED` items and
  sorts by `createdAt` only.
- **Replaces:** that filter/sort/limit block. Two adaptations are required:
  settings' `maxConcurrent = 0` means *unlimited* in the engine, so 0 must be
  translated (e.g. to `Int.MAX_VALUE`) before calling; and `DownloadItem` has
  no priority field, so every item would pass `priority = 0` today — the
  ordering then matches current behaviour, and real priorities become
  possible only if the model grows a field.
- **Risk: Medium.** The pump decides what runs; a mistake stalls or floods
  the queue. The `WAITING_NETWORK` handling in `pump()` stays outside it.

### `FileNameLogic.uniqueFileName` / `sanitizeFileName` (merged, PR #11)
- **Callers:** `uniqueFileName` does the same job as the engine's private
  `uniqueName(name, taken)` inside `DownloadEngine.add()` — that is the
  natural replacement. One difference to settle first: the engine compares
  names lower-cased, the core function is case-sensitive.
  `sanitizeFileName` should **not** be swapped into the existing
  `FileNames.sanitize` call sites (`BrowserViewModel.download()`,
  `LinkAnalyzer`) without a deliberate decision — the rules differ
  (illegal characters are *removed* here, *replaced with `_`* there).
  Separately, `platform/FileSaver.finish()` currently deletes an existing
  final file; using `uniqueFileName` there would keep both copies instead —
  a visible behaviour change, owner's call.
- **Risk: Low–Medium.** Name handling is user-visible in the file manager.

### `FormatLogic` (merged, PR #12)
- **Callers today:** none needed — `DownloadsScreen`, `DetailsScreen`,
  `BrowserScreen`, `AddLinkSheet` and `Notifier` all use `core/Format`
  (`Format.bytes/speed/eta`), which works fine.
- **Verdict:** wire only opportunistically. `formatEta`'s word form
  ("3m 20s") is nicer than `Format.eta`'s clock form in some spots, but
  `formatBytes` also changes decimal rules and drops TB, so a wholesale swap
  is visual churn across every screen for little gain.
- **Risk: Low** per spot, but broad. Do it screen by screen, if at all.

### `FileTypeLogic.fileCategory` / `extensionOf` (PR #18, pending)
- **Callers today:** none — `FileSaver` and candidates already get a
  `FileCategory` from `FileCategories.of(name, mime)`, which also uses the
  MIME type and is strictly stronger.
- **Verdict:** no wiring into existing code. Keep for future surfaces that
  only have a name and need a plain string (e.g. an import preview icon).
- **Risk: Low** (because it changes nothing existing).

### `HistoryLogic.addVisit` (merged, PR #10) and `BookmarkLogic` (merged, PR #14)
- **Callers:** a future tab/history-aware `BrowserViewModel`, fed by
  `BrowserController.doUpdateVisitedHistory()` (already overridden — it is
  the visit source the spec in PR #3 points at), with persistence in a new
  `BrowserStore` (the `DownloadStore` JSON pattern) and the star button in
  `BrowserScreen` calling `toggleBookmark`.
- **Adds:** the history and bookmarks features from
  `docs/SPEC_browser_tabs_history.md`. The pure functions are the easy part;
  the store, the screens (history list, bookmarks list) and the recording
  rules (no reloads, no duplicates-in-a-row, nothing from incognito) are the
  real work.
- **Risk: Medium.** New storage and new screens, but no change to how pages
  load or downloads run.

### `TabsLogic` (PR for tabs logic) and `ScheduleLogic.nextRunTime` (merged, PR #7)
- **`TabsLogic` caller:** `BrowserViewModel`, replacing its single
  `controller` with a list of controllers plus an active id, per PR #3's
  spec (max 3 live WebViews; colder tabs kept as stored entries only).
  **Risk: High.** WebView lifecycle, state restore and memory on weak phones
  all meet here; the pure list functions are a small part of it.
- **`ScheduleLogic` caller:** nothing exists yet — scheduling needs a new
  WorkManager worker, a `scheduledAt` field and a `SCHEDULED` status on
  `DownloadItem`, a time-picker in the add flow, and only then does the
  worker ask `nextRunTime(...)` (with `NetworkMonitor` supplying `isWifi`)
  and hand due items to `DownloadEngine.add()`, exactly as designed in
  `docs/SPEC_scheduling_and_import.md`. **Risk: High.** New Android
  component, reboot/Doze behaviour, and engine changes. Do it last, on its
  own, with phone testing.

## Suggested order

1. **Safe swaps and displays (Low):** `AddressInput` into
   `BrowserController`; `DuplicateLogic` duplicate warning at add time;
   `RefreshLogic` gating the Refresh button's visibility (button can land
   before the action does); `SpeedLimitLogic.effectiveSpeedLimit` in the
   engine's limiter setup; `ProgressLogic` in the two screens.
2. **Engine behaviour (Medium):** `RetryLogic` in `DownloadEngine.run()`,
   then `QueueLogic` in `pump()` — one at a time, each with a phone test of
   real downloads in between.
3. **Additive features (Low–Medium):** `BatchImport` + `extractAllUrls`
   import flow in `AddLinkSheet`; `uniqueFileName` into `DownloadEngine.add()`
   (after settling the case question); history + bookmarks with the new
   `BrowserStore`.
4. **Big features (High), one at a time, last:** multi-tab
   `BrowserViewModel` on `TabsLogic`, then scheduling on `ScheduleLogic`.
5. **Opportunistic only:** `FormatLogic`, `FileTypeLogic`,
   `bytesAllowedForInterval`, `sanitizeFileName` — no wiring unless a
   concrete screen needs them.
