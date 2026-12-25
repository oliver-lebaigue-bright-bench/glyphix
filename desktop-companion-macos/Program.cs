using System;
using Avalonia;

namespace GlyphixDesktopCompanion
{
    internal static class Program
    {
        internal static bool SmokeTest { get; private set; }

        [STAThread]
        public static void Main(string[] args)
        {
            // Explicit QA mode; normal users run the unchanged companion.
            SmokeTest = args.Length == 1 && args[0] == "--smoke-test";
            BuildAvaloniaApp().StartWithClassicDesktopLifetime(SmokeTest ? Array.Empty<string>() : args);
        }

        public static AppBuilder BuildAvaloniaApp() =>
            AppBuilder.Configure<App>()
                .UsePlatformDetect()
                .WithInterFont()
                .LogToTrace();
    }
}
