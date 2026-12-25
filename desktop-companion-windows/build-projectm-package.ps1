# Build a development package with real, replaceable projectM DLLs. Never publish or sign it.
[CmdletBinding()]
param([string]$OutputDirectory = (Join-Path $PSScriptRoot 'dist/glyphix-2-preview-win-x64'))
$ErrorActionPreference='Stop'
if (Test-Path -LiteralPath $OutputDirectory) { throw 'Choose a new, empty output directory to avoid mixing unrelated files.' }
New-Item -ItemType Directory -Path $OutputDirectory | Out-Null
$project = Join-Path $PSScriptRoot 'GlyphixDesktopCompanion.csproj'
$env:DOTNET_CLI_TELEMETRY_OPTOUT='1'; $env:DOTNET_GENERATE_ASPNET_CERTIFICATE='false'
dotnet publish $project -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -p:Version=2.0.0 '-p:InformationalVersion=2.0.0-dev' -o $OutputDirectory
if ($LASTEXITCODE -ne 0) { throw 'Windows companion build failed.' }
& (Join-Path $PSScriptRoot '../desktop-companion-shared/ProjectM/build-windows.ps1') -OutputDirectory (Join-Path $OutputDirectory 'projectm')
$zip="$OutputDirectory.zip"
if(Test-Path -LiteralPath $zip){throw 'ZIP already exists. Choose a new output directory.'}
Compress-Archive -Path (Join-Path $OutputDirectory '*') -DestinationPath $zip
Get-FileHash -LiteralPath $zip -Algorithm SHA256
Write-Host "Development package created: $zip. Extract all files together; renderer DLLs remain replaceable."
