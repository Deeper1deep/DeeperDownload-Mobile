# Spec: batch download from a page + expired-link refresh

Design only — no code. Written against `phase-3-browser`. Anything marked **(new)** does
not exist yet; every other class named below is in the repo today.

Two facts shape both designs:

- The browser already detects media per page (`MediaCollector` inside
  `BrowserController`, capped at 40 items) and the media sheet already resolves sizes
  lazily (`BrowserViewModel.ensureInfo` → `MediaInfo`). Batch is a *selection mode* on
  that sheet, not a new detector.
- A failed download already keeps everything a refresh needs: `DownloadItem.url`,
  `referer`, `validator`, `downloadedBytes`, `targetRef`, its `.meta` resume file, and
  `errorCode` in the form `http:403` / `http:410`. Refresh is a *URL swap on the same
  item*, not a new download.

---

## 1. Batch download from a web page

### User flow

1. The user opens a page in the browser and taps the floating download button, as today.
2. The media sheet now opens in selection mode: every detected item gets a checkbox.
   Video, audio, files and streams start checked; images start unchecked (a page's
   images are mostly site assets, not content). Streams are one row each.
3. Filter chips narrow the list: **All · Video · Audio · Images · Files · Streams**
   (the existing `MediaKind` values). **Select all / Select none** act on the filtered
   rows only. The header shows "12 selected · ≈ 340 MB" — the sum of sizes already
   probed, marked approximate while any selected row is still unknown.
4. **Download N** closes the sheet and adds everything at once. Items the page offered
   at several qualities keep today's behaviour: for a stream, the default variant is
   the first one without separate audio (the rule `HlsDownloader` already applies);
   changing quality stays a single-item action in the normal row view.

### Screens

- `BrowserScreen`'s existing `MediaSheet` / `MediaRow`: selection mode adds the
  checkbox, the filter chips, the select-all row and the batch button. Rows reuse
  today's probing states (spinner, size, failure + retry) unchanged.
- No new screen and no new entry point; the Downloads list needs no change, because
  queued items already render individually there.

### How it starts

- **(new)** `BrowserViewModel.downloadAll(selected)`: builds one `Candidate` per
  selected item exactly as today's `download()` does (a file contributes its probed
  candidate; a stream contributes its chosen-variant candidate with the page as
  `referer`), then makes **one** `DownloadEngine.add(candidates)` call. The engine's
  existing queue, concurrency limit and unique-name logic handle the rest — 30 files
  selected does not mean 30 at once.
- Rows whose URL is already in `DownloadEngine.items` (queued, running or completed)
  are shown as "already in downloads", unchecked and unselectable. `MediaCollector`
  already de-dupes the same URL found by both a request and the page scan.

### Data to store

- Nothing new is persisted. Selection and filter state are transient sheet state;
  confirmed downloads are ordinary items stored by the existing `DownloadStore` path.

### Edge cases

- **Detection limits are inherited, honestly:** the list is what the detector found —
  at most 40 items (`MediaCollector` cap), from page requests and the page scan.
  Files a page links to but never loads and the scan does not surface will not appear;
  the add-link sheet's page analysis (`LinkAnalyzer` + `HtmlMedia`) remains the other
  route, and merging the two sources is out of scope for v1.
- **Probing cost:** sizes appear only after `ensureInfo` probes a row, once per URL,
  as today. The batch button never waits for all probes; unknown sizes start anyway
  (`Candidate` already allows an unknown size).
- **Page changes while the sheet is open:** the selection is a snapshot. Starting uses
  the captured URLs with the page URL at open time as `referer`, even if the user has
  since navigated — the sheet closes on navigation, so this is only about the
  already-confirmed tap.
- **Separate-audio stream variants** stay excluded from batch (no merge exists yet),
  matching the disabled state in today's row view.

---

## 2. Expired-link refresh (HTTP 403 / 410)

### User flow

1. A download fails with `errorCode` `http:403` or `http:410`. Next to the existing
   **Retry** action — on the Downloads card and in `DetailsScreen` — a **Refresh link**
   action appears for exactly these two codes.
