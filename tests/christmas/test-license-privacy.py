from pathlib import Path
import xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[2]
assert (root/'app/src/main/assets/LICENSE').read_text().startswith((root/'LICENSE').read_text().rstrip())
for name in ('Core-LICENSE.txt','JusPlayer-GPL-3.0.txt','SimpMusic-GPL-3.0.txt','PipePipe-GPL-3.0.txt','Third-Party-Notices.txt'):
    assert (root/'simpmusic-integration/licenses'/name).is_file()
ns='{http://schemas.android.com/apk/res/android}'
for file in ('app/src/main/AndroidManifest.xml','simpmusic-integration/src/main/AndroidManifest.xml'):
    app=ET.parse(root/file).getroot().find('application')
    flags={x.get(ns+'name'):x.get(ns+'value') for x in app.findall('meta-data')}
    assert flags['firebase_analytics_collection_deactivated']=='true'
    assert flags['google_analytics_adid_collection_enabled']=='false'
helper=(root/'app/src/main/java/com/glyphix/app/util/AnalyticsHelper.kt').read_text()
assert 'FirebaseAnalytics.getInstance' not in helper and 'firebaseAnalytics.' not in helper
screen=(root/'app/src/main/java/com/glyphix/app/ui/SecondaryScreens/LicenseScreen.kt').read_text()
assert 'R.string.license_restriction' not in screen and 'R.string.license_liability_cap' not in screen
print("MIT notice, integrated notices, optional analytics deactivation and license fallback checked")
