"""Glyphix public local, visual-only SDK v1.

Supports explicit local pinned-TLS viewing, pure codecs and static previews.
No audio capture, hardware access, account credentials or software installation.
The binary codecs alone do not authenticate a peer.
"""
from __future__ import annotations

from bisect import bisect_right
from dataclasses import dataclass
from enum import Enum
import math
import re
import struct
from typing import Final

__version__: Final = "1.0.0"
API_VERSION: Final = 1
MAX_DURATION_MS: Final = 7_200_000
MAX_TRACKS: Final = 64
MAX_KEYFRAMES: Final = 10_000
MAX_TIMELINE_BYTES: Final = 160_000
MAX_TIMESTAMP: Final = (1 << 63) - 1
FRAME_BYTES: Final = 40
_ZONE = re.compile(r"[A-Za-z0-9_-]{1,48}", re.ASCII)
_FRAME = struct.Struct(">4sBBHqq8H")
_RECORD = struct.Struct(">BH")
_STUDIO_HEADER = struct.Struct(">4sqH")
_STUDIO_COUNT = struct.Struct(">I")
_STUDIO_KEY = struct.Struct(">qf")


class ValidationError(ValueError):
    """Invalid or unsupported visual data."""


class PermissionDenied(PermissionError):
    """An operation was not explicitly granted or the session is closed."""


class Scope(Enum):
    FRAME_READ = "mesh.frame.read"
    FRAME_CREATE = "mesh.frame.create"
    TIMELINE_READ = "studio.timeline.read"
    TIMELINE_CREATE = "studio.timeline.create"
    PREVIEW = "studio.timeline.preview"
    MESH_CONNECT = "mesh.local.connect"


def _int(value: int, minimum: int, maximum: int, name: str) -> int:
    if type(value) is not int or not minimum <= value <= maximum:
        raise ValidationError(f"{name} out of range")
    return value


def _f32(value: float) -> float:
    return struct.unpack(">f", struct.pack(">f", value))[0]


def _unit(value: float, name: str) -> float:
    # Validate range before conversion to avoid rounding an invalid value into it.
    if type(value) not in (int, float) or not 0 <= value <= 1:
        raise ValidationError(f"invalid {name}")
    return _f32(float(value))


def _bounded_list(values, maximum, name):
    # Only ordinary sized sequence types: no unbounded iterators or hidden I/O.
    if type(values) not in (list, tuple) or len(values) > maximum:
        raise ValidationError(f"invalid {name}")
    return tuple(values)


def _bytes(value: bytes, min_size: int, max_size: int, name: str) -> bytes:
    if type(value) is not bytes or not min_size <= len(value) <= max_size:
        raise ValidationError(f"invalid {name} length or type")
    return value


@dataclass(frozen=True)
class SpectrumFrame:
    """Eight normalized visual bands; not audio samples or hardware commands."""
    sequence: int
    presentation_micros: int
    bands: tuple[float, ...]

    def __post_init__(self):
        _int(self.sequence, 0, MAX_TIMESTAMP, "sequence")
        _int(self.presentation_micros, 0, MAX_TIMESTAMP, "presentation time")
        bands = _bounded_list(self.bands, 8, "bands")
        if len(bands) != 8:
            raise ValidationError("exactly eight visual bands required")
        object.__setattr__(self, "bands", tuple(_unit(v, "band") for v in bands))


@dataclass(frozen=True)
class Keyframe:
    at_ms: int
    intensity: float

    def __post_init__(self):
        _int(self.at_ms, 0, MAX_DURATION_MS, "keyframe time")
        object.__setattr__(self, "intensity", _unit(self.intensity, "intensity"))


@dataclass(frozen=True)
class Track:
    zone: str
    keyframes: tuple[Keyframe, ...]

    def __post_init__(self):
        if type(self.zone) is not str or len(self.zone) > 48 or not _ZONE.fullmatch(self.zone):
            raise ValidationError("invalid zone")
        keys = _bounded_list(self.keyframes, MAX_KEYFRAMES, "keyframes")
        if any(type(key) is not Keyframe for key in keys):
            raise ValidationError("expected Keyframe")
        keys = tuple(sorted(keys, key=lambda key: key.at_ms))
        if any(a.at_ms == b.at_ms for a, b in zip(keys, keys[1:])):
            raise ValidationError("duplicate keyframe time")
        object.__setattr__(self, "keyframes", keys)


