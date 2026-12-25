"""Verify the Android runtime doesn't select the desktop-only Rhino interfaces."""
from pathlib import Path

root=Path(__file__).resolve().parents[2]
gradle=(root/"app/build-simpmusic.gradle").read_text()
rules=(root/"app/proguard-rules.pro").read_text()
assert "exclude group: 'org.mozilla', module: 'rhino-engine'" in gradle
assert "META-INF/services/javax.script.ScriptEngineFactory" in gradle
assert "-dontwarn java.beans.**" not in rules
for name in ("BeanDescriptor","BeanInfo","IntrospectionException","Introspector","PropertyDescriptor"):
    assert f"-dontwarn java.beans.{name}" in rules
prepared=root/".simpmusic-build"
source=prepared/"jusplayer-upstream/morideobfuscator/src/main/kotlin/moe/rukamori/archivetune/morideobfuscator/RhinoTransformExecutor.kt"
text=source.read_text()
assert "ClassShutter { false }" in text
assert "initSafeStandardObjects" in text
for path in [root/"app/src",root/"simpmusic-integration/src",prepared/"core",prepared/"jusplayer-upstream"]:
    for file in path.rglob("*"):
        if file.suffix not in (".kt",".java") or "build" in file.parts: continue
        data=file.read_text(errors="replace")
        for marker in ("import javax.script.","JavaToJSONConverters.BEAN","setJavaToJSONConverter("):
            assert marker not in data,(file,marker)
print("Android-only JS packaging and optional desktop-bridge use checks passed")
