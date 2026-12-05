# Spec: browser tabs, history, bookmarks, incognito

Design only — no code. Written against `phase-3-browser`. The starting point is good news:
`BrowserController` already wraps exactly one tab (its own `WebView`, its own `WebViewClient`,
its own `MediaCollector` and page state), and `BrowserViewModel` owns exactly one of them.
Tabs are therefore "a list of controllers", not a rewrite. Anything marked **(new)** does
not exist yet; every other class named below is in the repo today.

Storage follows the app's existing habits: lists go in a JSON file in `filesDir`, written
via temp-file-then-rename with a `.bad` fallback — the `DownloadStore` pattern — and small
settings go in SharedPreferences (`SettingsRepository`, `ProtectionManager`). No database.

---

## 1. Multiple tabs

### User flow

- The browser toolbar gains a tabs button showing the open-tab count. Tapping it opens
  the tab switcher; tapping a tab switches to it, the ✕ closes it.
- Switcher footer: **New tab** and **New incognito tab**. Closing the active tab moves to
  its neighbour; closing the last tab opens a fresh home tab — there is never a
  zero-tab state. New tabs open the same Google home page as today.
- Opening a link with a long press offers "Open in new tab" (the WebView already has
  `setSupportMultipleWindows(true)`; pop-ups it opens itself keep today's blocking rules).

### Screens

- **(new)** `TabSwitcherScreen`: vertical list (cheaper than a thumbnail grid) — favicon
  initial, title, host, incognito badge where relevant, close button. No page
  screenshots in v1: capturing and storing them costs memory and disk on weak phones.
- `BrowserScreen`: mostly unchanged; its `AndroidView` hosts the *active* controller's
  `webView` and re-parents it when the active tab changes (a `WebView` has one parent).

### Data to store

- **(new)** `BrowserStore` with `tabs.json`: for each normal tab `{id, url, title}` plus
  the active tab id. Saved on navigation and on tab open/close/switch, debounced the
  same way `DownloadEngine` batches `DownloadStore` saves. Incognito tabs are never
  written (see §4). Cap: 50 saved tabs; beyond that the oldest background tab is closed.

### Memory on a weak phone (the main risk)

- A live `WebView` is the heaviest object in the app. **At most 3 controllers stay
  alive**: the active tab plus the two most recent. Switching away already calls
  `BrowserController.setActive(false)` (`onPause`); evicting a colder tab calls
  `destroy()` and keeps only its `tabs.json` entry, so it is recreated from its URL on
  the next switch. The switcher works from the stored entries, not from live views.
- Each tab's `MediaCollector` already caps itself at 40 items; that cap stays per tab.

### Restoring tabs after the app is killed

- On start, `BrowserViewModel` reads `tabs.json` and recreates **only the active tab's**
  controller immediately; other tabs become live lazily on first switch.
- Honest limit: a tab's back/forward stack and scroll position do **not** survive process
  death (`WebView.saveState` is an in-memory bundle and unreliable for this). A restored
  tab reloads its last URL with a fresh back stack. If there is no network, the tab shows
  today's load-failed state and keeps its URL.

---

## 2. Browsing history

### User flow

- Menu entry **History** opens a list grouped by day (Today, Yesterday, then dates),
  newest first, with a search field filtering by title and URL.
- Tapping an entry opens it in the current tab; long-press offers "Open in new tab" and
  "Delete". A **Clear history** action (with confirmation) empties it. A setting in the
  browser menu, "Save history", can turn recording off entirely.

### Screens

- **(new)** `HistoryScreen`: the grouped list above. Nothing else changes.

### Data to store

- `BrowserStore` `history.json`: `{url, title, visitedAt}` per visit. Cap 2,000 entries,
  oldest dropped — a plain JSON file stays cheap at that size; if it ever outgrows this,
  that is the point to revisit storage, not before.
- Recording hooks into `BrowserController`'s client, which already overrides
  `doUpdateVisitedHistory`: it gains an `onVisited(url, isReload)` callback. A visit is
  recorded only when it is not a reload, not the same URL as the immediately previous
  entry, the main frame did not fail (`BrowserController.failed`), and the tab is not
  incognito. The page title is taken from the controller once the page finishes.

---

## 3. Bookmarks

### User flow

- A star in the browser menu (filled when the current page is bookmarked) toggles a
  bookmark for `controller.url` + `controller.title`. Menu entry **Bookmarks** opens
  the list: tap opens in the current tab, long-press offers "Open in new tab" and
  "Remove". No folders or editing in v1.

### Screens and data

- **(new)** `BookmarksScreen`: a simple list, newest first.
- `BrowserStore` `bookmarks.json`: `{url, title, createdAt}`, de-duped by URL (starring
  an already-bookmarked page un-bookmarks it). Bookmarks are few, but they use the same
  store as history for one consistent pattern.

---

## 4. Incognito mode

### User flow

- "New incognito tab" (tab switcher or menu) opens a tab with a visibly different
  toolbar tint and an incognito badge, so the mode is never ambiguous. Closing all
  incognito tabs ends the session. The copy in the switcher says plainly what it does:
  no history and no kept cookies **on this device** — it does not promise anonymity.

### What is and is not stored

- **History:** the `onVisited` callback is suppressed for incognito controllers, and
  incognito tabs are excluded from `tabs.json`, so nothing about them survives the app
  being closed — or even the tab being closed.
- **Cookies — the hard part, stated honestly:** Android's `CookieManager` is one
  app-wide store; there is no per-tab cookie jar, and `DeeperApp`'s HTTP client reads
  that same store. True isolation is not available, so v1 does this instead:
  an incognito controller records the hosts it visits, and when the last incognito tab
  closes, the app expires the cookies for those hosts (re-setting them with a past
  expiry date) and deletes their DOM storage origins. Its WebView also runs with
  `LOAD_NO_CACHE` so pages are not written to the shared disk cache.
  This is best-effort — a cookie set for a parent domain by a normal tab can still be
  sent while an incognito tab is open — and the spec accepts that rather than pretending
  otherwise. The destructive alternative (wiping all cookies on entering incognito)
  would sign the user out of every normal tab and is rejected.
- **Downloads:** media detection works in incognito (§5), and a file the user chooses to
  download becomes a normal download — saving a file is an explicit act, and the
  Downloads list is not browsing history.

---

## 5. Ad blocking and video detection, per tab

These already work per tab by construction, and the design keeps it that way:

- **Blocking:** each controller's own client calls the shared, read-only
  `ProtectionManager` engine (`check(...)`, `cosmeticSelectors(...)`) with *that tab's*
  `pageHost`, and records pop-ups against its own page. `ProtectionManager` and
  `FilterEngine` are app-wide singletons built once in `DeeperApp` — no per-tab copies,
  no changes needed there.
- **Detection:** each controller owns its `MediaCollector` and `media` state, and its
  delayed page scans run only for its own page loads, so a background tab never mixes
  its media into the active tab's sheet.
- **One real change:** `BrowserViewModel`'s media-info map is keyed by media URL alone,
  and its `download()` / `headers()` read *the* controller's URL as Referer. With tabs,
  the info map must be keyed per tab (tab id + URL) and every lookup must use the
  controller that owns the media — otherwise two tabs with the same video would share
  state and send the wrong Referer.

## Existing classes it touches

`BrowserController` (per-tab instances, `onVisited` callback, incognito flag),
`BrowserViewModel` (owns the controller list, active tab, per-tab media info),
`BrowserScreen` (tabs button, switcher/history/bookmarks navigation, re-parenting the
active `WebView`), `DeeperApp` (constructs `BrowserStore` next to `DownloadStore`).
Unchanged but relied on: `ProtectionManager`, `FilterEngine`, `MediaCollector`,
`UrlInput`, `DownloadStore` (the storage pattern). New: `BrowserStore`,
`TabSwitcherScreen`, `HistoryScreen`, `BookmarksScreen`. No manifest change — everything
stays inside the existing `MainActivity`.
