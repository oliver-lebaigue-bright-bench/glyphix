"""Install/launch and exercise first-run terms on an isolated CI emulator."""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

serial, apk = sys.argv[1:]
assert re.fullmatch(r"emulator-\d+", serial)


def adb(*args):
    return subprocess.check_output(
        ["adb", "-s", serial, *args], text=True, timeout=30
    ).strip()


package = "com.glyphix.app"
title = "Use terms & safety"
agree = "Agree and continue"
decline = "Decline and exit"
labels = (
    "I have read and agree to the use terms above.",
    "I have read and understand the flashing-light and safety warning.",
)


def snapshot():
    path = "/data/local/tmp/glyphix-smoke.xml"
    adb("shell", "uiautomator", "dump", path)
    return ET.fromstring(adb("shell", "cat", path))


def eventually(predicate, description):
    until = time.monotonic() + 70
    while time.monotonic() < until:
        try:
            if value := predicate():
                return value
        except (subprocess.SubprocessError, ET.ParseError):
            pass
        time.sleep(1)
    raise AssertionError(description)


def control(tree, label):
    parents = {child: node for node in tree.iter() for child in node}
    for node in tree.iter("node"):
        if label not in (node.get("text"), node.get("content-desc")):
            continue
        while node in parents:
            if node.get("clickable") == "true" or node.get("checkable") == "true":
                break
            if node.get("enabled") == "false":
                break
            node = parents[node]
        return node
    return None


def visible(label):
    return control(snapshot(), label)


def tap(node):
    x, y, x2, y2 = map(int, re.findall(r"\d+", node.attrib["bounds"]))
    adb("shell", "input", "tap", str((x + x2) // 2), str((y + y2) // 2))


def resumed():
    return any(package in line and "MainActivity" in line for line in
               adb("shell", "dumpsys", "activity", "activities").splitlines()
               if "ResumedActivity" in line)


def main_visible():
    tree = snapshot()
    return (resumed() and control(tree, title) is None
            and any(node.get("package") == package for node in tree.iter("node")))


def launch():
    adb("shell", "am", "start", "-W", "-n", package + "/.ui.MainActivity")


def enabled(label, value):
    item = visible(label)
    return item is not None and (item.get("enabled") == "true") is value


assert adb("shell", "getprop", "ro.kernel.qemu") == "1"
assert "glyphix-ci" in adb("emu", "avd", "name").splitlines()
assert adb("shell", "id", "-u") == "0", "CI AOSP image must support adb root"
for executable in ("iptables", "ip6tables"):
    adb("shell", executable, "-I", "OUTPUT", "!", "-o", "lo", "-j", "DROP")
    assert "-A OUTPUT ! -o lo -j DROP" in adb("shell", executable, "-S", "OUTPUT")
assert "Success" in adb("install", apk)
launch()
eventually(lambda: visible(title) is not None, "No first-run terms displayed")
eventually(lambda: enabled(agree, False), "Agreement is not initially disabled")
assert "AudioCaptureService" not in adb("shell", "dumpsys", "activity", "services", package)
tap(eventually(lambda: visible(decline), "Decline unavailable"))
eventually(lambda: not resumed(), "Decline did not close the activity")
launch()
eventually(lambda: visible(title) is not None, "Decline incorrectly persisted as consent")
size = re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1]
w, h = map(int, size)
for i, label in enumerate(labels):
    for _ in range(10):
        item = visible(label)
        if item is not None:
            tap(item)
            break
        adb("shell", "input", "swipe", str(w // 2), str(h * 3 // 4),
            str(w // 2), str(h // 4), "450")
    else:
        raise AssertionError(f"Checkbox {i+1} not found")
    eventually(lambda: enabled(agree, i == 1), f"Agreement state incorrect after checkbox {i+1}")
tap(visible(agree))
eventually(main_visible, "Accept did not reach main activity")
adb("shell", "am", "force-stop", package)
launch()
time.sleep(3)
eventually(main_visible, "Acceptance did not persist")
assert "android.permission.RECORD_AUDIO: granted=true" not in adb("shell", "dumpsys", "package", package)
print("PASS: offline install, first-run terms, decline/relaunch, both checkbox gates, acceptance and persistence")
