// SPDX-License-Identifier: MIT
using System.Buffers.Binary;
using System.Diagnostics;
using System.IO;
using System.Threading;
using System.Threading.Tasks;
using Avalonia.Media.Imaging;

namespace GlyphixDesktopCompanion;

/// <summary>Local preview child process. The only input is one bounded PCM hop via a private pipe.</summary>
internal sealed class ProjectMPreview : IDisposable
{
    internal const int Width = 320, Height = 180, PcmBytes = 1024;
    private const int PixelBytes = Width * Height * 3;
    private readonly Process _process;
    private bool _disposed;
    internal static string Executable => Path.Combine(AppContext.BaseDirectory, "projectm", "glyphix-projectm-preview");
    internal static bool IsAvailable => OperatingSystem.IsMacOS() && File.Exists(Executable);

    internal ProjectMPreview()
    {
        if (!IsAvailable) throw new InvalidOperationException("projectM preview support is not bundled.");
        var info = new ProcessStartInfo(Executable)
        {
            UseShellExecute = false, CreateNoWindow = true,
            RedirectStandardInput = true, RedirectStandardOutput = true, RedirectStandardError = true,
            WorkingDirectory = Path.GetDirectoryName(Executable)!
        };
        _process = Process.Start(info) ?? throw new InvalidOperationException("projectM renderer could not start.");
        // Drain child diagnostics (never capture or log sample data, only process state).
        _process.ErrorDataReceived += (_, _) => { };
        _process.BeginErrorReadLine();
    }

    internal async Task<byte[]> RenderAsync(byte[] pcm, CancellationToken token)
    {
        ObjectDisposedException.ThrowIf(_disposed, this);
        if (pcm.Length != PcmBytes) throw new ArgumentException("PCM hop must be 512 signed 16-bit samples.", nameof(pcm));
        using var bound = CancellationTokenSource.CreateLinkedTokenSource(token);
        bound.CancelAfter(TimeSpan.FromSeconds(8));
        await _process.StandardInput.BaseStream.WriteAsync(pcm, bound.Token).ConfigureAwait(false);
        await _process.StandardInput.BaseStream.FlushAsync(bound.Token).ConfigureAwait(false);
        var rgb = new byte[PixelBytes];
        await _process.StandardOutput.BaseStream.ReadExactlyAsync(rgb, bound.Token).ConfigureAwait(false);
        return rgb;
    }

    // GL gives bottom-up RGB. Encode an in-memory 24-bit BMP, no file or external image library.
    internal static Bitmap Decode(byte[] rgb)
    {
        if (rgb.Length != PixelBytes) throw new InvalidDataException("Invalid projectM preview frame.");
        byte[] bmp = new byte[54 + PixelBytes];
        bmp[0] = (byte)'B'; bmp[1] = (byte)'M';
        BinaryPrimitives.WriteInt32LittleEndian(bmp.AsSpan(2), bmp.Length);
        BinaryPrimitives.WriteInt32LittleEndian(bmp.AsSpan(10), 54);
        BinaryPrimitives.WriteInt32LittleEndian(bmp.AsSpan(14), 40);
        BinaryPrimitives.WriteInt32LittleEndian(bmp.AsSpan(18), Width);
        BinaryPrimitives.WriteInt32LittleEndian(bmp.AsSpan(22), Height);
        BinaryPrimitives.WriteInt16LittleEndian(bmp.AsSpan(26), 1);
        BinaryPrimitives.WriteInt16LittleEndian(bmp.AsSpan(28), 24);
        BinaryPrimitives.WriteInt32LittleEndian(bmp.AsSpan(34), PixelBytes);
        for (int i = 0; i < PixelBytes; i += 3)
        {
            // Enforce the brightness boundary again at the actual UI ingress.
            bmp[54 + i] = Math.Min((byte)80, rgb[i + 2]);
            bmp[54 + i + 1] = Math.Min((byte)80, rgb[i + 1]);
            bmp[54 + i + 2] = Math.Min((byte)80, rgb[i]);
        }
        using var stream = new MemoryStream(bmp, writable: false);
        return new Bitmap(stream);
    }

    public void Dispose()
    {
        if (_disposed) return;
        _disposed = true;
        // Closing the child pipes means graceful EOF; stop any stuck native GPU work as well.
        try { _process.StandardInput.Close(); } catch { }
        try { if (!_process.HasExited) _process.Kill(entireProcessTree: true); } catch { }
        _process.Dispose();
    }
}
