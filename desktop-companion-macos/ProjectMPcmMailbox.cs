// SPDX-License-Identifier: MIT
using System.Diagnostics;

namespace GlyphixDesktopCompanion;

/// <summary>Retain at most one short, already-captured audio hop; never queue or write it to disk.</summary>
internal sealed class ProjectMPcmMailbox
{
    private readonly object _gate = new();
    private readonly byte[] _latest = new byte[ProjectMPreview.PcmBytes];
    private long _time;
    private bool _enabled;
    internal void Enable() { lock (_gate) { Array.Clear(_latest); _time = 0; _enabled = true; } }
    internal void Publish(byte[] chunk)
    {
        if (chunk is null || chunk.Length < _latest.Length || (chunk.Length & 1) != 0) return;
        lock (_gate)
        {
            if (!_enabled) return;
            Buffer.BlockCopy(chunk, chunk.Length - _latest.Length, _latest, 0, _latest.Length);
            _time = Stopwatch.GetTimestamp();
        }
    }
    internal byte[] Snapshot()
    {
        lock (_gate)
        {
            if (!_enabled || _time == 0 || Stopwatch.GetElapsedTime(_time) > TimeSpan.FromMilliseconds(500))
            { Array.Clear(_latest); _time = 0; return new byte[_latest.Length]; }
            return (byte[])_latest.Clone();
        }
    }
    internal void Clear() { lock (_gate) { _enabled = false; Array.Clear(_latest); _time = 0; } }
}
