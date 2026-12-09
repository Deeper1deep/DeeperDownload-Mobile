#!/usr/bin/env python3
"""Drives the installed app on an emulator with adb + uiautomator and checks the browser flow.
Usage: run_test.py <out_dir> <media_dir> [apk]
Writes screenshots, ui dumps and report.md into <out_dir>. Exits 1 if any step failed."""
import json, re, subprocess, sys, time, os, traceback, shlex
import xml.etree.ElementTree as ET

OUT, MEDIA = sys.argv[1], sys.argv[2]
APK = sys.argv[3] if len(sys.argv) > 3 else None
# The debug build has applicationIdSuffix ".debug", so the installed package is not com.deeper.download.
PKG = os.environ.get("APP_ID", "com.deeper.download.debug")
ACTIVITY = "com.deeper.download.MainActivity"  # namespace stays com.deeper.download
os.makedirs(OUT, exist_ok=True)
results = []

def adb(*a, check=True, timeout=60):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=timeout)
    if check and r.returncode != 0:
        raise RuntimeError(f"adb {' '.join(a)} failed: {r.stderr.decode(errors='ignore')[:300]}")
    return r.stdout

def shell(cmd, **k):
    return adb("shell", cmd, **k).decode(errors="ignore")

def shot(name):
    data = adb("exec-out", "screencap", "-p")
    with open(os.path.join(OUT, f"{name}.png"), "wb") as f:
        f.write(data)

def dump():
    shell("uiautomator dump /sdcard/ui.xml >/dev/null 2>&1", check=False)
    xml = adb("exec-out", "cat", "/sdcard/ui.xml", check=False).decode(errors="ignore")

    try:
        return ET.fromstring(xml)
    except Exception:
        return None

