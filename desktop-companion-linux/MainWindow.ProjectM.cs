// SPDX-License-Identifier: MIT
using System;
using System.Threading;
using System.Threading.Tasks;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Interactivity;
using Avalonia.Media;

namespace GlyphixDesktopCompanion;
public partial class MainWindow
{
    private Window? _projectMWindow;
    private readonly ProjectMPcmMailbox _projectMPcm = new();
        private void ProjectM_Click(object? sender, RoutedEventArgs e)
        {
            if (_projectMWindow != null) { _projectMWindow.Activate(); return; }
            var dialog = new Window { Title = "Glyphix Worlds · projectM", Width = 450, Height = 540, CanResize = false,
                WindowStartupLocation = WindowStartupLocation.CenterOwner };
            var panel = new StackPanel { Margin = new Thickness(20), Spacing = 8 };
            var info = new TextBlock { Text = "Explore a local MilkDrop-style visual scene rendered by projectM. Reduced motion is the default. Live movement requires an existing Desktop Only capture and your explicit choice. No audio is sent to the network. Visual effects may still cause discomfort; stop if needed.", TextWrapping = TextWrapping.Wrap };
            var image = new Image { Width = ProjectMPreview.Width, Height = ProjectMPreview.Height, Stretch = Stretch.Uniform };
            var status = new TextBlock { Text = ProjectMPreview.IsAvailable ? "Paused · render a still or opt into live movement." : "This build does not include the optional projectM renderer. See the Linux projectM build instructions.", TextWrapping = TextWrapping.Wrap };
            var still = new Button { Content = "Render still (reduced motion)", IsEnabled = ProjectMPreview.IsAvailable };
            var live = new Button { Content = "Start gentle live preview", IsEnabled = ProjectMPreview.IsAvailable };
            var stop = new Button { Content = "Stop / clear", IsEnabled = false };
            panel.Children.Add(info);
            panel.Children.Add(new Border { Background = Brushes.Black, Width = 322, Height = 182, Child = image });
            panel.Children.Add(status); panel.Children.Add(still); panel.Children.Add(live); panel.Children.Add(stop);
            dialog.Content = new ScrollViewer { Content = panel }; _projectMWindow = dialog;
            ProjectMPreview? renderer = null;
            CancellationTokenSource? active = null;
            bool liveCapture = false;
            void SetImage(Avalonia.Media.Imaging.Bitmap? next)
            {
                var old = image.Source as IDisposable;
                image.Source = next; old?.Dispose();
            }
            void StopPreview(bool clear = true)
            {
                var previous = active; active = null;
                previous?.Cancel();
                if (liveCapture && _syncMode == SyncMode.DesktopOnly) _audioEngine.OnPcmChunkReady = null;
                liveCapture = false; _projectMPcm.Clear();
                renderer?.Dispose(); renderer = null;
                if (clear) SetImage(null);
                still.IsEnabled = live.IsEnabled = ProjectMPreview.IsAvailable;
                stop.IsEnabled = false; status.Text = "Paused · no audio or visual process active.";
            }
            async Task StartPreview(bool animate)
            {
                if (active != null || !ProjectMPreview.IsAvailable) return;
                if (animate && (!_isStreaming || _syncMode != SyncMode.DesktopOnly))
                { status.Text = "Start Desktop Only capture first, then choose live preview."; return; }
                StopPreview();
                var session = new CancellationTokenSource(); active = session;
                still.IsEnabled = live.IsEnabled = false; stop.IsEnabled = true;
                try
                {
                    renderer = new ProjectMPreview();
                    if (animate)
                    {
                        liveCapture = true; _projectMPcm.Enable();
                        _audioEngine.OnPcmChunkReady = _projectMPcm.Publish;
                    }
                    status.Text = animate ? "Live · embedded preview at up to two dim frames per second." : "Rendering a silent still…";
                    do
                    {
                        if (animate && (!_isStreaming || _syncMode != SyncMode.DesktopOnly)) break;
                        var pcm = animate ? _projectMPcm.Snapshot() : new byte[ProjectMPreview.PcmBytes];
                        byte[] frame;
                        try { frame = await renderer.RenderAsync(pcm, session.Token); }
                        finally { Array.Clear(pcm); }
                        if (session.IsCancellationRequested || active != session) break;
                        using var stream = new System.IO.MemoryStream(ProjectMPreview.EncodeBmp(frame), writable: false);
                        SetImage(new Avalonia.Media.Imaging.Bitmap(stream));
                        if (!animate) break;
                        await Task.Delay(TimeSpan.FromMilliseconds(500), session.Token);
                    } while (!session.IsCancellationRequested);
                    if (active == session)
                    {
                        StopPreview(clear: animate);
                        if (!animate) status.Text = "Reduced motion · still image, no audio capture or active visual process.";
                    }
                }
                catch (Exception)
                {
                    if (active == session)
                    {
                        StopPreview();
                        status.Text = "Unable to render projectM. Check that the bundled libraries and graphics driver are available.";
                    }
                }
                finally { session.Dispose(); }
            }
            still.Click += async (_, _) => await StartPreview(false);
            live.Click += async (_, _) => await StartPreview(true);
            stop.Click += (_, _) => StopPreview();
            dialog.Deactivated += (_, _) => { if (liveCapture) StopPreview(); };
            dialog.Closed += (_, _) => { StopPreview(); _projectMWindow = null; };
            dialog.Show(this);
        }

}
