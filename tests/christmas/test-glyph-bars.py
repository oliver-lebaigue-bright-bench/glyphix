"""Current first-party Nothing GDK only permits 6 Phone 4a and 4 Phone 4b channels."""
import json
from pathlib import Path

root=Path(__file__).resolve().parents[2]
count=0
for file in ('zones.config','app/src/main/assets/zones.config'):
    data=json.loads((root/file).read_text())
    for k,p in data.items():
        if isinstance(p,dict) and p.get('phone_model') in ('PHONE4A','PHONE4B'):
            want=6 if p['phone_model']=='PHONE4A' else 4
            assert len(p['zones'])==want,(file,k,len(p['zones']))
            assert 'red light' not in p.get('description','').lower(),(file,k)
            count+=1
src=(root/'app/src/main/java/com/glyphix/app/service/AudioCaptureService.java').read_text()
assert 'mSelectedDevice == DeviceProfile.DEVICE_NP4A || mSelectedDevice == DeviceProfile.DEVICE_NP4B' in src
assert 'return normalizeLegacyBarPresets(cached);' in src
assert 'normalizeLegacyBarPresets(readFully(is))' in src
print(f'{count} Glyph Bar presets and cached-config migration checks passed')
