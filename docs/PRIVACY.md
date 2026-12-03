# Privacy — Deeper Download

Deeper Download is built to keep your data on your phone. This page says, in
plain language, what the app stores, what it sends, and how to delete it.
Everything below was checked against the app's code; the few things that
cannot be verified from the code are marked as such.

## The short version

- **No accounts.** The app never asks you to sign in, and there is no server
  run by us for it to sign in to.
- **No analytics, no ads, no tracking.** The app contains no analytics or
  advertising libraries (this is visible in its dependency list,
  `app/build.gradle.kts`).
- **Nothing is sent to us.** There is no "us" receiving data: the developer
  gets no downloads history, no browsing history, no usage reports, nothing.

## What the app stores on your device

All of it stays in the app's private storage on your phone:

- **Your downloads list** (`downloads.json`): the links you added, file
  names, sizes, progress, the referring page for browser-started downloads,
  and a short event log per download (added, paused, resumed, failed).
- **Browser history and bookmarks** (`browser_data.json`): the pages you
  visited in the built-in browser and the pages you starred, including
  any bookmark folders you organise them into. The file carries a format
  version; files written by older versions of the app still load (their
  bookmarks simply sit at the top level until the file is next saved).
- **Settings** (Android shared preferences): your choices — connections,
  speed limits, theme, language, folders.
- **Ad-blocking data**: the filter lists the app downloads (see below),
  your allowed-sites list, and block counters, all stored locally.
- **The downloaded files themselves**, in `Download/Deeper` on your
  storage (or the app's own folder on older Android versions without the
  storage permission).

The app also uses Android's built-in WebView for browsing; the cookies and
site storage the WebView keeps are managed by Android itself, in the app's
private area. *(Not verifiable from the app's code: exactly how Android
stores and expires that WebView data is the operating system's business,
not something the app controls or reads as files.)*

## What leaves your device, and where to

Only the requests needed to do what you asked:

- **The sites you open and download from** receive the requests for those
  pages and files — like any browser or download manager.
- **Cookies:** to download media that a page only serves to logged-in or
  referring visitors, the app attaches **the built-in browser's cookies for
  that same site** (and the page's address as referer) to the download
  request. Cookies are only ever sent to the site they belong to, never to
  the developer or to third parties.
- **Filter lists:** the ad blocker downloads its EasyList and EasyPrivacy
  lists from `easylist.to` and refreshes them from there. *(What easylist.to
  itself logs is governed by that site, not by this app.)*
- **Links you tap in the app** (GitHub, Telegram, this policy) open in your
  browser, under those sites' own policies.

The app does **not** check for updates or phone home in any other way;
there is no update mechanism in the app's code.

## How to clear your data

- **History:** open the browser's History sheet and tap "Clear history".
- **Bookmarks:** remove them one by one in the Bookmarks sheet, with the
  cross on each row.
- **Downloads:** remove items from the downloads list; removing asks
  whether to delete the finished file too. Partial files of removed
  downloads are deleted automatically.
- **Everything at once:** Android Settings → Apps → Deeper Download →
  Storage → **Clear data** erases the downloads list, history, bookmarks
  and settings. Note: this does **not** delete files already downloaded
  into `Download/Deeper` — delete those with your file manager, like any
  other files.
- **Cookies and site data:** the app currently has no button to clear the
  WebView's cookies; "Clear data" above removes them too, since they live
  in the app's private storage.

## Changes

If a future version changes any of this, this page changes with it, in the
same repository: <https://github.com/Deeper1deep/DeeperDownload-Mobile>
