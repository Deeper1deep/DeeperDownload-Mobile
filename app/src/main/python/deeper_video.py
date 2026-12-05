"""Video pages for Deeper Download: yt-dlp reads a page and lists the video's
formats and direct addresses. It only finds them; the app downloads."""

import json


def _options(cache_dir, flat=False):
    opts = {
        "quiet": True,
        "no_warnings": True,
        "noprogress": True,
        "socket_timeout": 20,
        "cachedir": cache_dir or False,
        "noplaylist": not flat,
        "ignoreerrors": False,
    }
    if flat:
        opts["extract_flat"] = "in_playlist"
        opts["playlistend"] = 60
    return opts


def info(url, cache_dir):
    """yt-dlp's answer for one video page, as JSON (the same as `yt-dlp -J`)."""
    import yt_dlp

    with yt_dlp.YoutubeDL(_options(cache_dir)) as ydl:
        found = ydl.extract_info(url, download=False)
        return json.dumps(ydl.sanitize_info(found))


def playlist(url, cache_dir):
    """A playlist's entries (titles and addresses only, fast), as JSON."""
    import yt_dlp

    with yt_dlp.YoutubeDL(_options(cache_dir, flat=True)) as ydl:
        found = ydl.extract_info(url, download=False)
        return json.dumps(ydl.sanitize_info(found))


def version():
    from yt_dlp.version import __version__

    return __version__
