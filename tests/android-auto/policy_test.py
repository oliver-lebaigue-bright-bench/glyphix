"""Static source boundary checks; head-unit/device QA remains mandatory."""
from pathlib import Path
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[2]
a = '{http://schemas.android.com/apk/res/android}'
manifest = ET.parse(root/'simpmusic-integration/src/main/AndroidManifest.xml').getroot().find('application')
standalone = ET.parse(root/'app/src/main/AndroidManifest.xml').getroot().find('application')
meta = {m.get(a+'name'): m.get(a+'resource') for m in manifest.findall('meta-data')}
assert meta['com.google.android.gms.car.application'] == '@xml/automotive_app_desc'
assert not any(m.get(a+'name') == 'com.google.android.gms.car.application' for m in standalone.findall('meta-data'))
uses=ET.parse(root/'simpmusic-integration/src/main/res/xml/automotive_app_desc.xml').getroot().findall('uses')
assert [u.get('name') for u in uses] == ['media']
service = next(x for x in manifest.findall('service') if x.get(a+'name')=='com.maxrave.media3.service.SimpleMediaService')
assert service.get(a+'enabled')=='false' and service.get(a+'foregroundServiceType')=='mediaPlayback'
actions={x.get(a+'name') for x in service.findall('intent-filter/action')}
assert {'androidx.media3.session.MediaLibraryService','android.media.browse.MediaBrowserService'} <= actions
legacy = next(x for x in manifest.findall('service') if x.get(a+'name')=='com.maxrave.media3.carapp.SimpMusicCarAppService')
assert legacy.get(a+'enabled')=='false' and legacy.get(a+'exported')=='false' and legacy.find('intent-filter') is None
app=(root/'simpmusic-integration/src/main/kotlin/com/glyphix/app/music/GlyphixMusicApplication.kt').read_text()
assert 'setComponentEnabledSetting(legacyTemplate, PackageManager.COMPONENT_ENABLED_STATE_DISABLED' in app
assert '"com.maxrave.media3.carapp.SimpMusicCarAppService"' not in app[app.index('val names = listOf('):app.index('val legacyTemplate')]
prefs=(root/'simpmusic-integration/src/main/kotlin/com/glyphix/app/music/NativeMusicFeature.kt').read_text()
assert '"glyphix_music_engine_prefs"' in prefs and '"active_engine"' in prefs and 'MusicEngine.JUSPLAYER.name' in prefs
patch=(root/'simpmusic-integration/patches/android-auto.patch').read_text()
added='\n'.join(line[1:] for line in patch.splitlines() if line.startswith('+') and not line.startswith('+++'))
assert 'controller.uid == context.applicationInfo.uid ||' in added
assert 'controller.isTrusted &&' in added
assert '.getString("active_engine", "JUSPLAYER") == "SIMPMUSIC"' in added
assert 'MediaSession.ConnectionResult.reject()' in added
assert '.setIsBrowsable(true)' in added
assert 'controller.uid != context.applicationInfo.uid' in added
assert added.count('if (!canControl(browser))') >= 5
assert added.count('if (!canControl(controller))') >= 12
assert 'toLongOrNull()' in added
prepare=(root/'simpmusic-integration/prepare.py').read_text()
assert "'android-auto.patch'" in prepare and "'apply', '--check', str(auto_patch)" in prepare
print('Android Auto static checks passed: classic media only, terms-gated discovery, trusted external controllers, no custom car UI')