@dataclass(frozen=True)
class Timeline:
    duration_ms: int
    tracks: tuple[Track, ...]

    def __post_init__(self):
        _int(self.duration_ms, 1, MAX_DURATION_MS, "duration")
        tracks = _bounded_list(self.tracks, MAX_TRACKS, "tracks")
        known = set()
        total = 0
        for track in tracks:
            if type(track) is not Track or track.zone in known:
                raise ValidationError("missing or duplicate track")
            known.add(track.zone)
            total += len(track.keyframes)
            if total > MAX_KEYFRAMES:
                raise ValidationError("too many keyframes")
            if track.keyframes and track.keyframes[-1].at_ms > self.duration_ms:
                raise ValidationError("keyframe after timeline end")
        object.__setattr__(self, "tracks", tracks)


def _quantize(value: float) -> int:
    # Java's SpectrumFrame uses Math.round(float * 65535). Match IEEE binary32
    # input and multiplication, then nearest integer with upward half ties.
    return math.floor(_f32(value * 65535.0) + 0.5)


def _encode_frame(frame: SpectrumFrame) -> bytes:
    if type(frame) is not SpectrumFrame:
        raise ValidationError("expected SpectrumFrame")
    return _FRAME.pack(b"GXM1", 1, 8, 0, frame.sequence,
                       frame.presentation_micros, *map(_quantize, frame.bands))


def _decode_frame(wire: bytes) -> SpectrumFrame:
    _bytes(wire, FRAME_BYTES, FRAME_BYTES, "frame")
    magic, version, count, reserved, sequence, timestamp, *bands = _FRAME.unpack(wire)
    if (magic, version, count, reserved) != (b"GXM1", 1, 8, 0):
        raise ValidationError("unsupported frame header")
    return SpectrumFrame(sequence, timestamp, tuple(v / 65535 for v in bands))


def _encode_timeline(timeline: Timeline) -> bytes:
    if type(timeline) is not Timeline:
        raise ValidationError("expected Timeline")
    result = bytearray(_STUDIO_HEADER.pack(b"GXT1", timeline.duration_ms, len(timeline.tracks)))
    for track in timeline.tracks:
        zone = track.zone.encode("ascii")
        result.extend(bytes([len(zone)]))
        result.extend(zone)
        result.extend(_STUDIO_COUNT.pack(len(track.keyframes)))
        for key in track.keyframes:
            result.extend(_STUDIO_KEY.pack(key.at_ms, key.intensity))
    if len(result) > MAX_TIMELINE_BYTES:
        raise ValidationError("timeline size exceeded")
    return bytes(result)


def _decode_timeline(wire: bytes) -> Timeline:
    _bytes(wire, _STUDIO_HEADER.size, MAX_TIMELINE_BYTES, "timeline")
    magic, duration, count = _STUDIO_HEADER.unpack_from(wire)
    if magic != b"GXT1":
        raise ValidationError("unsupported timeline version")
    _int(duration, 1, MAX_DURATION_MS, "duration")
    _int(count, 0, MAX_TRACKS, "track count")
    offset = _STUDIO_HEADER.size
    tracks = []
    total = 0
    for _ in range(count):
        if offset == len(wire):
            raise ValidationError("truncated track")
        name_size = wire[offset]
        offset += 1
        if not 1 <= name_size <= 48 or offset + name_size + _STUDIO_COUNT.size > len(wire):
            raise ValidationError("invalid track name size")
        try:
            zone = wire[offset:offset + name_size].decode("ascii")
        except UnicodeDecodeError as exc:
            raise ValidationError("invalid zone") from exc
        offset += name_size
        num_keys = _STUDIO_COUNT.unpack_from(wire, offset)[0]
        offset += _STUDIO_COUNT.size
        total += num_keys
        if total > MAX_KEYFRAMES or num_keys > (len(wire) - offset) // _STUDIO_KEY.size:
            raise ValidationError("invalid keyframe count")
        keys = []
        for _ in range(num_keys):
            time, intensity = _STUDIO_KEY.unpack_from(wire, offset)
            offset += _STUDIO_KEY.size
            keys.append(Keyframe(time, intensity))
        tracks.append(Track(zone, tuple(keys)))
    if offset != len(wire):
        raise ValidationError("trailing timeline data")
    return Timeline(duration, tuple(tracks))


def _preview(timeline: Timeline, at_ms: int) -> dict[str, float]:
    if type(timeline) is not Timeline:
        raise ValidationError("expected Timeline")
    # Negative/out-of-duration preview positions are intentionally silent.
    _int(at_ms, -MAX_TIMESTAMP - 1, MAX_TIMESTAMP, "preview time")
    values = {}
    for track in timeline.tracks:
        keys = track.keyframes
        value = 0.0
        if 0 <= at_ms < timeline.duration_ms and keys and at_ms >= keys[0].at_ms:
            index = bisect_right(keys, at_ms, key=lambda k: k.at_ms) - 1
            left = keys[index]
            value = left.intensity
            if index < len(keys) - 1:
                right = keys[index + 1]
                fraction = (at_ms - left.at_ms) / (right.at_ms - left.at_ms)
                value = _f32(left.intensity + _f32(right.intensity - left.intensity) * fraction)
        values[track.zone] = value
    return values


