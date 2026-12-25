using Avalonia;
using Avalonia.Controls.ApplicationLifetimes;
using Avalonia.Markup.Xaml;
using Avalonia.Threading;
using System;

namespace GlyphixDesktopCompanion
{
    public partial class App : Application
    {
        public override void Initialize()
        {
            AvaloniaXamlLoader.Load(this);
        }

        public override void OnFrameworkInitializationCompleted()
        {
            if (ApplicationLifetime is IClassicDesktopStyleApplicationLifetime desktop)
            {
                var window = new MainWindow();
                desktop.MainWindow = window;
                if (Program.SmokeTest)
                {
                    window.Opened += (_, _) =>
                    {
                        var timer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(650) };
                        timer.Tick += (_, _) =>
                        {
                            timer.Stop();
                            Console.WriteLine("GLYPHIX_MACOS_SMOKE_OK: real Avalonia window opened; audio, LAN, RGB and settings disabled");
                            desktop.Shutdown(0);
                        };
                        timer.Start();
                    };
                }
            }

            base.OnFrameworkInitializationCompleted();
        }
    }
}
