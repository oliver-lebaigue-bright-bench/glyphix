"""Install/launch and exercise first-run terms on an isolated CI emulator."""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

serial = ""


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
    adb("shell", "rm", "-f", path)
    adb("shell", "uiautomator", "dump", path)
    return ET.fromstring(adb("shell", "cat", path))


def eventually(predicate, description):
    until = time.monotonic() + 70
    while time.monotonic() < until:
        try:
            value = predicate()
            if value is not None and value is not False:
                return value
        except (subprocess.SubprocessError, ET.ParseError):
            pass
        time.sleep(1)
    raise AssertionError(description)


def normalized(value):
    return " ".join((value or "").split()).casefold()


def bounds(node):
    return tuple(map(int, re.findall(r"-?\d+", node["bounds"] if isinstance(node, dict)
                                      else node.attrib["bounds"])))


def node_matches(node, label):
    wanted = normalized(label)
    return any(wanted in normalized(node.get(key)) for key in ("text", "content-desc"))


def control(tree, label):
    parents = {child: node for node in tree.iter() for child in node}
    # Compose exposes merged semantics on the row, or a Text child beneath it.
    # Return the specific visible label for passive text; never tap a whole screen.
    for node in tree.iter("node"):
        if not node_matches(node, label):
            continue
        if label == title:
            return node
        candidate = node
        while candidate.tag == "node":
            if candidate.get("clickable") == "true" or candidate.get("checkable") == "true":
                return candidate
            if label == agree and candidate.get("enabled") == "false":
                return candidate
            if candidate not in parents:
                break
            candidate = parents[candidate]
    return None


def scroll_terms(tree):
    regions = []
    for node in tree.iter("node"):
        if node.get("scrollable") == "true" and node.get("package") == package:
            x1, y1, x2, y2 = bounds(node)
            if x2 > x1 and y2 > y1 + 100:
                regions.append((x1, y1, x2, y2))
    if regions:
        x1, y1, x2, y2 = max(regions, key=lambda r: (r[2]-r[0])*(r[3]-r[1]))
    else:
        heading, button = control(tree, title), control(tree, agree)
        if heading is None or button is None:
            raise AssertionError("Term viewport controls unavailable")
        x1, _, x2, _ = bounds(button)
        y1 = bounds(heading)[3]
        y2 = bounds(button)[1]
    h = y2-y1
    assert h > 100, "Terms scroll viewport is too small"
    x = (x1+x2)//2
    adb("shell", "input", "swipe", str(x), str(y1+int(h*.84)),
        str(x), str(y1+int(h*.17)), "650")
    time.sleep(.6)


def diagnose_terms(tree):
    # Only the disposable, offline first-run screen: omit arbitrary text and ids.
    approved = (title, agree, decline, *labels)
    for node in tree.iter("node"):
        if node.get("package") != package:
            continue
        known = [label for label in approved if node_matches(node, label)]
        if known or node.get("scrollable") == "true" or node.get("checkable") == "true":
            print("Terms node:", known or ["unlabelled"], node.get("class"),
                  node.get("bounds"), "enabled=" + str(node.get("enabled")),
                  "checked=" + str(node.get("checked")),
                  "scrollable=" + str(node.get("scrollable")), flush=True)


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


def main():
    global serial
    serial, apk = sys.argv[1:]
    assert re.fullmatch(r"emulator-\d+", serial)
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
    for i, label in enumerate(labels):
        for _ in range(20):
            tree = snapshot()
            item = control(tree, label)
            if item is not None:
                assert item.get("checkable") == "true", "Consent row lacks checkbox semantics"
                assert item.get("checked") == "false", "Consent already selected"
                tap(item)
                eventually(lambda: ((selected := visible(label)) is not None
                                    and selected.get("checked") == "true"),
                           f"Checkbox {i+1} did not select")
                break
            scroll_terms(tree)
        else:
            diagnose_terms(tree)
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


if __name__ == "__main__":
    main()
