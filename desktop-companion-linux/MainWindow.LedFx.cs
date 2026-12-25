using System;
using System.Threading;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Interactivity;
using Avalonia.Media;
using Avalonia.Threading;
using Glyphix.LedFx;

namespace GlyphixDesktopCompanion;

public partial class MainWindow
{
    private void StopLedFx()
    {
        _ledFx?.RequestStop();
        _ledFxWindow?.Close();
    }

    private void LedFx_Click(object? sender, RoutedEventArgs e)
    {
        if (_ledFxWindow != null) { _ledFxWindow.Activate(); return; }
        var dialog = new Window { Title = "LedFx ambient · local only", Width = 500, Height = 470,
            WindowStartupLocation = WindowStartupLocation.CenterOwner };
        var panel = new StackPanel { Margin = new Thickness(20), Spacing = 8 };
        var port = new TextBox { Text = "8888" };
        var virtualId = new TextBox { Watermark = "Dedicated virtual ID from LedFx" };
        var consent = new CheckBox { Content = "I control this dedicated virtual and everyone nearby agrees." };
        var start = new Button { Content = "Start 2-minute ambient session", IsEnabled = false };
        var stop = new Button { Content = "Stop and disconnect" };
        var status = new TextBlock { Text = "Not connected", TextWrapping = TextWrapping.Wrap };
        panel.Children.Add(new TextBlock { Text = "LedFx must already be running on this computer (2.1.4 or 2.2.1). Start Desktop Only capture first. Configure one active black Single Color virtual with modulation off, no streaming, and both virtual and effect brightness at most 20%.", TextWrapping = TextWrapping.Wrap });
        panel.Children.Add(new TextBlock { Text = "Only a dim, slow, timed visual overlay will be sent; no audio or account details leave Glyphix. This is not a guarantee of flash safety. Stop may cancel other timed overlays on your selected virtual.", TextWrapping = TextWrapping.Wrap });
        panel.Children.Add(new TextBlock { Text = "Local port (127.0.0.1)" }); panel.Children.Add(port);
        panel.Children.Add(new TextBlock { Text = "Virtual ID (one target, no autodiscovery)" }); panel.Children.Add(virtualId);
        panel.Children.Add(consent); panel.Children.Add(start); panel.Children.Add(stop); panel.Children.Add(status);
        dialog.Content = new ScrollViewer { Content = panel };
        _ledFxWindow = dialog;
        LedFxAmbientSession? owned = null;
        var timer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(250) };
        timer.Tick += (_, _) =>
        {
            var session = _ledFx;
            if (session != null) status.Text = session.Status;
            if (!_isStreaming || _syncMode != SyncMode.DesktopOnly) { session?.RequestStop(); start.IsEnabled = false; }
            else start.IsEnabled = session == null && consent.IsChecked == true;
        };
        start.Click += (_, _) =>
        {
            if (!_isStreaming || _syncMode != SyncMode.DesktopOnly || consent.IsChecked != true || _ledFx != null) return;
            if (!int.TryParse(port.Text, out int number)) { status.Text = "Enter a numeric local port."; return; }
            try
            {
                owned = new LedFxAmbientSession(number, (virtualId.Text ?? "").Trim());
                _ledFx = owned;
                start.IsEnabled = false; port.IsEnabled = false; virtualId.IsEnabled = false; consent.IsEnabled = false;
                status.Text = "Connecting to LedFx locally…";
            }
            catch (ArgumentException) { status.Text = "Check the port and virtual ID. Only a numeric local port and one simple ID are permitted."; }
        };
        consent.IsCheckedChanged += (_, _) => { start.IsEnabled = consent.IsChecked == true && _ledFx == null && _isStreaming && _syncMode == SyncMode.DesktopOnly; };
        stop.Click += (_, _) => { owned?.RequestStop(); status.Text = "Stopping any outstanding timed overlay…"; };
        dialog.Closed += async (_, _) =>
        {
            timer.Stop(); _ledFxWindow = null;
            if (owned != null)
            {
                owned.RequestStop();
                try { await owned.DisposeAsync(); }
                finally { Interlocked.CompareExchange(ref _ledFx, null, owned); }
            }
        };
        timer.Start(); dialog.Show(this);
    }
}
