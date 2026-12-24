import math
import os
import random
import struct
import unittest

from glyphix_sdk import (
    API_VERSION, FRAME_BYTES, MAX_DURATION_MS, MAX_KEYFRAMES,
    MAX_TIMELINE_BYTES, MAX_TRACKS, LocalSession, Scope, ValidationError,
    PermissionDenied, SpectrumFrame, Keyframe, Track, Timeline,
)


def frame():
    return SpectrumFrame(12, 34000, (0, .1, .2, .3, .4, .5, .75, 1))


def show():
    return Timeline(3000, (Track("zone_1", (Keyframe(0, 0), Keyframe(1000, .5))),
                           Track("zone_2", (Keyframe(500, 1),))))


class Permissions(unittest.TestCase):
    def setUp(self):
        self.open = LocalSession(allow=tuple(Scope))
        self.wire = self.open.encode_frame(frame())
        self.rec = self.open.encode_frame_record(frame())
        self.timeline = self.open.encode_timeline(show())

    def tearDown(self):
        self.open.close()

    def test_api_version(self):
        self.assertEqual(API_VERSION, 1)

    def test_default_deny(self):
        with LocalSession() as sdk:
            for operation in (lambda: sdk.encode_frame(frame()),
                              lambda: sdk.decode_frame(self.wire),
                              lambda: sdk.encode_frame_record(frame()),
                              lambda: sdk.decode_frame_record(self.rec),
                              lambda: sdk.encode_timeline(show()),
                              lambda: sdk.decode_timeline(self.timeline),
                              lambda: sdk.preview(show(), 0)):
                with self.assertRaises(PermissionDenied):
                    operation()

    def test_minimal_scope(self):
        with LocalSession(allow=(Scope.FRAME_READ,)) as sdk:
            self.assertEqual(sdk.decode_frame(self.wire).sequence, 12)
            self.assertEqual(sdk.decode_frame_record(self.rec).sequence, 12)
            with self.assertRaises(PermissionDenied):
                sdk.encode_frame(frame())
            with self.assertRaises(PermissionDenied):
                sdk.decode_timeline(self.timeline)

    def test_revoke_scope_and_close(self):
        sdk = LocalSession(allow=(Scope.FRAME_READ, Scope.TIMELINE_READ))
        sdk.revoke(Scope.FRAME_READ)
        self.assertEqual(sdk.allowed, frozenset({Scope.TIMELINE_READ}))
        with self.assertRaises(PermissionDenied):
            sdk.decode_frame(self.wire)
        self.assertEqual(sdk.decode_timeline(self.timeline), show())
        sdk.close()
        sdk.close()
        self.assertFalse(sdk.allowed)
        with self.assertRaises(PermissionDenied):
            sdk.decode_timeline(self.timeline)
        with self.assertRaises(PermissionDenied):
            sdk.__enter__()

    def test_grant_validation(self):
        for scopes in (("mesh.frame.read",), (Scope.FRAME_READ, Scope.FRAME_READ),
                       (True,), None, (s for s in Scope)):
            with self.subTest(scopes=type(scopes)):
                with self.assertRaises(ValidationError):
                    LocalSession(allow=scopes)

    def test_context_revoked_on_exception(self):
        sdk = LocalSession(allow=(Scope.FRAME_READ,))
        with self.assertRaises(RuntimeError):
            with sdk:
                raise RuntimeError("test")
        with self.assertRaises(PermissionDenied):
            sdk.decode_frame(self.wire)


