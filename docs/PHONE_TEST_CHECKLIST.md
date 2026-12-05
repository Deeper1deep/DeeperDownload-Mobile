# Phone test checklist

A short test you can do on one Android phone, even with weak mobile data.
You need about 30 minutes. For each step: do what it says, then check that
what *should* happen really happens. If something is different, write down
the step number and read "How to report a bug" at the end.

## 1. Install and first launch

**Do:** Install the app and open it for the first time.
**Should happen:** A short welcome (onboarding) walks you through the app.
When the app asks about notifications, tap **Allow**. At the end you land on
the Downloads screen.

## 2. Download a normal file by link

**Do:** Tap the **+** button, paste a link to a small file (for example a
PDF or ZIP from a site you trust), and start the download.
**Should happen:** The file appears in the list, the progress bar moves, and
it finishes. The file itself is in the **Download/Deeper** folder on the
phone.

## 3. Pause and resume

**Do:** Start downloading a bigger file. While it is running, tap **Pause**.
Wait a few seconds, then tap **Resume**.
**Should happen:** Pausing stops the progress. Resuming continues from
where it stopped — it does not start again from zero.

## 4. Download a video from the browser

**Do:** Open the **Browser** tab, go to a page with a video, and tap the
download button.
**Should happen:** A sheet opens with **Video** and **Audio** tabs. Pick a
quality under Video and start it — the download appears in the Downloads
list like any other file.

## 5. Quick links on the browser home

**Do:** Open a new, empty browser tab and look at the start page. Tap the
**YouTube** tile.
**Should happen:** YouTube opens in that same tab.

## 6. Incognito tab

**Do:** Open a new **incognito** tab, visit any website, then close the tab.
Open the browser history.
**Should happen:** The site you visited in the incognito tab is **not** in
the history.

## 7. Torrent via magnet link

**Do:** Copy a magnet link for a legal test file (for example a Linux ISO
from its official site), paste it with the **+** button, and add it.
**Should happen:** The torrent appears in the **Torrent** tab and in the
Downloads list with progress, peers and speed. When it finishes, the file
is in **Download/Deeper/Torrents**.

## 8. Wi-Fi only

**Do:** Turn Wi-Fi **off** and keep mobile data on. Go to **Settings** and
turn on **Wi-Fi only**. Start a download. Then turn Wi-Fi **on**.
**Should happen:** On mobile data the download waits and says it is
waiting for Wi-Fi — it does not use your mobile data. When Wi-Fi comes
back, the download starts by itself.

## 9. Change the save folder

**Do:** Go to **Settings → Save folder** and pick a folder you can find
easily. Download a small file.
**Should happen:** The finished file is inside the folder you picked, not
in Download/Deeper.

## 10. Rename a finished download

**Do:** On a finished download, tap the **⋮** menu and choose **Rename**
(you can also open the download's details and tap Rename there). Type a
new name and confirm.
**Should happen:** The list shows the new name, and the file on the phone
has the new name too. The ending of the name (like `.mp4`) stays the same.

## 11. What's New and Diagnostics

**Do:** After installing an update, open the app. Then go to
**Settings → About → Diagnostics**.
**Should happen:** A **What's New** message appears once after the update.
The Diagnostics screen shows a text log of what the app has been doing.

## How to report a bug

1. Open **Settings → About → Diagnostics** and copy the log.
2. Send the log together with:
   - the step number from this list (or what you were doing),
   - what you expected to happen,
   - what actually happened,
   - your phone model and Android version,
   - a screenshot, if you can take one.
3. Send it to the person who gave you the app. The copied log is the most
   important part — it usually shows exactly where things went wrong.

## Browser engine (WebView) checks

1. Settings > Browser > Browser engine: provider, version, Chromium version and feature list are shown; no history or cookies.
2. Open a site that reports your user agent: it shows the device's real Chrome version, not 124.0; desktop mode shows a desktop agent with the same version.
3. Sign in to a site in a normal tab. Open a private tab: you are NOT signed in. Sign in there separately; open a second private tab: signed in.
4. Close one private tab: the other still works. Close the last: the normal tab is still signed in. Open a new private tab: the old private session is gone (also local storage / IndexedDB).
5. Download a file from a private tab: it works, and the server does not receive your normal cookies.
6. On a device whose WebView lacks multi-profile: "New private tab" shows the explanation and opens nothing.
7. (Debug build) crash a tab's renderer: the app stays open, the tab shows the recovery card, Retry reloads it; other tabs are fine.
8. Open 5+ tabs, switch between them, watch for slowdowns.
