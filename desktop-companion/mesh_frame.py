"""Glyphix Live Mesh visual-only wire format. Not an authenticated transport."""
from __future__ import annotations
from dataclasses import dataclass
import math
import struct

_FRAME = struct.Struct('>4sBBHqq8H')
_MAX = (1 << 63) - 1

@dataclass(frozen=True)
class SpectrumFrame:
    sequence: int
    presentation_micros: int
    bands: tuple[float, ...]

    def __post_init__(self):
        if type(self.sequence) is not int or type(self.presentation_micros) is not int:
            raise ValueError('frame timestamps must be integers')
        if not (0 <= self.sequence <= _MAX and 0 <= self.presentation_micros <= _MAX):
            raise ValueError('frame timestamp out of range')
        bands = tuple(self.bands)
        if len(bands) != 8 or any(not math.isfinite(v) or not 0 <= v <= 1 for v in bands):
            raise ValueError('invalid visual bands')
        object.__setattr__(self, 'bands', bands)

    def encode(self) -> bytes:
        quantized = [math.floor(v * 65535 + 0.5) for v in self.bands]
        return _FRAME.pack(b'GXM1', 1, 8, 0, self.sequence, self.presentation_micros, *quantized)

    @classmethod
    def decode(cls, wire: bytes):
        if len(wire) != _FRAME.size:
            raise ValueError('wrong frame length')
        magic, version, count, reserved, sequence, presentation, *bands = _FRAME.unpack(wire)
        if (magic, version, count, reserved) != (b'GXM1', 1, 8, 0):
            raise ValueError('unsupported frame header')
        return cls(sequence, presentation, tuple(v / 65535 for v in bands))
