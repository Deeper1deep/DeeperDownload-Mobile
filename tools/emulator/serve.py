#!/usr/bin/env python3
"""Static test site with byte ranges, ETags and an optional per-connection speed limit (?kbps=N).

Writes the number of body bytes sent per file name to <stats_dir>/<name>.sent, so a test can tell
how far a download is and whether it was resumed or started again."""
import os, sys, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit, parse_qs

ROOT, STATS, PORT = sys.argv[1], sys.argv[2], int(sys.argv[3])
TYPES = {".html": "text/html", ".mp4": "video/mp4", ".m4s": "video/iso.segment", ".m3u8": "application/vnd.apple.mpegurl",
         ".ts": "video/mp2t", ".mpd": "application/dash+xml", ".bin": "application/octet-stream"}
sent = {}
lock = threading.Lock()


def count(name, n):
    with lock:
        sent[name] = sent.get(name, 0) + n
        with open(os.path.join(STATS, name + ".sent"), "w") as f:
            f.write(str(sent[name]))


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def do_HEAD(self):
        self.answer(body=False)

    def do_GET(self):
        self.answer(body=True)

    def answer(self, body):
        parts = urlsplit(self.path)
        path = os.path.normpath(os.path.join(ROOT, parts.path.lstrip("/") or "index.html"))
        if not path.startswith(os.path.abspath(ROOT)) or not os.path.isfile(path):
            self.send_response(404)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        kbps = int(parse_qs(parts.query).get("kbps", ["0"])[0])
        size = os.path.getsize(path)
        start, end, status = 0, size - 1, 200
        requested = self.headers.get("Range", "")
        if requested.startswith("bytes="):
            a, _, b = requested[6:].split(",")[0].partition("-")
            if a:
                start, end = int(a), min(int(b), size - 1) if b else size - 1
            else:
                start = max(0, size - int(b))
            if start >= size:
                self.send_response(416)
                self.send_header("Content-Range", f"bytes */{size}")
                self.send_header("Content-Length", "0")
                self.end_headers()
                return
            status = 206
        self.send_response(status)
        self.send_header("Content-Type", TYPES.get(os.path.splitext(path)[1], "application/octet-stream"))
        self.send_header("Content-Length", str(end - start + 1))
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("ETag", f'"{size}-{int(os.path.getmtime(path))}"')
        if status == 206:
            self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        self.end_headers()
        if not body:
            return
        left = end - start + 1
        step = 8 * 1024 if kbps else 256 * 1024
        try:
            with open(path, "rb") as f:
                f.seek(start)
                while left > 0:
                    chunk = f.read(min(step, left))
                    self.wfile.write(chunk)
                    left -= len(chunk)
                    count(os.path.basename(path), len(chunk))
                    if kbps:
                        time.sleep(len(chunk) / (kbps * 1024))
        except (BrokenPipeError, ConnectionResetError):
            self.close_connection = True

    def log_message(self, fmt, *args):
        sys.stderr.write("%s %s %s\n" % (self.log_date_time_string(), fmt % args, self.headers.get("Range", "")))


os.makedirs(STATS, exist_ok=True)
ROOT = os.path.abspath(ROOT)
ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