def nodes(root):
    if root is None:
        return []
    out = []
    for n in root.iter("node"):
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
        if not m:
            continue
        x1, y1, x2, y2 = map(int, m.groups())
        out.append({"text": n.get("text", ""), "desc": n.get("content-desc", ""), "cx": (x1 + x2) // 2, "cy": (y1 + y2) // 2, "y": y1})
    return out

def find_all(root, pattern, exact=False):
    p = pattern.lower()
    res = []
    for n in nodes(root):
        for v in (n["text"], n["desc"]):
            v = v.lower()
            if (v == p) if exact else (p in v and v):
                res.append(n)
                break
    return sorted(res, key=lambda n: (n["y"], n["cx"]))

def wait_for(pattern, timeout=40, exact=False, count=1):
    end = time.time() + timeout
    while time.time() < end:
        root = dump()

        found = find_all(root, pattern, exact)
        if len(found) >= count:
            return found
        time.sleep(1.5)
    raise AssertionError(f"'{pattern}' (x{count}) did not appear within {timeout}s")

def tap(n):
    shell(f"input tap {n['cx']} {n['cy']}")

last_screen = []

def save_failure(name):
    """Screenshot + raw uiautomator dump + logcat snapshot for one failed step."""
    tag = "FAIL_" + re.sub(r"\W+", "_", name)
    try:
        shot(tag)
    except Exception as e:
        print("screenshot failed:", e)
    try:
        shell("uiautomator dump /sdcard/ui.xml >/dev/null 2>&1", check=False)
        raw = adb("exec-out", "cat", "/sdcard/ui.xml", check=False)
        with open(os.path.join(OUT, tag + ".xml"), "wb") as f:
            f.write(raw)
        root = ET.fromstring(raw.decode(errors="ignore"))
        names = []
        for n in root.iter("node"):
            for v in (n.get("text", ""), n.get("content-desc", "")):
                if v.strip() and v.strip() not in names:
                    names.append(v.strip())
        last_screen[:] = names[:60]
    except Exception as e:
        print("ui dump failed:", e)

    try:
        with open(os.path.join(OUT, tag + "_logcat.txt"), "wb") as f:
            f.write(adb("logcat", "-d", check=False))
        with open(os.path.join(OUT, tag + "_state.txt"), "w") as f:
            f.write(shell("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'; pm list packages | grep -i deeper; pidof " + PKG, check=False))
        # also print it: the job log is readable even where the uploaded artifact is not
        print("--- state:", shell("dumpsys window | grep -E 'mCurrentFocus'; pidof " + PKG, check=False).strip())
        print("--- crash buffer:", shell("logcat -d -b crash | tail -n 60", check=False))
        print("--- app lines:")
        for l in app_log_now(80):
            print("   ", l)
        # What the app itself recorded (debug builds allow run-as), its work files and its own log lines.
        print("--- saved downloads:", shell(f"run-as {PKG} cat files/downloads.json", check=False)[-4000:])
        print("--- work files:", shell(f"ls -lR /sdcard/Android/data/{PKG}/files/progress /data/data/{PKG}/cache/merge_tmp 2>&1; run-as {PKG} ls -lR cache/merge_tmp 2>&1", check=False)[-3000:])
        pid = shell(f"pidof {PKG}", check=False).strip().split()
        if pid:
            print("--- app process log:")
            print(shell(f"logcat -d --pid={pid[0]} *:I | grep -iE 'ffmpeg|exception|error|deeper' | grep -vE 'ImeTracker|FrameTracker' | tail -n 60", check=False))
    except Exception as e:
        print("logcat failed:", e)

def killed_by_system():
    """True when Android killed the app because a Google Play services provider it uses (fonts)
    died under it. That is the emulator image updating itself, not an app crash."""
    try:
        log = adb("logcat", "-d", check=False).decode(errors="ignore")
    except subprocess.TimeoutExpired:
        return False  # adb itself is stuck; report the step's own error
    return any("Killing" in l and PKG in l and "depends on provider com.google.android.gms" in l for l in log.splitlines())

def step(name, fn):
    t = time.time()
    try:
        try:
            fn()
        except Exception:
            if not killed_by_system() or shell(f"pidof {PKG}", check=False).strip():
                raise
            print("RETRY", name, "- the system killed the app (Play services restarted); relaunching once")
            shell("logcat -c", check=False)
            shell(f"am start -W -n {PKG}/{ACTIVITY} --ez deeper.skip_home true")
            time.sleep(5)
            fn()
        results.append((name, True, f"{time.time()-t:.0f}s"))
        print("PASS", name)
    except Exception as e:
        results.append((name, False, str(e)[:300]))
        print("FAIL", name, e)
        traceback.print_exc()
        save_failure(name)

def device_files():
    out = shell("find /sdcard/Download/Deeper -type f 2>/dev/null; true", check=False)
    files = {}
    # One path per line: file names contain spaces (for example "Deeper test page 480p.ts"),
    # so splitting on whitespace would cut them into pieces and silently lose the file.
    for path in out.splitlines():
        path = path.strip()
        if not path:
            continue
        size = shell("stat -c %s " + shlex.quote(path), check=False).strip()
        if size.isdigit():
            files[path] = int(size)
    return files

def wait_for_file(suffix, size, timeout=90):
    end = time.time() + timeout
    seen = {}

    while time.time() < end:
        seen = device_files()
        for p, s in seen.items():
            if p.lower().endswith(suffix) and not os.path.basename(p).startswith(".") and s == size:
                return p
        time.sleep(2)
    raise AssertionError(f"no {suffix} file of {size} bytes in Download/Deeper; saw {seen}")

mp4_size = os.path.getsize(os.path.join(MEDIA, "clip.mp4"))
hls_dir = os.path.join(MEDIA, "hls", "q480")
hls_size = sum(os.path.getsize(os.path.join(hls_dir, f)) for f in os.listdir(hls_dir) if f.endswith(".ts"))
BASE = "http://10.0.2.2:8080/index.html"

def install():
    if not APK:
        return
    out = adb("install", "-r", APK, check=False, timeout=180).decode(errors="ignore")
    print(out)
    if "Success" not in out:
        raise RuntimeError("adb install failed: " + out[:200])

def launch():
    pm = shell(f"pm path {PKG}", check=False).strip()
    if not pm.startswith("package:"):
        raise AssertionError(f"package {PKG} is not installed; installed: {shell('pm list packages | grep -i deeper', check=False).strip() or 'none'}")
    adb("shell", "pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS", check=False)
    shell(f"am force-stop {PKG}")
    shell("logcat -c", check=False)
    out = shell(f"am start -W -n {PKG}/{ACTIVITY} --ez deeper.skip_home true")
    print(out)
    if "Error" in out or "Exception" in out:
        raise RuntimeError("am start failed: " + out.strip()[:250])

    # verify the app is really in front before any UI step
    end = time.time() + 30
    while time.time() < end:
        focus = shell("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'", check=False)
        if PKG in focus and shell(f"pidof {PKG}", check=False).strip():
            break
        time.sleep(1)
    else:
        raise AssertionError("app is not in front 30s after am start; focus: " + focus.strip()[:200])
    # A fresh install opens on the first-run intro. Walk it with the bottom button:
    # "Skip" is drawn under the status bar on this device, so taps there never arrive.
    end = time.time() + 90
    while time.time() < end:
        root = dump()
        button = find_all(root, "Get started", exact=True) or find_all(root, "Next", exact=True)
        if button:
            tap(button[0])
            time.sleep(2)
            continue
        if find_all(root, "Browser"):
            break
        time.sleep(1.5)
    wait_for("Downloads", 40)
    time.sleep(2)
    shot("01_downloads")

def tabs():
    for i, (label, name) in enumerate([("Browser", "02_browser"), ("Torrent", "03_torrent"), ("Settings", "04_settings"), ("Downloads", "05_downloads_again")]):
        tap(wait_for(label, 20, exact=True)[-1])
        time.sleep(1.5)
        shot(name)

def open_page():
    tap(wait_for("Browser", 20, exact=True)[-1])
    hint = wait_for("Search or type an address", 20)[0]
    tap(hint)
    time.sleep(1)
    shell("input text '" + BASE + "'")
    shell("input keyevent 66")
    wait_for("Download detected media", 60)
    time.sleep(1)
    shot("06_browser_page_with_fab")

NOISE = re.compile(r"Using default boot image|Leaving lock profiling|RuntimeInit uid|Calling main entry|Shutting down VM|WakeLock")

def app_log_now(limit=60):
    """Errors, crashes and process deaths seen so far, without the uiautomator noise."""
    raw = adb("logcat", "-d", "-v", "threadtime", check=False).decode(errors="ignore").splitlines()
    pat = re.compile(r"FATAL EXCEPTION|AndroidRuntime|Fatal signal|ANR in|has died|Force finishing|am_crash|am_proc_died|Process: |Caused by|\tat com\.deeper|" + re.escape(PKG))
    hits = [l[:260] for l in raw if pat.search(l) and not NOISE.search(l)]
    return hits[-limit:]

def open_sheet():
    """Taps the floating button until the media sheet shows (retries, with the tap point logged)."""
    last = None
    for attempt in range(1, 4):
        fab = wait_for("Download detected media", 20)[0]
        print(f"tap attempt {attempt} on the floating button at ({fab['cx']},{fab['cy']})")
        tap(fab)
        try:
            wait_for("Media on this page", 8)
            return
        except AssertionError as e:
            last = e
            shot(f"06b_sheet_missing_attempt{attempt}")
            root = dump()
            print("app log after the tap:")
            for l in app_log_now():
                print("   ", l)
            print("screen after tap:", sorted({n["text"] or n["desc"] for n in nodes(root) if n["text"] or n["desc"]}))
            ime = shell("dumpsys input_method | grep -E 'mInputShown|isInputViewShown' | head -3", check=False).strip()
            focus = shell("dumpsys window | grep mCurrentFocus", check=False)
            print("keyboard state:", ime.replace("\n", " | "), "| focus:", focus.strip()[:120])
            # Back closes the keyboard, but only press it while the app really has focus: Back on the app itself leaves it.
            if PKG in focus and ("mInputShown=true" in ime or "isInputViewShown=true" in ime):
                print("keyboard may cover the button; closing it with Back")
                shell("input keyevent 4")
            time.sleep(1.5)
    raise last

def media_sheet():
    open_sheet()
    # one button for the mp4 and one per HLS quality
    wait_for("Download", 60, exact=True, count=3)
    time.sleep(1)
    shot("07_media_sheet")
    root = dump()
    assert find_all(root, "Deeper test page"), "the video is not listed; screen: %s" % [n["text"] for n in nodes(root) if n["text"]]
    assert find_all(root, "HLS stream"), "HLS stream is not listed"
    assert find_all(root, "Choose quality"), "quality choice is not shown"
    assert find_all(root, "480p") and find_all(root, "240p"), "HLS qualities are not shown"

def download_mp4():
    buttons = wait_for("Download", 20, exact=True, count=3)
    tap(buttons[0])
    time.sleep(2)
    shot("08_after_mp4_tap")
    p = wait_for_file(".mp4", mp4_size)
    print("mp4 saved at", p)

def download_hls():
    tap(wait_for("Browser", 20, exact=True)[-1])
    root = dump()
    if not find_all(root, "Media on this page"):
        tap(wait_for("Download detected media", 20)[0])
    buttons = wait_for("Download", 40, exact=True, count=3)
    tap(buttons[1])  # best quality (480p) comes first among the stream's levels
    time.sleep(2)
    shot("09_after_hls_tap")
    # The app wraps the pieces into an MP4: check the streams and the length of what was saved.
    before = os.path.join(OUT, "hls_result.mp4")
    end = time.time() + 120
    saved = None
    while time.time() < end and not saved:
        for path, size in device_files().items():
            if path.lower().endswith(".mp4") and size > 10000 and size != mp4_size and not os.path.basename(path).startswith("."):
                saved = path
        time.sleep(2)
    assert saved, f"no HLS result; files {device_files()}"
    time.sleep(3)
    adb("pull", saved, before, timeout=120)
    info = json.loads(subprocess.check_output(
        ["ffprobe", "-v", "error", "-show_streams", "-show_format", "-of", "json", before]))
    kinds = sorted(s["codec_type"] for s in info["streams"])
    assert kinds == ["audio", "video"], f"streams: {kinds}"
    assert any(s.get("width") == 640 for s in info["streams"]), "not the 480p level"
    assert 7.0 < float(info["format"]["duration"]) < 9.5, info["format"]["duration"]
    print("hls saved at", saved)

def downloads_list():

    tap(wait_for("Downloads", 20, exact=True)[-1])
    wait_for("Deeper test page", 20)
    time.sleep(1)
    shot("10_downloads_list")

def protection():
    tap(wait_for("Browser", 20, exact=True)[-1])
    tap(wait_for("Protection", 20)[0])
    wait_for("Filter lists", 20)
    time.sleep(1)
    shot("11_protection_sheet")

step("install APK", install)
step("launch app", launch)
step("walk the four tabs", tabs)
step("open test page, detection button appears", open_page)
step("media sheet lists mp4 + HLS qualities", media_sheet)
step("mp4 download lands in Download/Deeper with right size", download_mp4)
step("HLS download lands in Download/Deeper with right size", download_hls)
step("downloads list shows the files", downloads_list)
step("protection sheet opens", protection)

def close_sheets():
    for _ in range(3):
        if find_all(dump(), "Filter lists") or find_all(dump(), "Media on this page"):
            shell("input keyevent 4")
            time.sleep(1.5)

def menu_item(label):
    tap(wait_for("More options", 20, exact=True)[-1])
    time.sleep(1.5)
    found = find_all(dump(), label, exact=True)
    if not found:
        shell("input swipe 500 1800 500 600 300")
        time.sleep(1)
        found = wait_for(label, 10, exact=True)
    return found[0]

def redesign_screens():
    close_sheets()
    tap(wait_for("Browser", 20, exact=True)[-1])
    time.sleep(1)
    close_sheets()
    tap(wait_for("More options", 20, exact=True)[-1])
    time.sleep(1.5)
    shot("12_menu")
    shell("input keyevent 4")
    tap(wait_for("Home", 20, exact=True)[0])
    wait_for("Continue browsing", 20)
    shot("13_home")
    tap(wait_for("Tabs", 20, exact=True)[0])
    wait_for("New tab", 20)
    time.sleep(1)
    shot("14_tabs")
    shell("input keyevent 4")
    tap(menu_item("History"))
    wait_for("Reading list", 20)
    shot("15_history")
    shell("input keyevent 4")
    tap(menu_item("New incognito tab"))
    time.sleep(2)
    shot("16_private")

step("redesigned screens open", redesign_screens)

STATS = os.environ.get("STATS_DIR", os.path.join(OUT, "served"))
TORRENT_ADD = "Add torrent"
import lifecycle
lifecycle.run(sys.modules[__name__])

with open(os.path.join(OUT, "logcat.txt"), "wb") as f:
    log_raw = adb("logcat", "-d", check=False)
    f.write(log_raw)
with open(os.path.join(OUT, "device_files.txt"), "w") as f:
    f.write(repr(device_files()))

def key_logcat(text, limit=80):
    keep = []
    for line in text.splitlines():
        m = re.match(r"\S+\s+\S+\s+\d+\s+\d+\s+([A-Z])\s", line)

        lvl = m.group(1) if m else ""
        if (lvl in ("E", "F") or re.search(r"FATAL EXCEPTION|AndroidRuntime|ANR in|has died|Force finishing|Start proc " + re.escape(PKG) + r"|Displayed " + re.escape(PKG), line)):
            if "audit" in line or "chatty" in line or NOISE.search(line):
                continue
            keep.append(line[:240])
    return keep[-limit:]

lines = ["| step | result | detail |", "|---|---|---|"]
for n, ok, d in results:
    lines.append(f"| {n} | {'PASS' if ok else 'FAIL'} | {d} |")
if not all(ok for _, ok, _ in results):
    lines += ["", f"Package `{PKG}`, activity `{ACTIVITY}`", "", "### Key logcat lines (errors, crashes, app start)", "```"]
    lines += key_logcat(log_raw.decode(errors="ignore")) or ["(none)"]
    lines += ["```", "", "### Screen elements at the first failure", "```"]
    lines += last_screen or ["(no UI dump available)"]
    lines += ["```"]
with open(os.path.join(OUT, "report.md"), "w") as f:
    f.write("\n".join(lines) + "\n")
print("\n".join(lines))
sys.exit(0 if all(ok for _, ok, _ in results) else 1)
