#!/usr/bin/env python3
"""Exercise the shipping UI and listener on a newly created, disposable emulator."""
from pathlib import Path
import os
import re
import subprocess
import time
import xml.etree.ElementTree as ET

serial = "emulator-5556"
app = "dev.airq.companion"
sample = "dev.airq.sample"
output = Path("build/airq-screens")
if os.environ.get("RUNNER_ENVIRONMENT") != "github-hosted" or os.environ.get("ANDROID_SERIAL") != serial:
    raise SystemExit("Only the disposable CI emulator is permitted")


def adb(*args, binary=False):
    data = subprocess.check_output(["adb", "-s", serial, *args], timeout=30)
    return data if binary else data.decode("utf-8", errors="replace").strip()


def shell(*args):
    return adb("shell", *map(str, args))


if shell("getprop", "ro.kernel.qemu") != "1" and shell("getprop", "ro.boot.qemu") != "1":
    raise SystemExit("Expected a virtual device")
if shell("getprop", "sys.boot_completed") != "1":
    raise SystemExit("Emulator did not boot")
print("Emulator API", shell("getprop", "ro.build.version.sdk"), flush=True)
output.mkdir(parents=True, exist_ok=True)


def launch():
    shell("am", "start", "-W", "-n", app + "/dev.airq.MainActivity")


def nodes():
    for _ in range(3):
        try:
            shell("rm", "-f", "/data/local/tmp/airq-synthetic-layout.xml")
            shell("uiautomator", "dump", "/data/local/tmp/airq-synthetic-layout.xml")
            xml = adb("exec-out", "cat", "/data/local/tmp/airq-synthetic-layout.xml")
            root = ET.fromstring(xml[xml.index("<?xml"):xml.index("</hierarchy>") + len("</hierarchy>")])
            return [el.attrib for el in root.iter("node") if el.get("package") == app]
        except (ValueError, ET.ParseError, subprocess.CalledProcessError):
            time.sleep(.4)
    return []


def captions(n):
    return [line.strip() for k in ("text", "content-desc") for line in (n.get(k) or "").splitlines()]


def find(label, tries=4, scroll=False):
    for i in range(tries):
        view = nodes()
        for n in view:
            if label in captions(n):
                return n
        if scroll and i < tries - 1:
            shell("input", "swipe", 520, 1600, 520, 650, 350)
        time.sleep(.4)
    screen = [s[:70] for n in view for s in captions(n) if s]
    raise RuntimeError("Missing " + label + " in synthetic screen " + repr(screen))