class LocalSession:
    """Revocable, deny-by-default capability session for local host integrations.

    Only grant scopes that the host's user explicitly allowed. Sessions are not
    sandboxed: this permission boundary is cooperative within the Python process.
    Grants permit SDK operations only, not OS entitlements. LAN connections
    require both MESH_CONNECT and FRAME_READ. No hardware permissions exist.
    Use one session from a single worker thread; it is not a security sandbox.
    """

    def __init__(self, *, allow: tuple[Scope, ...] = ()):
        scopes = _bounded_list(allow, len(Scope), "scope grant")
        if any(type(scope) is not Scope for scope in scopes) or len(set(scopes)) != len(scopes):
            raise ValidationError("invalid scope grant")
        self.__allowed = frozenset(scopes)
        self.__closed = False
        self.__viewers = set()

    @property
    def allowed(self) -> frozenset[Scope]:
        return self.__allowed if not self.__closed else frozenset()

    def _require(self, scope: Scope):
        if scope not in self.allowed:
            raise PermissionDenied(f"scope not granted: {scope.value}")

    def revoke(self, scope: Scope):
        if type(scope) is not Scope:
            raise ValidationError("invalid scope")
        self.__allowed -= {scope}
        if scope in (Scope.MESH_CONNECT, Scope.FRAME_READ):
            for viewer in tuple(self.__viewers):
                viewer.close()

    def close(self):
        self.__closed = True
        self.__allowed = frozenset()
        for viewer in tuple(self.__viewers):
            viewer.close()

    def __enter__(self):
        if self.__closed:
            raise PermissionDenied("session closed")
        return self

    def __exit__(self, *_):
        self.close()

    def _register_viewer(self, viewer):
        self._require(Scope.MESH_CONNECT)
        self._require(Scope.FRAME_READ)
        if len(self.__viewers) >= 8:
            raise PermissionDenied("maximum eight local viewers per session")
        self.__viewers.add(viewer)

    def _unregister_viewer(self, viewer):
        self.__viewers.discard(viewer)

    def connect_mesh(self, private_code: str) -> MeshViewer:
        """Connect to one explicitly user-approved LAN peer (blocking I/O)."""
        self._require(Scope.MESH_CONNECT)
        self._require(Scope.FRAME_READ)
        return MeshViewer(self, private_code)

    def encode_frame(self, frame: SpectrumFrame) -> bytes:
        self._require(Scope.FRAME_CREATE)
        return _encode_frame(frame)

    def decode_frame(self, wire: bytes) -> SpectrumFrame:
        self._require(Scope.FRAME_READ)
        return _decode_frame(wire)

    def encode_frame_record(self, frame: SpectrumFrame) -> bytes:
        self._require(Scope.FRAME_CREATE)
        return _RECORD.pack(1, FRAME_BYTES) + _encode_frame(frame)

    def decode_frame_record(self, wire: bytes) -> SpectrumFrame:
        self._require(Scope.FRAME_READ)
        _bytes(wire, _RECORD.size + FRAME_BYTES, _RECORD.size + FRAME_BYTES, "frame record")
        if _RECORD.unpack_from(wire) != (1, FRAME_BYTES):
            raise ValidationError("unsupported frame record")
        return _decode_frame(wire[_RECORD.size:])

    def encode_timeline(self, timeline: Timeline) -> bytes:
        self._require(Scope.TIMELINE_CREATE)
        return _encode_timeline(timeline)

    def decode_timeline(self, wire: bytes) -> Timeline:
        self._require(Scope.TIMELINE_READ)
        return _decode_timeline(wire)

    def preview(self, timeline: Timeline, at_ms: int) -> dict[str, float]:
        """Return normalized screen-preview values only, never hardware output."""
        self._require(Scope.PREVIEW)
        return _preview(timeline, at_ms)


from .mesh import MeshViewer, MeshTransportError

__all__ = [
    "API_VERSION", "FRAME_BYTES", "MAX_DURATION_MS", "MAX_KEYFRAMES",
    "MAX_TIMELINE_BYTES", "MAX_TRACKS", "Scope", "LocalSession",
    "ValidationError", "PermissionDenied", "SpectrumFrame", "Keyframe",
    "Track", "Timeline", "MeshViewer", "MeshTransportError",
]
