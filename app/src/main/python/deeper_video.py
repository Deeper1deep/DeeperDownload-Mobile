"""Video pages for Deeper Download: yt-dlp reads a page and lists the video's
formats and direct addresses. It only finds them; the app downloads."""

import json
import re
import urllib.request
from urllib.parse import urlparse

_BROWSER_UA = (
    "Mozilla/5.0 (Linux; Android 14; SM-A356E) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
)
_SHARE = re.compile(r"^/share/(?:[vrp]/)?[^/]+/?$")


def resolve_share(url):
    """Facebook share links (facebook.com/share/v/...) only redirect to the real video page,
    and yt-dlp has no reader for the share form. Follow the redirect and return the final
    address; any failure returns the link unchanged."""
    try:
        parts = urlparse(url)
        host = (parts.hostname or "").lower()
        if not (host == "facebook.com" or host.endswith(".facebook.com")):
            return url
        if not _SHARE.match(parts.path):
            return url
        req = urllib.request.Request(url, headers={"User-Agent": _BROWSER_UA})
        with urllib.request.urlopen(req, timeout=15) as resp:
            final = resp.geturl()
        if final and "/share/" not in final and "/login" not in final:
            return final
    except Exception:
        pass
    return url


def _with_request_headers(ydl, found):
    """Puts the headers yt-dlp itself would send (user agent, referer, and the cookies it
    collected for that address) into each format, so the app's downloader can send the same."""
    if not isinstance(found, dict):
        return
    jar = getattr(ydl, "cookiejar", None)
    for fmt in found.get("formats") or []:
        if not isinstance(fmt, dict) or not fmt.get("url"):
            continue
        headers = dict(fmt.get("http_headers") or found.get("http_headers") or {})
        try:
            cookie = jar.get_cookie_header(fmt["url"]) if jar is not None else ""
        except Exception:
            cookie = ""
        if cookie:
            headers["Cookie"] = cookie
        fmt["http_headers"] = headers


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
        found = ydl.extract_info(resolve_share(url), download=False)
        _with_request_headers(ydl, found)
        return json.dumps(ydl.sanitize_info(found))


def playlist(url, cache_dir):
    """A playlist's entries (titles and addresses only, fast), as JSON."""
    import yt_dlp

    with yt_dlp.YoutubeDL(_options(cache_dir, flat=True)) as ydl:
        found = ydl.extract_info(resolve_share(url), download=False)
        return json.dumps(ydl.sanitize_info(found))


def version():
    from yt_dlp.version import __version__

    return __version__