def tap(label, scroll=False, probe_disabled=False):
    n = find(label, scroll=scroll)
    if not probe_disabled and n.get("enabled") == "false":
        raise RuntimeError("Disabled " + label)
    x, y, u, v = map(int, re.findall(r"\d+", n["bounds"]))
    shell("input", "tap", (x + u) // 2, (y + v) // 2)
    time.sleep(.35)


def screen(name):
    if not nodes():
        raise RuntimeError("No AirQ screen for " + name)
    data = adb("exec-out", "screencap", "-p", binary=True)
    if not data.startswith(b"\x89PNG"):
        raise RuntimeError("Invalid image")
    (output / (name + ".png")).write_bytes(data)
    print("PASS screen", name, flush=True)


def emit(event, kind):
    shell("am", "start", "-W", "-n", sample + "/.Sample", "--ei", "event", event, "--es", "type", kind)
    time.sleep(1.6)


def counts(requested, skipped):
    for _ in range(4):
        view = [s for n in nodes() for s in captions(n)]
        row = next((s for s in view if "Requested" in s and "Skipped" in s), "")
        if re.findall(r"\d+", row) == [str(requested), str(skipped), "0"]:
            print("PASS aggregate counts", requested, skipped, flush=True)
            return
        time.sleep(.45)
    raise RuntimeError(f"Expected {requested} requests, {skipped} skips, observed {row!r}")


def checks():
    tap("Settings")
    tap("Checks", scroll=True)


def home_from_checks():
    tap("Back")
    tap("Back")


def run():
    shell("input", "keyevent", "KEYCODE_WAKEUP")
    shell("wm", "dismiss-keyguard")
    copy = Path(os.environ["AIRQ_TEST_APK"]).resolve(strict=True)
    if copy.name != "optimised.apk" or copy.parent.parent != Path(os.environ["RUNNER_TEMP"]).resolve():
        raise RuntimeError("Expected a disposable test package")
    for apk in ("android/fixture/build/outputs/apk/debug/fixture-debug.apk", str(copy)):
        if "Success" not in adb("install", "-t", apk):
            raise RuntimeError("Test installation failed")
    shell("pm", "grant", sample, "android.permission.POST_NOTIFICATIONS")
    shell("wm", "size", "1080x2280")
    shell("wm", "density", 420)
    for key in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
        shell("settings", "put", "global", key, 0)
    shell("settings", "put", "system", "screen_off_timeout", 900000)
    time.sleep(2)
    launch()
    find("Set up AirQ", tries=7)
    screen("01-start")
    tap("Choose delivery")
    screen("02-delivery")
    tap("Direct Bluetooth")
    find("One paired Air" if int(shell("getprop", "ro.build.version.sdk")) >= 37 else "My Air")
    screen("03-no-permission")
    tap("Back")
    tap("Phone only")
    tap("Continue")
    tap("AirQ Sample", scroll=True)
    tap("Triple", scroll=True)
    screen("04-rule")
    tap("Save")
    find("Review access")
    screen("05-access")
    # Authorise ONLY the disposable UI package on this empty emulator.
    component = app + "/dev.airq.Alerts"
    shell("cmd", "notification", "allow_listener", component)
    find("Connected", tries=8)
    tap("Continue")
    find("Visual preview")
    screen("06-test")
    # Probe the button itself. Compose can expose a separate, enabled text child.
    tap("I felt it", probe_disabled=True)
    find("Ready to test", scroll=True)
    tap("Test")
    find("Phone pulse requested", scroll=True)
    # Exercise the confirmation UI in simulation. No felt hardware result is implied.
    tap("I felt it")
    find("Alerts active")
    screen("07-day")
    tap("Settings")
    tap("Night", scroll=True)
    screen("08-settings")
    tap("Back")
    screen("09-night")
    tap("Quiet hours")
    tap("22:30 – 07:00")
    tap("Sat")
    tap("Sun")
    screen("10-schedule")
    tap("Save schedule", scroll=True)
    find("Weekdays")
    tap("Use schedule")
    tap("Back")
    find("Alerts active")
    checks()
    tap("Local counts", scroll=True)
    counts(0, 0)
    emit(1, "normal")
    counts(1, 0)
    emit(1, "update")
    emit(2, "ongoing")
    emit(3, "silent")
    emit(4, "call")
    counts(1, 0)
    home_from_checks()
    tap("Pause")
    tap("30 minutes")
    emit(5, "normal")
    checks()
    counts(1, 1)
    home_from_checks()
    tap("Resume")
    find("Alerts active")
    tap("Settings")
    tap("Google Health")
    screen("11-sync")
    tap("5 minutes")
    emit(6, "normal")
    checks()
    counts(1, 2)
    home_from_checks()
    tap("End break")
    find("Alerts active")
    checks()
    counts(1, 2)
    emit(7, "normal")
    counts(2, 2)
    screen("12-checks")
    emit(8, "clear")
    home_from_checks()
    shell("wm", "density", 540)
    find("Alerts active")
    screen("13-night-compact")
    tap("Settings")
    tap("Day", scroll=True)
    tap("Back")
    screen("14-day-compact")
    shell("settings", "put", "system", "font_scale", "1.6")
    find("AirQ")
    screen("15-large-text")
    shell("settings", "put", "system", "font_scale", "1.0")
    shell("wm", "density", 420)
    shell("cmd", "notification", "disallow_listener", component)
    find("Access needed", tries=8)
    screen("16-access-revoked")
    shell("am", "force-stop", app)
    launch()
    find("AirQ Sample")
    find("Access needed")
    print("PASS restart, persisted rules and revoked listener", flush=True)


try:
    run()
except Exception:
    try:
        screen("failure")
    except Exception:
        pass
    errors = shell("logcat", "-b", "crash", "-d", "-t", "80")
    for line in errors.splitlines():
        if "at dev.airq." in line:
            print(line[line.index("at dev.airq."):][:160])
        for name in re.findall(r"\b(?:java|android|kotlin)\.[.a-zA-Z0-9]+(?:Error|Exception)\b", line):
            print("Emulator exception class", name)
    raise
