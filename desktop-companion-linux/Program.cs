using System;
using System.Linq;
using System.Threading;
using Avalonia;

namespace GlyphixDesktopCompanion
{
    internal static class Program
    {
        [STAThread]
        public static void Main(string[] args)
        {
            if (args.Length == 1 && args[0] == "--projectm-smoke-test")
            {
                // No desktop window, audio device, network, RGB or settings. Exercise the real packaged child and image decoder.
                try
                {
                    BuildAvaloniaApp().SetupWithoutStarting();
                    using var renderer = new ProjectMPreview();
                    var first = renderer.RenderAsync(new byte[ProjectMPreview.PcmBytes], CancellationToken.None).GetAwaiter().GetResult();
                    var second = renderer.RenderAsync(new byte[ProjectMPreview.PcmBytes], CancellationToken.None).GetAwaiter().GetResult();
                    if (first.Max() == 0 || first.Max() > 80 || second.Max() > 80 ||
                        first.Zip(second, (a, b) => Math.Abs(a - b)).Max() > 10)
                        throw new InvalidOperationException("Unsafe or empty projectM preview.");
                    using var stream = new System.IO.MemoryStream(ProjectMPreview.EncodeBmp(second), writable: false);
                    using var image = new Avalonia.Media.Imaging.Bitmap(stream);
                    if (image.PixelSize.Width != ProjectMPreview.Width || image.PixelSize.Height != ProjectMPreview.Height)
                        throw new InvalidOperationException("Invalid projectM preview dimensions.");
                    var mailbox = new ProjectMPcmMailbox();
                    var hop = Enumerable.Repeat((byte)1, ProjectMPreview.PcmBytes).ToArray();
                    mailbox.Publish(hop);
                    if (mailbox.Snapshot().Any(b => b != 0)) throw new InvalidOperationException("PCM was retained without opt-in.");
                    mailbox.Enable(); mailbox.Publish(hop);
                    if (!mailbox.Snapshot().SequenceEqual(hop)) throw new InvalidOperationException("PCM mailbox did not pass the opted-in frame.");
                    mailbox.Clear();
                    if (mailbox.Snapshot().Any(b => b != 0)) throw new InvalidOperationException("PCM was retained after stop.");
                    Console.WriteLine("GLYPHIX_PROJECTM_SMOKE_OK: native renderer, image decoder, brightness and contrast bounds, PCM opt-in and stop verified with silence");
                }
                catch (Exception ex) { Console.Error.WriteLine("GLYPHIX_PROJECTM_SMOKE_FAILED: " + ex.GetType().Name); Environment.ExitCode = 1; }
                return;
            }
            if (args.Length == 1 && (args[0] == "--version" || args[0] == "--help"))
            {
                var v = typeof(Program).Assembly.GetName().Version;
                Console.WriteLine($"Glyphix Desktop Companion {v?.Major}.{v?.Minor}.{v?.Build} (Linux)");
                return;
            }
            BuildAvaloniaApp().StartWithClassicDesktopLifetime(args);
        }

        public static AppBuilder BuildAvaloniaApp() =>
            AppBuilder.Configure<App>()
                .UsePlatformDetect()
                .WithInterFont()
                .LogToTrace();
    }
}
