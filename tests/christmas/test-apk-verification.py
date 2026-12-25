import importlib.util
from pathlib import Path
import unittest

root = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("apk_check", root / "tools/verify-christmas-apk.py")
gate = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gate)
CERT = "ab" * 32
B = """package: name='com.glyphix.app' versionCode='12' versionName='1.0.0'
minSdkVersion:'26'
targetSdkVersion:'36'
launchable-activity: name='com.glyphix.app.ui.MainActivity'
native-code: 'arm64-v8a' 'armeabi-v7a' 'x86' 'x86_64'
"""
S = "Number of signers: 1\nVerified using v2 scheme (APK Signature Scheme v2): true\nV2 Signer: certificate SHA-256 digest: " + CERT
N = gate.NOTICE_ASSETS | {"AndroidManifest.xml", "classes.dex"}

class TestGate(unittest.TestCase):
    def assert_rejected(self, badging=B, signing=S, names=N, expected=CERT):
        self.assertTrue(gate.evaluate(badging, signing, names, expected)[0])

    def test_accept_exact(self):
        self.assertEqual(gate.evaluate(B, S, N, CERT)[0], [])

    def test_rc_debug_wrong_package_and_sdk(self):
        for old, new in (("1.0.0", "1.0.0-rc.2.debug"), ("com.glyphix.app", "com.glyphix.tv"),
                         ("versionCode='12'", "versionCode='10'"), ("targetSdkVersion:'36'", "targetSdkVersion:'34'"),
                         ("'arm64-v8a'", "")):
            self.assert_rejected(B.replace(old, new))
        self.assert_rejected(B + "application-debuggable\n")

    def test_cert_and_signature(self):
        self.assert_rejected(signing=S.replace(CERT, gate.KNOWN_DEBUG), expected=gate.KNOWN_DEBUG)
        self.assert_rejected(signing=S+"\nV2 Signer: certificate DN: CN=Android Debug")
        self.assert_rejected(signing=S+"\nV2 Signer: certificate DN: CN=Glyphix QA ONLY")
        self.assert_rejected(expected="ff"*32)
        self.assert_rejected(signing=S.replace("Number of signers: 1", "Number of signers: 2"))
        self.assert_rejected(signing=S.replace(": true", ": false"))

    def test_archive(self):
        self.assert_rejected(names=N - {"classes.dex"})
        self.assert_rejected(names=N - {"assets/Core-LICENSE.txt"})

    def test_fingerprint(self):
        self.assertEqual(gate.fingerprint(":".join(["AB"]*32)), CERT)
        with self.assertRaises(ValueError):
            gate.fingerprint("not-a-fingerprint")

if __name__ == "__main__":
    unittest.main()
