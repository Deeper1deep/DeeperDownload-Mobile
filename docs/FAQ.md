# FAQ — Deeper Download

Short answers to the questions people ask most. For step-by-step
help, see the [User Guide](USER_GUIDE.md).

النسخة العربية: [FAQ.ar.md](FAQ.ar.md)

## Is the app really free of ads and tracking?

Yes. There are no accounts, no ads, no analytics and no tracking.
The app never sends your data anywhere. `docs/PRIVACY.md` lists
exactly what is stored on your phone and why.

## Where do my downloaded files go?

To the **Download/Deeper** folder on your phone. Torrent files go
to **Download/Deeper/Torrents** when they finish. You can open a
finished file straight from its card in the app.

## A download stopped. Do I have to start over?

Usually not. Downloads keep their progress and resume where they
stopped — even if the app is closed or the phone restarts. Tap
**Resume** on the card. If the link itself expired (the site says
the link is gone), get a fresh link from the site and add it again;
that is a limit of the site, not of the app.

## Why is a download slow?

Speed depends on the site and your connection. The app downloads
big files in several parts at once, which helps on most sites.
Some sites limit speed per connection or per visitor; in that case
nobody can go faster. You can raise the number of connections in
Settings, and check that no speed limit is set there.

## Can I download videos from web pages?

When the built-in browser finds media on a page, it offers it for
download, often with a choice of quality. Some sites protect their
videos or require an account; the app can only download what the
site actually serves to your browser.

## Does the app seed torrents?

No. When a torrent finishes, the app exports the files to your
Downloads folder and leaves the swarm. This is by design: seeding
would use battery and mobile data in the background.

## Why did my torrent not start on mobile data?

If **Wi-Fi only** is on in Settings, torrents wait for Wi-Fi. The
app shows a message instead of starting. Turn the setting off if
you want torrents on mobile data.

## How do I move my bookmarks to a new phone?

In the browser, open the Bookmarks manager and **Export** — you get
an HTML file that this app (and Chrome and Firefox) can **Import**
again on the new phone. Your download links can be moved the same
way with **Export links** in Downloads and Batch import.

## What is the diagnostics log? Is it uploaded?

It is a small list of the app's recent errors (the last 200),
stored only on your phone to help understand problems. It is
**never uploaded or sent anywhere**. In Settings → About →
Diagnostics you can read it, copy or share it yourself, or clear
it. Details are in `docs/PRIVACY.md`.

## Does the app update itself?

No. The app contains no update mechanism and never phones home.
New versions are published where you got the app from; after an
update, the app shows a short "What's New" note once.

## How do I delete everything the app stored?

Remove downloads from the list (you can delete the files too),
clear history in the browser, and for a full wipe use Android
Settings → Apps → Deeper Download → Storage → **Clear data**.
Files already in `Download/Deeper` are normal files — delete them
with your file manager.
