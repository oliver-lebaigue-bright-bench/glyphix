import pathlib
import xml.etree.ElementTree as ET
root = pathlib.Path(__file__).resolve().parents[2]
a = '{http://schemas.android.com/apk/res/android}'
for path in ('app/src/main/AndroidManifest.xml', 'simpmusic-integration/src/main/AndroidManifest.xml'):
    app = ET.parse(root/path).getroot().find('application')
    act = next(x for x in app.findall('activity') if x.get(a+'name') == '.ui.assistant.GlyphixAssistantActivity')
    assert act.get(a+'exported') == 'true'
    assert len(act.findall('intent-filter')) == 1
    assert act.find('intent-filter/action').get(a+'name') == 'android.intent.action.ASSIST'
    assert act.find('intent-filter/category').get(a+'name') == 'android.intent.category.DEFAULT'
    assert act.get(a+'showWhenLocked') != 'true'
source = (root/'app/src/main/java/com/glyphix/app/ui/assistant/GlyphixAssistantActivity.kt').read_text()
assert 'TermsStore.hasAccepted(this) && phoneUnlocked()' in source
assert 'createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)' in source
assert 'discardIncomingIntent()' in source
assert 'EXTRA_ASSIST_CONTEXT' not in source
assert 'VoiceInteractionService' not in source
assert 'getIntent()' not in source
assert 'SpeechRecognizer' not in source
print('Both variants register ACTION_ASSIST, privacy gate and user-approved role selection verified')
