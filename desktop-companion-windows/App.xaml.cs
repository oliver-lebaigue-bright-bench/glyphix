using System.Windows;
using System.Linq;
using System.Threading;
using System.IO;
using System.Windows.Media.Imaging;

namespace GlyphixDesktopCompanion
{
    public partial class App : System.Windows.Application
    {
        protected override void OnStartup(System.Windows.StartupEventArgs e)
        {
            if (e.Args.Length == 1 && e.Args[0] == "--projectm-smoke-test")
            {
                try
                {
                    using var renderer = new ProjectMPreview();
                    var first = renderer.RenderAsync(new byte[ProjectMPreview.PcmBytes], CancellationToken.None).GetAwaiter().GetResult();
                    var second = renderer.RenderAsync(new byte[ProjectMPreview.PcmBytes], CancellationToken.None).GetAwaiter().GetResult();
                    if (first.Max() == 0 || first.Max() > 80 || second.Max() > 80 || first.Zip(second, (a,b) => Math.Abs(a-b)).Max() > 10)
                        throw new InvalidOperationException("Unsafe or empty projectM preview.");
                    using var stream = new MemoryStream(ProjectMPreview.EncodeBmp(second), writable: false);
                    var bitmap = new BitmapImage(); bitmap.BeginInit(); bitmap.CacheOption = BitmapCacheOption.OnLoad; bitmap.StreamSource = stream; bitmap.EndInit(); bitmap.Freeze();
                    if (bitmap.PixelWidth != ProjectMPreview.Width || bitmap.PixelHeight != ProjectMPreview.Height)
                        throw new InvalidOperationException("Invalid projectM preview dimensions.");
                    var mailbox = new ProjectMPcmMailbox(); var hop = Enumerable.Repeat((byte)1, ProjectMPreview.PcmBytes).ToArray();
                    mailbox.Publish(hop); if (mailbox.Snapshot().Any(b => b != 0)) throw new InvalidOperationException("PCM retained without opt-in.");
                    mailbox.Enable(); mailbox.Publish(hop); if (!mailbox.Snapshot().SequenceEqual(hop)) throw new InvalidOperationException("PCM mailbox lost the opted-in frame.");
                    mailbox.Clear(); if (mailbox.Snapshot().Any(b => b != 0)) throw new InvalidOperationException("PCM retained after stop.");
                    Console.WriteLine("GLYPHIX_PROJECTM_SMOKE_OK: native renderer, image decoder, brightness and contrast bounds, PCM opt-in and stop verified with silence");
                    Shutdown(0);
                }
                catch (Exception ex) { Console.Error.WriteLine("GLYPHIX_PROJECTM_SMOKE_FAILED: " + ex.GetType().Name); Shutdown(1); }
                return;
            }
            base.OnStartup(e);
            MainWindow = new MainWindow();
            MainWindow.Show();
        }
    }
}
