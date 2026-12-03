# Phone test checklist

Things only a real phone can prove. Work through a section, tick what passes,
and note anything odd with the exact step number. Most sections need Wi-Fi;
the ones that say "cut the connection" are easiest with airplane mode.

## Browser start screen

1. Open the app and go to the Browser tab. **Expected:** the start screen
   shows an address/search bar you can tap and type in. (This is the check
   that failed before — the bar must be visible, not just present in code.)
2. Tap the bar, type a full address like `example.com`, and go.
   **Expected:** the site loads over https.
3. Kill the app from Recents and reopen it. **Expected:** the browser opens
   cleanly on its home/start page, no crash, no blank white screen.

## Address bar and Google search

4. Type two plain words (for example `weather tomorrow`) in the address bar
   and go. **Expected:** a Google search results page for those words opens.
5. Type one word with no dot (for example `news`) and go. **Expected:** it is
   treated as a Google search, not as a broken address.
6. Type a full link with `https://` in front and go. **Expected:** the page
   itself opens, not a search for the link text.
7. Type an Arabic phrase and go. **Expected:** Google search opens with the
   Arabic text intact in the results.

## Downloading and resume

8. Start a download of a large file (100 MB or more). **Expected:** it
   appears in Downloads with live percent, speed and remaining time.
9. While it is downloading, turn on airplane mode for about 20 seconds, then
   turn it off. **Expected:** the download pauses or waits, then continues
   from the same percent — it must not restart from 0%.
10. Pause a download yourself, close the app fully, reopen it, and resume.
    **Expected:** it continues from where it stopped.
11. Fill the last of the storage almost completely, then start a download.
    **Expected:** a clear "storage" style failure, not a crash or a corrupt
    file.

## Retry and failed downloads

12. Start a download, cut the connection (airplane mode) and keep it off for
    a few minutes. **Expected:** the app retries a few times on its own, then
    marks the download failed with a readable reason.
13. Turn the connection back on and tap Retry on the failed download.
    **Expected:** it downloads and completes normally.
14. Try to download a link that no longer exists (an old link you know is
    dead). **Expected:** it fails once with a clear status (like 404 or 410)
    and does not retry forever.

## Scheduling (when the feature lands)

15. Schedule a download for 5 minutes from now and lock the phone.
    **Expected:** the download starts by itself at about that time and a
    notification appears.
16. Schedule a download, then restart the phone before the time comes.
    **Expected:** the download still starts at the set time after the
    restart.
17. Turn on "Wi-Fi only" if the option exists, schedule a download while on
    mobile data. **Expected:** it waits, and starts once Wi-Fi connects.

## Batch import

18. Copy a text that contains 3 or 4 download links (mixed with normal
    words) and use the import/paste option in the add-link sheet.
    **Expected:** a preview list shows exactly those links, none missing,
    no duplicates.
19. Include one link that is already in your downloads list.
    **Expected:** it is skipped or clearly marked in the preview, not added
    twice.
20. Start the import. **Expected:** all listed downloads begin and finish,
    each with the right file name.

## History and bookmarks (when they land)

21. Visit three different pages in the browser, then open History.
    **Expected:** all three appear, newest first, with page titles.
22. Visit the same page again. **Expected:** it moves to the top of History
    instead of appearing twice.
23. Bookmark a page with the star, leave, and open Bookmarks.
    **Expected:** the page is listed and tapping it opens it.
24. Tap the star again on the same page. **Expected:** the bookmark is
    removed.
25. Browse in incognito/private mode if the app offers it, then check
    History. **Expected:** nothing from the private session is recorded.

## Speed limits and the queue

26. Set a global speed limit in Settings (for example 512 KB/s) and start a
    big download. **Expected:** the shown speed stays at or under the limit.
27. Start 5 downloads at once with the default settings. **Expected:** only
    the allowed number run together (default 3) and the rest start as the
    first ones finish.
28. Remove the speed limit again. **Expected:** speeds go back to full.

## Torrent (when it lands)

29. Open a magnet link or a `.torrent` file with the app. **Expected:** the
    torrent is added with its real name and file list, not an error.
30. Let a torrent download for a few minutes, pause it, restart the phone,
    and resume. **Expected:** it continues from the same percent and
    finishes with a file that opens correctly.

## Final once-over

31. Rotate the phone during a download and during browsing. **Expected:**
    nothing crashes, loses its place, or restarts a download.
32. Let the phone lock mid-download with battery saver on. **Expected:**
    downloads continue or pause gracefully and recover when you unlock.