2. Tapping it switches to the Browser tab (`AppRoot` holds the tab state) and loads the
   item's stored `referer` page in `BrowserController`. A banner in the browser says
   "Looking for a fresh link for *fileName*" with a Cancel action. Visiting the page
   also renews the site's cookies, which the app already sends on downloads — often
   half the fix by itself.
3. Detection runs as usual. When a detected item resolves to a candidate whose file
   name matches the failed item's, the browser prompts: "Fresh link found for
   *fileName* — resume from 128 MB?" If several items match, the media sheet opens in
   refresh mode with the matches highlighted and the user picks one. The user can also
   tap any item's Download in refresh mode to choose it manually.
4. On confirm, the download swaps to the fresh URL and re-queues. The Downloads list
   shows it resuming; the details history gains a "link refreshed" event.

### The swap, and why the bytes are safe

- **(new)** `DownloadEngine.refreshAndResume(id, candidate)`: replaces the item's
  `url` and `validator` with the candidate's, keeps `targetRef`, `downloadedBytes`,
  the `.meta` file and the event history, adds a **(new)** `DownloadEvent.REFRESHED`
  code, sets the status back to `QUEUED`, and calls the existing `pump()`.
  `DownloadStore` persists the new URL with the item, as it persists every field.
- **Gate 1 — size:** if both the candidate's probed size and `item.totalBytes` are
  known and differ, the prompt says the file looks different and offers **Restart
  instead** (bytes reset) rather than Resume.
- **Gate 2 — the downloader itself:** segmented resume already re-probes and only
  reuses chunk state when the stored validator matches the new response's validator
  and the target length matches the total. If the fresh link secretly serves a
  changed file, chunk state is discarded and the download restarts from zero on its
  own — the swap can never splice two different files together.
- Non-resumable items (`resumable == false`) cannot continue from a byte offset under
  any URL; for them the action is labelled **Refresh & restart** and says so.

### Screens

- `DownloadsScreen` and `DetailsScreen`: the Refresh action beside Retry, shown only
  for `http:403` / `http:410`.
- `BrowserScreen`: the refresh banner, and refresh mode in the media sheet
  (highlighted matches). The pending-refresh item id is transient state in
  `BrowserViewModel`; cancelling the banner clears it and changes nothing.

### Edge cases

- **No `referer`:** items added by pasting a direct link have no page to reopen. For
  them the action becomes **Paste fresh link**: a single field (the add-link sheet's
  field, reused) whose value is run through `LinkAnalyzer.analyze()` to get a
  candidate, then through the same two gates and the same swap.
- **Login walls and changed pages:** the user can interact with the reopened page
  normally (sign in, tap the site's own download button) — the browser's download
  listener already routes page-requested downloads through `BrowserViewModel`, and in
  refresh mode that tap is treated as the user's pick.
- **The fresh link is also expired** by the time it runs: it fails with 403 again and
  the action simply reappears. Refresh is always manual; the app never loops it.
- **HLS items:** the same swap replaces the playlist URL. `HlsDownloader`'s resume
  meta already keys on segment count and first segment URL, so a refreshed playlist
  that differs restarts the stream cleanly instead of mixing segments.
- **Several failed items from one page:** refreshed one at a time in v1. The banner
  flow makes a "refresh all from this page" follow-up easy, but it is not in v1.

### Existing classes it touches

Batch: `BrowserScreen` (`MediaSheet` selection mode), `BrowserViewModel`
(`downloadAll`), `DownloadEngine` (existing `add()` only). Relied on unchanged:
`BrowserController`, `MediaCollector`, `DetectedMedia` / `MediaKind`, `Candidate`.

Refresh: `DownloadEngine` (`refreshAndResume`), `DownloadItem` / `DownloadEvent`
(the new event code), `DownloadsScreen`, `DetailsScreen`, `AppRoot` (tab switch +
hand-off), `BrowserViewModel` (pending-refresh state, matching, confirm),
`BrowserScreen` (banner, refresh mode), `BrowserController` (existing `load()`),
`LinkAnalyzer` (paste-a-fresh-link path). Relied on unchanged: `SegmentedDownloader`
and `HlsDownloader` (their resume validation is gate 2), `DownloadStore`, `Notifier`.
No manifest changes, no new storage.
