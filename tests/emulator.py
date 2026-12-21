"""Run only on the fresh, English Android 15 emulator in CI. No server or account is used."""
import os
from pathlib import Path
import re
import struct
import subprocess
import sys
import time
from xml.etree import ElementTree

APP = "local.torsher.touch"
ACTIVITY = APP + "/app.torsher.androidtv.MainActivity"
REPORTS = Path("app/build/reports/emulator")


def adb(*args):
    return subprocess.check_output(["adb", *args], timeout=30, text=True).strip()


def shell(*args):
    return adb("shell", *args)


def capture(name, *, landscape=False):
    png = subprocess.check_output(["adb", "exec-out", "screencap", "-p"], timeout=15)
    (REPORTS / f"{name}.png").write_bytes(png)
    width, height = struct.unpack(">II", png[16:24])
    print(f"{name}: {width}x{height}", flush=True)
    if name != "failure" and (width > height) != landscape:
        raise RuntimeError(f"Unexpected screen orientation for {name}")


def form(*, landscape=False, error=False):
    tree, field, texts = ElementTree.Element("empty"), None, []
    for _ in range(8):
        if "dumped" not in shell("uiautomator", "dump", "/sdcard/window.xml").lower():
            continue
        xml = shell("cat", "/sdcard/window.xml")
        tree = ElementTree.fromstring(xml)
        nodes = [node for node in tree.iter("node") if node.get("package") == APP]
        field = next((node for node in nodes if node.get("class") == "android.widget.EditText"), None)
        texts = [node.get("text", "") for node in nodes]
        rotated = tree.get("rotation") in ("1", "3")
        if field is not None and rotated == landscape and "Connect" in texts:
            if not error or any("like 192.168.1.10" in text for text in texts):
                return field
        time.sleep(0.5)
    print("Display rotation:", tree.get("rotation"), "field:", field is not None, "labels:", texts)
    raise RuntimeError(f"Form not ready (landscape={landscape}, validation={error})")


def launch():
    shell("am", "start", "-W", "-n", ACTIVITY)


def check(apk):
    if os.environ.get("GITHUB_ACTIONS") != "true" or shell("getprop", "ro.kernel.qemu") != "1":
        raise RuntimeError("Run on a disposable GitHub Actions emulator only")
    if "package:" + APP in shell("pm", "list", "packages", APP).splitlines():
        raise RuntimeError("Expected a fresh AVD")
    REPORTS.mkdir(parents=True, exist_ok=True)
    adb("install", apk)
    shell("wm", "user-rotation", "lock", "0")
    shell("input", "keyevent", "KEYCODE_WAKEUP")
    shell("wm", "dismiss-keyguard")
    launch()
    form()
    capture("phone")
    # Check rotation before opening the IME so it cannot cover the form.
    shell("wm", "user-rotation", "lock", "1")
    form(landscape=True)
    capture("phone-landscape", landscape=True)
    shell("wm", "size", "1600x2560")
    shell("wm", "density", "240")
    time.sleep(1)
    # A display reconfiguration can clear the phone's user rotation lock.
    shell("wm", "user-rotation", "lock", "1")
    form(landscape=True)
    capture("tablet-landscape", landscape=True)
    shell("wm", "user-rotation", "lock", "0")
    form()
    capture("tablet-portrait")
    shell("wm", "size", "reset")
    shell("wm", "density", "reset")
    time.sleep(1)
    field = form()
    left, top, right, bottom = map(int, re.findall(r"\d+", field.attrib["bounds"]))
    shell("input", "tap", str((left + right) // 2), str((top + bottom) // 2))
    shell("input", "text", "bad%saddress")
    shell("input", "keyevent", "KEYCODE_ENTER")
    form(error=True)
    capture("validation")
    shell("input", "keyevent", "KEYCODE_HOME")
    launch()
    form()
    if APP in adb("logcat", "-d", "-b", "crash"):
        raise RuntimeError("App crash in emulator log")


if __name__ == "__main__":
    try:
        check(sys.argv[1])
    except Exception:
        if REPORTS.exists():
            capture("failure")
        raise
