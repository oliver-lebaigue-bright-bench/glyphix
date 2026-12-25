# Build the owner-reviewed Windows source with the .NET 8 SDK. Not code signing.
[CmdletBinding()]
param([string]$OutputDirectory = (Join-Path $PSScriptRoot "release"),
      [string]$InformationalVersion = "1.0.0+267e4c9.local-safety")
$ErrorActionPreference = 'Stop'
$env:DOTNET_GENERATE_ASPNET_CERTIFICATE = 'false'
$env:DOTNET_CLI_TELEMETRY_OPTOUT = '1'
$project = Join-Path $PSScriptRoot "GlyphixDesktopCompanion.csproj"
$tests = Join-Path $PSScriptRoot "../tests/desktop-windows/DesktopWindowsTests.csproj"
dotnet run --project $tests --configuration Release
if ($LASTEXITCODE -ne 0) { throw "Loopback tests failed" }
dotnet publish $project --configuration Release --runtime win-x64 --self-contained true `
    -p:EnableWindowsTargeting=true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true `
    -p:EnableCompressionInSingleFile=true -p:PublishTrimmed=false -p:DebugType=None -p:DebugSymbols=false -p:Version=1.0.0 `
    -p:AssemblyVersion=1.0.0.0 -p:FileVersion=1.0.0.0 -p:IncludeSourceRevisionInInformationalVersion=false "-p:InformationalVersion=$InformationalVersion" -o $OutputDirectory
if ($LASTEXITCODE -ne 0) { throw "Windows publish failed" }
$exe = Join-Path $OutputDirectory "GlyphixDesktopCompanion.exe"
$release = Join-Path $OutputDirectory "glyphix-dc-windows-v1.0.0.exe"
if (!(Test-Path -LiteralPath $exe -PathType Leaf)) { throw "Missing companion EXE" }
Move-Item -LiteralPath $exe -Destination $release -Force
Get-FileHash -LiteralPath $release -Algorithm SHA256
Write-Host "Built unsigned Windows executable. Perform native Windows startup/hardware checks and owner signing before public release."
