# User Guide — Deeper Download

Deeper Download is a download manager with a built-in browser. It has
no accounts, no ads and no tracking: everything stays on your phone.
This guide explains the everyday tasks in plain language.

النسخة العربية: [USER_GUIDE.ar.md](USER_GUIDE.ar.md)

## Downloading a file

There are four easy ways to start a download:

1. **Paste a link.** Tap the **+** button, paste the link, and tap
   **Analyze**. The app checks the link and shows what it found. Pick
   what you want and tap **Download**.
2. **Share from another app.** In your browser or any app, tap Share
   and choose Deeper Download. The link opens ready to download.
3. **Download from the built-in browser.** Open a page in the Browser
   tab. When a page has videos, music or files, the app detects them
   and offers them for download.
4. **Many links at once.** In the add sheet, open **Batch import** and
   paste one link per line, or import a `.txt` file of links.

While a download runs you can **pause**, **resume** and **cancel** it
from its card. Downloads keep their progress if the app is closed or
the phone restarts: they resume where they stopped.

Finished files are saved in the **Download/Deeper** folder on your
phone, grouped by type if you turned that on in Settings.

### Tips

- The app splits big files into parts and downloads them together,
  which is faster on most connections. You can change the number of
  connections in Settings.
- If a link stops working (for example it expired), the card says so.
  Get a fresh link from the site and add it again.
- Use the search box and the filter chips (All, Active, Done, Failed,
  Torrents) to find downloads. Long-press a card to select several at
  once.

## The built-in browser

The **Browser** tab is a simple web browser:

- Type an address or a search term in the address bar.
- The shield icon shows what the ad blocker stopped on the page. You
  can turn protection off for a site you trust.
- The media button lists the videos, songs and files found on the
  page, ready to download.

### Tabs

- Tap the tabs button to see your open tabs, open a new one, or close
  tabs you no longer need (up to 20).
- Normal tabs are remembered when you close the app. 

### Incognito tabs

- Open an **incognito tab** from the tabs screen when you do not want
  a visit kept: it is not added to your history, and its traces are
  cleared when you close it.
- Note: Android gives an app one shared cookie store, so incognito
  here is about history and traces, not a fully separate browser.

### Finding text and page options

- Use the menu for **Find in page**, **Desktop site** (per tab),
  **Text size**, **Share** and **Copy link**.
- Downloads started from the browser use the page's title as the file
  name.

## Video quality

When a page offers a video in several qualities, the media list shows
a **quality picker**: choose the resolution you want before the
download starts. The list shows each option's size when the site
reports it.

## Torrents

Open the **Torrent** tab (or the Torrents chip in Downloads):

- **Add a magnet link:** paste it in the add sheet and tap
  **Add torrent**.
- **Add a `.torrent` file:** tap **Pick .torrent file** and choose it.
- A torrent card shows progress, speed, time left, and how many peers
  and seeds you are connected to.
- When a torrent finishes, its files are **exported automatically**
  to `Download/Deeper/Torrents`, and the card can open that folder.
- The app does **not seed**: when a download finishes it leaves the
  swarm. That is by design, to save battery and data.
- If **Wi-Fi only** is on in Settings, torrents will not start on
  mobile data; the app tells you instead of failing silently.

## Save folder

In **Settings → Downloads** you can pick a custom save folder. The
choice is stored in the app; until the download engine adopts it,
files keep going to `Download/Deeper`. (We say this plainly rather
than pretend the setting already moves files.)

## Backup and export

- **Your download links:** in Downloads, the menu offers **Export
  links** (a `.txt` file, one link per line) and **Export data**
  (a `.json` file with names and details). Import links back with
  Batch import.
- **Bookmarks:** the browser's Bookmarks manager can **export** your
  bookmarks to an HTML file that Chrome and Firefox understand, and
  **import** such a file back — handy when switching phones.
- **History and bookmarks** live in the browser's History and
  Bookmarks screens, where you can search, tidy folders, and clear
  ranges of history.

## Diagnostics

If something goes wrong, **Settings → About → Diagnostics** shows the
app's own error log (the last 200 events). It stays on your phone and
is never sent anywhere. You can copy it or share it yourself if you
want help, and clear it at any time. See the privacy policy for the
details.

## Good to know

- **Notifications** are asked for at your first download, only to
  show progress and completion. The app works fine without them.
- The app **never checks for updates** and has no analytics. New
  versions are announced wherever you got the app from.
- Your data is yours: see `docs/PRIVACY.md` for exactly what is
  stored and how to delete it.
