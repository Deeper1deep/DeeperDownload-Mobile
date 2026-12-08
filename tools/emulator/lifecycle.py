"""Interruption and recovery scenarios, run by run_test.py on the same emulator.

Every download is checked by checksum, and the bytes the test server sent show whether it was
resumed (little more than the file size) or started again."""
import hashlib, json, os, subprocess, time

SITE = "http://10.0.2.2:8080/"


def run(t):
    """[t] is the run_test module: adb, shell, wait_for, tap, step, shot, PKG, ACTIVITY, MEDIA, STATS."""

    def sha(path):
        h = hashlib.sha256()
        with open(path, "rb") as f:
            for block in iter(lambda: f.read(1 << 20), b""):
                h.update(block)
        return h.hexdigest()

    def served(name):
        try:
            return int(open(os.path.join(t.STATS, name + ".sent")).read() or 0)
        except (OSError, ValueError):
            return 0

    def size_of(name):
        return os.path.getsize(os.path.join(t.MEDIA, name))

    def start_link(url):
        t.shell(f"am start -W -a android.intent.action.VIEW -d '{url}' -n {t.PKG}/{t.ACTIVITY}")
        button = t.wait_for("Start download", 60)[-1]
        time.sleep(1)
        button = t.wait_for("Start download", 10)[-1]
        t.tap(button)

    def wait_served(name, fraction, timeout=120):
        end = time.time() + timeout
        while time.time() < end:
            if served(name) >= size_of(name) * fraction:
                return
            time.sleep(1)
        raise AssertionError(f"{name}: only {served(name)} of {size_of(name)} bytes were sent")

    def wait_complete(name, timeout=420, resumed=True):
        wanted = sha(os.path.join(t.MEDIA, name))
        stem = os.path.splitext(name)[0]
        end = time.time() + timeout
        seen = {}
        while time.time() < end:
            seen = t.device_files()
            for path, size in seen.items():
                base = os.path.basename(path)
                if base.startswith(stem) and base.endswith(".bin") and size == size_of(name):
                    got = t.shell(f"sha256sum '{path}'", timeout=120).split()[0]
                    if got == wanted:
                        if resumed and served(name) > size_of(name) * 1.6:
                            raise AssertionError(f"{name}: started again instead of resuming ({served(name)} bytes sent)")
                        return path
            time.sleep(3)
        raise AssertionError(f"{name}: not completed; served {served(name)}; files {seen}")

    def slow(name):
        return SITE + name + "?kbps=40"

    def dash():
        before = set(t.device_files())
        start_link(SITE + "dash/dashclip.mpd")
        end = time.time() + 120
        merged = None
        while time.time() < end and not merged:
            for path, size in t.device_files().items():
                if path not in before and path.endswith(".mp4") and "dashclip" in os.path.basename(path) and size > 10000:
                    merged = path
            time.sleep(3)
        assert merged, f"no merged DASH file; files {t.device_files()}"
        time.sleep(3)
        local = os.path.join(t.OUT, "dash_result.mp4")
        t.adb("pull", merged, local, timeout=120)
        info = json.loads(subprocess.check_output(
            ["ffprobe", "-v", "error", "-show_streams", "-show_format", "-of", "json", local]))
        kinds = sorted(s["codec_type"] for s in info["streams"])
        assert kinds == ["audio", "video"], f"streams: {kinds}"
        duration = float(info["format"]["duration"])
        assert 7.0 < duration < 9.5, f"duration {duration}"

    def killed():
        start_link(slow("killed.bin"))
        wait_served("killed.bin", 0.3)
        t.shell(f"am force-stop {t.PKG}")
        time.sleep(3)
        assert not t.shell(f"pidof {t.PKG}", check=False).strip()
        t.shell(f"am start -W -n {t.PKG}/{t.ACTIVITY} --ez deeper.skip_home true")
        wait_complete("killed.bin")

    def offline():
        start_link(slow("offline.bin"))
        wait_served("offline.bin", 0.2)
        t.shell("svc wifi disable; svc data disable")
        try:
            time.sleep(25)
            t.shot("20_offline")
        finally:
            t.shell("svc wifi enable; svc data enable")
        wait_complete("offline.bin")

    def toggle_wifi_only():
        t.tap(t.wait_for("Settings", 20, exact=True)[-1])
        time.sleep(1.5)
        row = None
        for _ in range(8):
            found = t.find_all(t.dump(), "Wi-Fi only", exact=True)
            if found:
                row = found[0]
                break
            t.shell("input swipe 500 1700 500 900 300")
            time.sleep(1)
        assert row, "the Wi-Fi only setting is not on screen"
        width = int(t.shell("wm size").split(":")[-1].strip().split("x")[0])
        t.shell(f"input tap {width - 120} {row['cy'] + 20}")
        time.sleep(1.5)
        t.shot("21_wifi_only_setting")
        t.tap(t.wait_for("Downloads", 20, exact=True)[-1])

    def wifi_only():
        toggle_wifi_only()
        try:
            start_link(slow("wifionly.bin"))
            wait_served("wifionly.bin", 0.2)
            # Leaving Wi-Fi: mobile data stays on, so the phone is online but must not download.
            t.shell("svc wifi disable")
            time.sleep(12)
            first = served("wifionly.bin")
            time.sleep(12)
            second = served("wifionly.bin")
            t.shot("22_held_on_mobile_data")
            assert second - first < 64 * 1024, f"still downloading on mobile data: {second - first} bytes in 12 s"
            assert second < size_of("wifionly.bin")
            t.shell("svc wifi enable")
            wait_complete("wifionly.bin")
        finally:
            t.shell("svc wifi enable")
            toggle_wifi_only()

    def updated():
        start_link(slow("updated.bin"))
        wait_served("updated.bin", 0.2)
        t.install()
        # The app is not opened again: the update broadcast has to bring the download back.
        wait_complete("updated.bin")

    def rebooted():
        t.shell(f"am start -W -n {t.PKG}/{t.ACTIVITY} --ez deeper.skip_home true")
        start_link(slow("rebooted.bin"))
        wait_served("rebooted.bin", 0.2)
        t.shell("input keyevent 3")
        t.adb("reboot", timeout=60)
        t.adb("wait-for-device", timeout=300)
        end = time.time() + 300
        while t.shell("getprop sys.boot_completed", check=False).strip() != "1":
            assert time.time() < end, "the emulator did not boot again"
            time.sleep(3)
        t.shell("input keyevent 82", check=False)
        wait_complete("rebooted.bin")

    def large():
        t.shell(f"am start -W -n {t.PKG}/{t.ACTIVITY} --ez deeper.skip_home true")
        time.sleep(3)
        start_link(SITE + "large.bin")
        peak = 0
        end = time.time() + 300
        while served("large.bin") < size_of("large.bin") and time.time() < end:
            for line in t.shell(f"dumpsys meminfo {t.PKG}", check=False).splitlines():
                words = line.split()
                if words[:2] == ["TOTAL", "PSS:"]:
                    peak = max(peak, int(words[2]))
            time.sleep(1)
        wait_complete("large.bin", resumed=False)
        print(f"peak memory while downloading 300 MB: {peak // 1024} MB")
        assert 0 < peak < 450 * 1024, f"peak PSS {peak} KB"

    def torrent_service():
        magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=deeper-test"
        t.shell(f"am start -W -a android.intent.action.VIEW -d '{magnet}' -n {t.PKG}/{t.ACTIVITY}")
        t.tap(t.wait_for(t.TORRENT_ADD, 60, exact=True)[-1])
        end = time.time() + 40
        services = ""
        while time.time() < end:
            services = t.shell(f"dumpsys activity services {t.PKG}", check=False)
            if "TorrentService" in services and "isForeground=true" in services:
                break
            time.sleep(2)
        assert "TorrentService" in services and "isForeground=true" in services, services[-1500:]
        t.shell("input keyevent 3")
        time.sleep(5)
        assert "TorrentService" in t.shell(f"dumpsys activity services {t.PKG}", check=False)
        t.shell("cmd statusbar expand-notifications")
        time.sleep(2)
        t.shot("23_torrent_notification")
        t.shell("cmd statusbar collapse")

    t.step("DASH stream is downloaded and merged (picture + sound)", dash)
    t.step("download resumes after the app is closed and reopened", killed)
    t.step("download resumes after the network is lost", offline)
    t.step("Wi-Fi only holds the download on mobile data", wifi_only)
    t.step("download resumes after an app update, without opening the app", updated)
    t.step("download resumes after a reboot, without opening the app", rebooted)
    t.step("300 MB download stays within memory bounds", large)
    t.step("torrent runs in its own foreground service", torrent_service)