class Envelopes(unittest.TestCase):
    def setUp(self):
        self.sdk = LocalSession(allow=(Scope.FRAME_CREATE, Scope.FRAME_READ))
        self.data = self.sdk.encode_frame(frame())

    def tearDown(self):
        self.sdk.close()

    def test_roundtrip(self):
        self.assertEqual(len(self.data), FRAME_BYTES)
        self.assertEqual(self.data[:8], b"GXM1\x01\x08\x00\x00")
        decoded = self.sdk.decode_frame(self.data)
        self.assertEqual(decoded.sequence, 12)
        self.assertEqual(decoded.presentation_micros, 34000)
        self.assertEqual(self.sdk.encode_frame(decoded), self.data)
        for actual, expected in zip(decoded.bands, frame().bands):
            self.assertLessEqual(abs(actual - expected), 1 / 65535)

    def test_record(self):
        record = self.sdk.encode_frame_record(frame())
        self.assertEqual(record, b"\x01\x00\x28" + self.data)
        self.assertEqual(self.sdk.decode_frame(record[3:]), self.sdk.decode_frame_record(record))
        for bad in (record[:-1], record + b"x", b"\x02" + record[1:],
                    b"\x01\xff\xff" + record[3:]):
            with self.assertRaises(ValidationError):
                self.sdk.decode_frame_record(bad)

    def test_java_fixture(self):
        expected = os.environ.get("GLYPHIX_JAVA_FRAME_FIXTURE")
        if expected is None:
            self.skipTest("run tests/sdk/run.sh for Java fixture")
        self.assertEqual(self.data.hex(), expected)

    def test_bounded_and_invalid(self):
        for bad in (self.data[:i] for i in range(len(self.data))):
            with self.assertRaises(ValidationError):
                self.sdk.decode_frame(bad)
        for bad in (self.data + b"\x00", bytearray(self.data), "GXM1", b"x" * 100000):
            with self.assertRaises(ValidationError):
                self.sdk.decode_frame(bad)
        for offset in range(8):
            bad = bytearray(self.data)
            bad[offset] ^= 0x80
            with self.assertRaises(ValidationError):
                self.sdk.decode_frame(bytes(bad))
        for offset in (8, 16):
            bad = bytearray(self.data)
            bad[offset] = 0xff
            with self.assertRaises(ValidationError):
                self.sdk.decode_frame(bytes(bad))

    def test_model_rejects_bad_values(self):
        for value in (float("nan"), math.inf, -math.inf, -.0001, 1.01, True, "0.5"):
            with self.assertRaises(ValidationError):
                SpectrumFrame(0, 0, (value,) * 8)
        for seq, ts in ((-1, 0), (0, -1), (2**63, 0), (0, 2**63), (True, 1), (0, 2.5)):
            with self.assertRaises(ValidationError):
                SpectrumFrame(seq, ts, (0,) * 8)
        for bands in ((0,) * 7, (0,) * 9, (x for x in range(8))):
            with self.assertRaises(ValidationError):
                SpectrumFrame(0, 0, bands)

    def test_all_quantized_values_roundtrip(self):
        for value in range(65536):
            payload = struct.pack(">4sBBHqq8H", b"GXM1", 1, 8, 0, 0, 0, *([value] * 8))
            self.assertEqual(self.sdk.encode_frame(self.sdk.decode_frame(payload)), payload)

    def test_input_lists_immutable(self):
        bands = [0] * 8
        immutable_frame = SpectrumFrame(0, 0, bands)
        bands[0] = 1
        self.assertEqual(immutable_frame.bands[0], 0)


