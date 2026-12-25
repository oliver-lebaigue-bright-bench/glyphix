import pathlib, xml.etree.ElementTree as ET
root=pathlib.Path(__file__).resolve().parents[2]
a='{http://schemas.android.com/apk/res/android}'
for m in ('app/src/main/AndroidManifest.xml','simpmusic-integration/src/main/AndroidManifest.xml'):
    manifest=ET.parse(root/m).getroot()
    app=manifest.find('application')
    activity=next(x for x in app.findall('activity') if x.get(a+'name')=='.ui.MainActivity')
    assert any(x.get(a+'name')=='android.app.shortcuts' and x.get(a+'resource')=='@xml/essentials_shortcuts' for x in activity.findall('meta-data'))
    service=next(x for x in app.findall('service') if x.get(a+'name')=='.service.EssentialsTileService')
    assert service.get(a+'permission')=='android.permission.BIND_QUICK_SETTINGS_TILE'
    widget=next(x for x in app.findall('receiver') if x.get(a+'name')=='.widget.EssentialsWidget')
    assert widget.get(a+'exported')=='false'
    assert not any('ACCESSIBILITY' in (x.get(a+'name') or '') for x in manifest.findall('uses-permission'))
shortcuts=ET.parse(root/'app/src/main/res/xml/essentials_shortcuts.xml').getroot()
assert {s.find('intent').get(a+'action') for s in shortcuts}=={'com.glyphix.app.OPEN_DEVICE','com.glyphix.app.OPEN_VISUALIZER','com.glyphix.app.OPEN_SETTINGS'}
assert all(s.find('intent').get(a+'targetClass')=='com.glyphix.app.ui.MainActivity' for s in shortcuts)
provider=ET.parse(root/'app/src/main/res/xml/essentials_widget_info.xml').getroot()
assert int(provider.get(a+'updatePeriodMillis')) >= 1800000
activity=(root/'app/src/main/java/com/glyphix/app/ui/MainActivity.kt').read_text()
assert activity.index('if (!TermsStore.hasAccepted(this))')<activity.index('routeEssentials(getIntent())')
assert activity.index('if (!startedAfterTerms || !TermsStore.hasAccepted(this))')<activity.index('if (routeEssentials(intent)) return')
print('Both Android variants: shortcuts, permission-bound tile, nonexported widget and terms-aware routes verified')
