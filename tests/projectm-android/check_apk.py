"""Inspect a native-enabled unsigned QA package without installing or signing."""
import hashlib
import pathlib
import subprocess
import tempfile
import zipfile

root = pathlib.Path(__file__).resolve().parents[2]
apks = sorted((root / "app/build/outputs/apk/debug").glob("*.apk"))
assert len(apks) == 1, f"Expected one debug APK, found {len(apks)}"
abis = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
names = ("libglyphix_projectm_preview.so", "libglyphix_projectm_4.so")
out = root / ".artifacts/projectm-android-tests"
out.mkdir(parents=True, exist_ok=True)
with zipfile.ZipFile(apks[0]) as apk, tempfile.TemporaryDirectory(dir=out) as folder:
    assert not apk.testzip(), "Corrupted APK entry"
    for abi in abis:
        for lib in names:
            target = pathlib.Path(folder) / lib
            target.write_bytes(apk.read(f"lib/{abi}/{lib}"))
            dynamic = subprocess.check_output(["readelf", "-d", str(target)], text=True)
            assert "[libglyphix_projectm_4.so]" in dynamic, f"Missing projectM link/soname in {abi}/{lib}"
        print(f"{abi}: JNI and LGPL shared library verified")
    for notice in ("LICENSE.txt", "AUTHORS.txt", "NOTICE.txt", "projectm-android.md"):
        assert apk.read(f"assets/projectm/{notice}"), f"Missing {notice}"
    archive_path = "assets/projectm/libprojectM-4.1.8.tar.gz.bin"
    assert archive_path in apk.namelist(), f"Missing byte-preserved source archive; actual projectM assets: {[n for n in apk.namelist() if n.startswith('assets/projectm/')]}"
    archive = apk.read(archive_path)
    assert hashlib.sha256(archive).hexdigest() == "f72135e8b8e5fd807f908537255b41ac7ba4830309265e830cb756535487239e"
    print("Source and notices verified in APK")
