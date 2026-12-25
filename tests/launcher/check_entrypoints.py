from pathlib import Path
from xml.etree import ElementTree as ET
root=Path(__file__).resolve().parents[2]
a='{http://schemas.android.com/apk/res/android}'
for m in ('app/src/main/AndroidManifest.xml','simpmusic-integration/src/main/AndroidManifest.xml'):
    manifest=ET.parse(root/m).getroot()
    application=manifest.find('application')
    home=next(x for x in application.findall('activity') if x.get(a+'name')=='.ui.launcher.GlyphixLauncherActivity')
    assert home.get(a+'exported')=='true'
    assert any({n.get(a+'name') for n in f.findall('category')} == {'android.intent.category.HOME','android.intent.category.DEFAULT'} and any(n.get(a+'name')=='android.intent.action.MAIN' for n in f.findall('action')) for f in home.findall('intent-filter'))
    assert home.get(a+'showWhenLocked') is None
    assert any(any(n.get(a+'name')=='android.intent.category.LAUNCHER' for n in f.findall('category')) and any(n.get(a+'name')=='android.intent.action.MAIN' for n in f.findall('action')) for f in manifest.find('queries').findall('intent'))
    assert not any(n.get(a+'name')=='android.permission.QUERY_ALL_PACKAGES' for n in manifest.findall('uses-permission'))
source=(root/'app/src/main/java/com/glyphix/app/ui/launcher/GlyphixLauncherActivity.kt').read_text()
assert 'TermsStore.hasAccepted(this)' in source
assert 'createRequestRoleIntent(RoleManager.ROLE_HOME)' in source
assert 'manager.createConfirmDeviceCredentialIntent' in source
assert 'queryIntentActivities(launchable, 0)' in source
assert 'getInstalledApplications' not in source
assert 'getInstalledPackages' not in source
assert 'pending = null' in source
assert 'if (!TermsStore.hasAccepted(this)) return' in source
print('Both Android manifests: optional HOME role, launcher-only query, no extra privileges; entrypoint guards verified')
