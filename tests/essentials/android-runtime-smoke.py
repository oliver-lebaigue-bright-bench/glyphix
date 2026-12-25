"""Extend the existing isolated emulator consent smoke with the device hub and shortcuts."""
import importlib.util
import pathlib
import sys
import time

root = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location('consent_smoke', root/'tests/christmas/android-runtime-smoke.py')
base = importlib.util.module_from_spec(spec)
spec.loader.exec_module(base)
base.main()

def text_visible(label):
    return any(base.node_matches(node, label) for node in base.snapshot().iter('node') if node.get('package') == base.package)

def launch(action):
    base.adb('shell', 'am', 'start', '-W', '-a', 'com.glyphix.app.' + action, '-n', base.package + '/.ui.MainActivity')

base.eventually(lambda: text_visible('YOUR DEVICE'), 'Device hub is not the default after accepting terms')
base.eventually(lambda: text_visible('Android 15'), 'The emulator Android version is not shown')
base.eventually(lambda: text_visible('Battery condition is reported by Android') or text_visible('Battery settings'), 'Battery controls missing')
launch('OPEN_SETTINGS')
base.eventually(lambda: text_visible('Glyphix Account'), 'Settings launcher shortcut did not navigate')
launch('OPEN_DEVICE')
base.eventually(lambda: text_visible('YOUR DEVICE'), 'Device launcher shortcut did not navigate')
# Confirm the visualizer shortcut is navigation only, not a sensor permission request.
launch('OPEN_VISUALIZER')
base.eventually(lambda: base.resumed() and not text_visible('YOUR DEVICE'), 'Visualizer shortcut did not navigate')
assert 'android.permission.RECORD_AUDIO: granted=true' not in base.adb('shell', 'dumpsys', 'package', base.package)
launch('OPEN_DEVICE')
base.eventually(lambda: text_visible('YOUR DEVICE'), 'Return to the hub failed')
print('PASS: default real-device hub, Android version, battery disclosure, shortcut navigation without microphone permission')

# Exercise the real optional activities without changing the emulator's default roles.
base.adb('shell', 'am', 'start', '-W', '-n', base.package + '/.ui.launcher.GlyphixLauncherActivity')
base.eventually(lambda: text_visible('Launcher preview') and text_visible('Search apps'), 'Optional home launcher preview did not open')
base.adb('shell', 'am', 'start', '-W', '-a', 'android.intent.action.ASSIST', '-n', base.package + '/.ui.assistant.GlyphixAssistantActivity')
base.eventually(lambda: text_visible('Glyphix Assistant') and text_visible('Type a command'), 'Assistant entrypoint did not open')
base.tap(base.eventually(lambda: base.visible('Battery'), 'Assistant battery command unavailable'))
base.eventually(lambda: text_visible('Battery:'), 'Assistant did not return Android battery reading')
assert 'android.permission.RECORD_AUDIO: granted=true' not in base.adb('shell', 'dumpsys', 'package', base.package)
launch('OPEN_DEVICE')
base.eventually(lambda: text_visible('YOUR DEVICE'), 'Returning from launcher/assistant failed')
print('PASS: optional home preview and assistant battery command without changing default roles or sensor access')