class Studio(unittest.TestCase):
    def setUp(self):
        self.sdk = LocalSession(allow=(Scope.TIMELINE_CREATE, Scope.TIMELINE_READ, Scope.PREVIEW))
        self.data = self.sdk.encode_timeline(show())

    def tearDown(self):
        self.sdk.close()

    def test_roundtrip_and_preview(self):
        self.assertEqual(self.sdk.decode_timeline(self.data), show())
        self.assertEqual(self.sdk.encode_timeline(self.sdk.decode_timeline(self.data)), self.data)
        self.assertEqual(self.sdk.preview(show(), -1), {"zone_1": 0, "zone_2": 0})
        self.assertEqual(self.sdk.preview(show(), 0), {"zone_1": 0, "zone_2": 0})
        self.assertEqual(self.sdk.preview(show(), 500), {"zone_1": .25, "zone_2": 1})
        self.assertEqual(self.sdk.preview(show(), 2000), {"zone_1": .5, "zone_2": 1})
        self.assertEqual(self.sdk.preview(show(), 3000), {"zone_1": 0, "zone_2": 0})

    def test_java_fixture(self):
        expected = os.environ.get("GLYPHIX_JAVA_STUDIO_FIXTURE")
        if expected is None:
            self.skipTest("run tests/sdk/run.sh for Java fixture")
        self.assertEqual(self.data.hex(), expected)

    def test_truncation_trailing_header(self):
        for i in range(len(self.data)):
            with self.assertRaises(ValidationError):
                self.sdk.decode_timeline(self.data[:i])
        for bad in (self.data + b"x", b"x" * (MAX_TIMELINE_BYTES + 1),
                    b"GXT2" + self.data[4:], b"GXT1" + b"\x00" * 10,
                    self.data[:12] + b"\xff\xff" + self.data[14:],
                    self.data[:14] + b"\xff" + self.data[15:],
                    self.data[:15] + b"\xff" + self.data[16:],
                    self.data[:21] + b"\xff" * 4 + self.data[25:]):
            with self.assertRaises(ValidationError):
                self.sdk.decode_timeline(bad)

    def test_invalid_keyframe_wire(self):
        # First track has 6-char name; first key begins at offset 25.
        for bad_value in (math.nan, math.inf, -1.0, 1.1):
            payload = self.data[:33] + struct.pack(">f", bad_value) + self.data[37:]
            with self.assertRaises(ValidationError):
                self.sdk.decode_timeline(payload)
        payload = self.data[:25] + struct.pack(">q", -1) + self.data[33:]
        with self.assertRaises(ValidationError):
            self.sdk.decode_timeline(payload)

    def test_model_bounds_and_conflicts(self):
        for zone in ("", "a" * 49, "../path", "space name", "é", "line\n", 42):
            with self.assertRaises(ValidationError):
                Track(zone, ())
        with self.assertRaises(ValidationError):
            Track("x", (Keyframe(1, .5), Keyframe(1, .3)))
        with self.assertRaises(ValidationError):
            Timeline(1, (Track("x", (Keyframe(2, 0),)),))
        with self.assertRaises(ValidationError):
            Timeline(1, (Track("x", ()), Track("x", ())))
        for duration in (0, -1, MAX_DURATION_MS + 1, True):
            with self.assertRaises(ValidationError):
                Timeline(duration, ())
        with self.assertRaises(ValidationError):
            Timeline(1, tuple(Track(f"z{i}", ()) for i in range(MAX_TRACKS + 1)))
        with self.assertRaises(ValidationError):
            Track("x", (Keyframe(0, 0),) * (MAX_KEYFRAMES + 1))
        keys = tuple(Keyframe(i, 0) for i in range(MAX_KEYFRAMES))
        with self.assertRaises(ValidationError):
            Timeline(MAX_DURATION_MS, (Track("x", keys), Track("y", (Keyframe(0, 0),))))

    def test_large_valid_timeline(self):
        keys = tuple(Keyframe(i, (i % 5) / 4) for i in range(MAX_KEYFRAMES))
        timeline = Timeline(MAX_DURATION_MS, (Track("x", keys),))
        data = self.sdk.encode_timeline(timeline)
        self.assertLessEqual(len(data), MAX_TIMELINE_BYTES)
        self.assertEqual(self.sdk.decode_timeline(data), timeline)

    def test_canonical_sort_and_copy(self):
        keys = [Keyframe(1000, 1), Keyframe(0, 0)]
        track = Track("zone", keys)
        keys.clear()
        tracks = [track]
        timeline = Timeline(1001, tracks)
        tracks.clear()
        self.assertEqual(timeline.tracks[0].keyframes[0].at_ms, 0)
        self.assertEqual(self.sdk.preview(timeline, 500)["zone"], .5)

    def test_random_invalid_data_raises_only_validation(self):
        rng = random.Random(123)
        # Prefix valid header to exercise nested parser paths.
        for _ in range(300):
            suffix = rng.randbytes(rng.randrange(100))
            data = self.data[:14] + suffix
            try:
                self.sdk.decode_timeline(data)
            except ValidationError:
                continue
            self.fail("unexpected accepted random timeline")

if __name__ == "__main__":
    unittest.main()
