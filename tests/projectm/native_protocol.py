#!/usr/bin/env python3
"""Actual renderer protocol test. Input is zero and one non-musical impulse, not audio playback."""
import pathlib
import struct
import subprocess
import sys

renderer = pathlib.Path(sys.argv[1]).resolve(strict=True)
size = 320 * 180 * 3
impulse = struct.pack('<512h', *([0] * 255 + [30000] + [0] * 256))
result = subprocess.run([str(renderer)], input=bytes(1024) + impulse + bytes(1024), capture_output=True, timeout=30)
assert result.returncode == 0, f'Native renderer exited {result.returncode}: {result.stderr[:240]!r}'
assert len(result.stdout) == 3 * size, 'Renderer did not return 3 real RGB frames'
assert 0 < max(result.stdout) <= 80, 'Black output or excessive preview intensity'
for i in range(2):
    first, second = result.stdout[i * size:(i + 1) * size], result.stdout[(i + 1) * size:(i + 2) * size]
    assert max(abs(a - b) for a, b in zip(first, second)) <= 10, 'Temporal contrast limit exceeded'
assert result.stdout[:size] != result.stdout[size:2 * size], 'Native frames did not change'
result = subprocess.run([str(renderer)], input=bytes(1023), capture_output=True, timeout=15)
assert result.returncode == 12 and not result.stdout, 'Truncated input accepted'
print('Native projectM renderer passed bounded RGB frames, temporal limits and partial-input rejection.')
