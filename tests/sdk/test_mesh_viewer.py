import base64
import os
import subprocess
import threading
import time
import unittest
from unittest.mock import patch

from glyphix_sdk import (
    LocalSession, Scope, ValidationError, PermissionDenied, MeshTransportError,
)
from glyphix_sdk.mesh import _clock_sample, _local_host

ZERO = (0.0,) * 8
JAVA = os.environ.get("GLYPHIX_SDK_JAVA")
CLASSES = os.environ.get("GLYPHIX_SDK_CLASSES")
KEYSTORE = os.environ.get("GLYPHIX_SDK_KEYSTORE")


class ViewerBounds(unittest.TestCase):
    def test_scopes(self):
        for scopes in ((), (Scope.FRAME_READ,), (Scope.MESH_CONNECT,)):
            with LocalSession(allow=scopes) as sdk:
                with patch("glyphix_sdk.mesh.socket.socket") as sock:
                    with self.assertRaises(PermissionDenied):
                        sdk.connect_mesh("invalid")
                    sock.assert_not_called()

    def test_public_dns_invalid_host_no_socket(self):
        with LocalSession(allow=(Scope.MESH_CONNECT, Scope.FRAME_READ)) as sdk:
            for host in ("8.8.8.8", "localhost", "127.0.0.2", "0.0.0.0",
                         "224.1.1.1", "192.168.01.2", "10.0.0.255", "10.0.0.0",
                         "::1", "169.254.1.1", "172.15.0.1", "172.32.0.1",
                         "10.1.2.3\n", "10.1.2.300"):
                with patch("glyphix_sdk.mesh.socket.socket") as sock:
                    # No valid secret: parser must reject before any dial.
                    with self.assertRaises(ValidationError):
                        sdk.connect_mesh("GXP1|" + host + "|12345|" + "0"*64 + "|" + "A"*43)
                    sock.assert_not_called()
            for valid in ("127.0.0.1", "192.168.1.2", "10.1.2.3", "172.16.0.7", "172.31.0.8"):
                self.assertTrue(_local_host(valid))

    def test_invalid_invitation_bounded(self):
        with LocalSession(allow=(Scope.MESH_CONNECT, Scope.FRAME_READ)) as sdk:
            prefix = "GXP1|127.0.0.1|12345|" + "0"*64 + "|"
            for code in (None, b"x", "x"*181, prefix + "A"*42,
                         prefix + "*"*43, prefix + "A"*42 + "B",
                         prefix.replace("12345", "65536") + "A"*43,
                         prefix.replace("GXP1", "GXP2") + "A"*43):
                with patch("glyphix_sdk.mesh.socket.socket") as sock:
                    with self.assertRaises(ValidationError):
                        sdk.connect_mesh(code)
                    sock.assert_not_called()

    def test_clock_samples(self):
        self.assertEqual(_clock_sample(100, 50, 60, 120), (10, 55))
        self.assertIsNone(_clock_sample(100, 50, 61, 110))
        self.assertIsNone(_clock_sample(100, 60, 50, 120))
        self.assertIsNone(_clock_sample(100, 50, 60, 600_000))


@unittest.skipUnless(JAVA and CLASSES and KEYSTORE, "run tests/sdk/run.sh for Java TLS fixture")
class JavaTlsViewer(unittest.TestCase):
    def fixture(self, mode):
        proc = subprocess.Popen([JAVA, "-cp", CLASSES, "SdkMeshHost", KEYSTORE, mode],
                                stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        timer = threading.Timer(15, proc.kill)
        timer.daemon = True
        timer.start()
        self.addCleanup(timer.cancel)
        def finish():
            if proc.poll() is None:
                proc.kill()
            proc.communicate(timeout=3)
        self.addCleanup(finish)
        # Exact private code received via local pipe; never printed or used in
        # assertion messages. A watchdog bounds startup even if Java hangs.
        invite = proc.stdout.readline(182).decode("ascii").strip()
        if not invite.startswith("GXP1|") or not 1 <= len(invite) <= 180:
            self.fail("Java host did not produce private pairing code")
        return proc, invite

    def wait_preview(self, viewer):
        deadline = time.monotonic() + 1
        while time.monotonic() < deadline:
            value = viewer.preview()
            if value != ZERO:
                return value
            time.sleep(.005)
        self.fail("no due visual preview")

    def test_pin_before_token_calibration_replay_stale_stop(self):
        proc, invite = self.fixture("stream")
        with LocalSession(allow=(Scope.MESH_CONNECT, Scope.FRAME_READ)) as sdk:
            pieces = invite.split("|")
            wrong_pin = pieces.copy()
            wrong_pin[3] = ("1" if pieces[3][0] != "1" else "0") + pieces[3][1:]
            with self.assertRaisesRegex(MeshTransportError, "pin mismatch"):
                sdk.connect_mesh("|".join(wrong_pin))
            wrong_token = pieces.copy()
            actual = base64.urlsafe_b64decode(pieces[4] + "=")
            wrong_token[4] = base64.urlsafe_b64encode(bytes([actual[0] ^ 1]) + actual[1:]).decode().rstrip("=")
            with self.assertRaisesRegex(MeshTransportError, "pairing rejected"):
                sdk.connect_mesh("|".join(wrong_token))
            # The prior attempts did not consume the real token. Connect now
            # to the actual Java gate, complete clock exchange, receive frame.
            with sdk.connect_mesh(invite) as viewer:
                self.assertTrue(viewer.connected)
                self.assertTrue(viewer.receive_next())
                self.assertFalse(viewer.receive_next())  # duplicate sequence
                self.assertFalse(viewer.receive_next())  # too far in future
                bands = self.wait_preview(viewer)
                for actual_band, expected in zip(bands, (.12,.25,.40,.55,.70,.50,.32,.18)):
                    self.assertAlmostEqual(actual_band, expected, delta=1/65535)
                time.sleep(.35)
                self.assertEqual(viewer.preview(), ZERO)
                self.assertFalse(viewer.receive_next())  # STOP
                self.assertFalse(viewer.connected)
                self.assertEqual(viewer.preview(), ZERO)
            self.assertEqual(proc.wait(timeout=4), 0)

    def test_scope_revocation_closes_and_zeroes(self):
        proc, invite = self.fixture("revoke")
        with LocalSession(allow=(Scope.MESH_CONNECT, Scope.FRAME_READ)) as sdk:
            viewer = sdk.connect_mesh(invite)
            self.assertTrue(viewer.receive_next())
            self.wait_preview(viewer)
            sdk.revoke(Scope.FRAME_READ)
            self.assertFalse(viewer.connected)
            self.assertEqual(viewer.preview(), ZERO)
            with self.assertRaises(PermissionDenied):
                viewer.receive_next()
            self.assertEqual(proc.wait(timeout=4), 0)

    def test_unexpected_record_clears(self):
        proc, invite = self.fixture("malformed")
        with LocalSession(allow=(Scope.MESH_CONNECT, Scope.FRAME_READ)) as sdk:
            with sdk.connect_mesh(invite) as viewer:
                self.assertTrue(viewer.receive_next())
                with self.assertRaisesRegex(MeshTransportError, "unexpected local mesh record"):
                    viewer.receive_next()
                self.assertFalse(viewer.connected)
                self.assertEqual(viewer.preview(), ZERO)
            self.assertEqual(proc.wait(timeout=4), 0)

if __name__ == "__main__":
    unittest.main()
