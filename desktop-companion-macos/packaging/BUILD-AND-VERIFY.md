# Glyphix Desktop Companion macOS v1.0.0
Source: Christmas release candidate 267e4c9, plus macos-1.0.0-source.patch.
The patch applies to the actual desktop-companion-macos project. It excludes
NType/Rondana font resources, retains Inter and macOS system font alternatives,
locks legacy network endpoints to RFC1918 addresses, bounds PCM at 2-16384 even
bytes, pins the first sender address/port until session restart, disables
automatic LAN discovery, and adds a safe smoke mode. The transport remains
unencrypted/unauthenticated; trusted private LANs only.

## Build
Apply the patch inside an isolated copy of 267e4c9. Prerequisites .NET SDK
8.0.428, Xcode Swift compiler, arm64 Mac with macOS 14.2+.
All HOME, TMPDIR, DOTNET_CLI_HOME, NUGET_PACKAGES, XDG_CACHE_HOME and Swift
module cache paths should be on the T9. Use the existing cached packages if
available; otherwise restore the pinned packages from the official NuGet feed.

    cd desktop-companion-macos
    dotnet restore GlyphixDesktopCompanion.MacOS.csproj -r osx-arm64
    dotnet publish GlyphixDesktopCompanion.MacOS.csproj -c Release -r osx-arm64 --self-contained true --no-restore -p:PublishSingleFile=false -p:Version=1.0.0 -p:AssemblyVersion=1.0.0.0 -p:FileVersion=1.0.0.0 -p:UseSharedCompilation=false -m:2 -o <publish>
    SDK="$(xcrun --show-sdk-path)"
    swiftc -O -emit-library -target arm64-apple-macosx14.2 -sdk "$SDK" -Xlinker -install_name -Xlinker @rpath/libGlyphixMacAudio.dylib -framework Foundation -framework CoreAudio NativeAudio/glyphix_mac_audio_lib.swift -o <bundle>/Contents/MacOS/libGlyphixMacAudio.dylib
    swiftc -O -target arm64-apple-macosx14.2 -sdk "$SDK" -framework Foundation -framework CoreAudio NativeAudio/glyphix_mac_audio.swift -o <bundle>/Contents/MacOS/glyphix-mac-audio

Copy the complete self-contained publish folder into Contents/MacOS, not a
single-file extract-on-launch build. Copy patched Info.plist to Contents,
original app_icon.png to Contents/Resources and create an ICNS using sips
(16/32/128/256/512px plus @2x) and iconutil. Copy root LICENSE and dependency
license notices to Contents/Resources/ThirdPartyNotices. Inter font upstream
OFL: https://raw.githubusercontent.com/rsms/inter/master/LICENSE.txt.
Remove any proprietary NType/Rondana bundled resources; build excludes them.
Sign locally with codesign --force --deep --sign - --timestamp=none <bundle>;
verify codesign --verify --deep --strict <bundle>. This is ad-hoc signing, not
Developer ID/notarization. The latter is necessary for official distribution.

## Verify
The provided tests/LocalPcmTests.csproj + tests/Program.cs are offline synthetic
zero-only regression, expecting source/desktop-companion-macos beside tests.
Run dotnet run --project tests/LocalPcmTests.csproj with cache paths on T9.
The actual app can be exercised without touching user settings, audio capture,
network, hardware or RGB by starting <bundle>/Contents/MacOS/GlyphixDesktopCompanion
--smoke-test under a temporary HOME. Successful real window launch prints
GLYPHIX_MACOS_SMOKE_OK and exits.

Build the disk image with hdiutil create -volname 'Glyphix Desktop Companion
1.0.0' -srcfolder <dmg-root> -format UDZO glyphix-dc-macos-v1.0.0.dmg, including
an Applications symlink and INSTALL.txt. Verify hdiutil verify, mount read-only,
check CFBundleShortVersionString 1.0.0, arm64 executable and bundle codesign.
Physical audio / RGB devices, phone interoperability and notarization were not
tested. No actual music played or captured in this verification.

RGB never auto-connects at startup. Saved preferences are retained; explicit enable or scan is required in every session. Visible warnings identify flashing, unauthenticated/unencrypted raw LAN, trusted-network use and Stop/off controls.
