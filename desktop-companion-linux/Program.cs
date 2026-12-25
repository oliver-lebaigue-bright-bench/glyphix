using System;
using Avalonia;

namespace GlyphixDesktopCompanion
{
    internal static class Program
    {
        [STAThread]
        public static void Main(string[] args)
        {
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
