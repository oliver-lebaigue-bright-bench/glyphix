# Runs only on a fresh disposable Windows QA runner. No UI clicks or capture.
[CmdletBinding()]
param([Parameter(Mandatory)][string]$QaDirectory)
$ErrorActionPreference = 'Stop'
if ($env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_OS -ne 'Windows' -or
    $env:GITHUB_REF -ne 'refs/heads/release-candidate-christmas') {
    throw 'Native smoke test is limited to the Christmas branch hosted Windows QA runner.'
}
$exe = Join-Path $QaDirectory 'glyphix-dc-windows-v1.0.0.exe'
$report = Join-Path $QaDirectory 'qa-report.txt'
function Record([string]$line) {
    $line | Tee-Object -FilePath $report -Append
}
$process = $null
$started = Get-Date
try {
    Record "Commit: $env:GITHUB_SHA"
    if (!(Test-Path -LiteralPath $exe -PathType Leaf)) { throw 'QA executable missing' }
    $version = [System.Diagnostics.FileVersionInfo]::GetVersionInfo($exe)
    if ($version.FileVersion -ne '1.0.0.0' -or
        $version.ProductVersion -ne ("1.0.0+qa." + $env:GITHUB_SHA.Substring(0,7))) {
        throw 'Incorrect executable version metadata'
    }
    # Verify the actual Windows PE, not the filename or extension.
    $stream = [System.IO.File]::OpenRead($exe)
    $reader = [System.IO.BinaryReader]::new($stream)
    try {
        if ($reader.ReadUInt16() -ne 0x5a4d) { throw 'Missing DOS MZ magic' }
        $stream.Position = 0x3c
        $pe = $reader.ReadUInt32()
        if ($pe -lt 64 -or [long]$pe + 24 + 152 -gt $stream.Length) { throw 'Invalid PE offset' }
        $stream.Position = $pe
        if ($reader.ReadUInt32() -ne 0x4550) { throw 'Missing PE signature' }
        if ($reader.ReadUInt16() -ne 0x8664) { throw 'Not an AMD64 PE' }
        $stream.Position = $pe + 20
        if ($reader.ReadUInt16() -lt 152) { throw 'Missing complete PE32+ optional header' }
        $optional = $pe + 24
        $stream.Position = $optional
        if ($reader.ReadUInt16() -ne 0x20b) { throw 'Not PE32+' }
        $stream.Position = $optional + 68
        if ($reader.ReadUInt16() -ne 2) { throw 'Not a Windows GUI executable' }
        $stream.Position = $optional + 108
        if ($reader.ReadUInt32() -lt 5) { throw 'Missing PE security-directory field' }
        $stream.Position = $optional + 112 + 8 * 4
        if ($reader.ReadUInt32() -ne 0 -or $reader.ReadUInt32() -ne 0) {
            throw 'Unexpected certificate data in explicitly unsigned QA build'
        }
    } finally { $reader.Dispose(); $stream.Dispose() }
    $signature = Get-AuthenticodeSignature -LiteralPath $exe
    if ($signature.Status -ne 'NotSigned') { throw "Expected unsigned QA artifact, got $($signature.Status)" }
    $sha = (Get-FileHash -LiteralPath $exe -Algorithm SHA256).Hash.ToLowerInvariant()
    "$sha  glyphix-dc-windows-v1.0.0.exe" | Set-Content -LiteralPath (Join-Path $QaDirectory 'sha256.txt')
    Record "Verified AMD64 Windows GUI PE32+, version $($version.FileVersion), unsigned, SHA-256 $sha"

    # Existing app preferences, especially OpenRGB, may enable startup behavior.
    # Refuse to launch if this disposable runner isn't fresh. Do not remove or
    # modify an existing profile, start a media device, or click any start action.
    $appData = [Environment]::GetFolderPath([Environment+SpecialFolder]::LocalApplicationData)
    if ([string]::IsNullOrWhiteSpace($appData)) { throw 'LocalApplicationData unavailable' }
    $settings = Join-Path $appData 'Glyphix/desktop-companion-settings.json'
    if (Test-Path -LiteralPath $settings) { throw 'QA runner is not fresh: Glyphix settings already exist' }
    if (Get-Process -Name 'OpenRGB' -ErrorAction SilentlyContinue) { throw 'OpenRGB already running; refusing test' }
    Record 'Fresh settings: verified absent. No OpenRGB process. Starting window only.'
    $process = Start-Process -FilePath $exe -WorkingDirectory $QaDirectory -PassThru
    try { [void]$process.WaitForInputIdle(15000) } catch { Record 'WaitForInputIdle unavailable; checking actual window directly.' }
    $deadline = (Get-Date).AddSeconds(45)
    do {
        $process.Refresh()
        if ($process.HasExited) { throw "App exited before window appeared (code $($process.ExitCode))" }
        if ($process.MainWindowHandle -ne [IntPtr]::Zero -and
            $process.MainWindowTitle -eq 'GLYPHIX // DESKTOP COMPANION' -and $process.Responding) { break }
        Start-Sleep -Milliseconds 250
    } while ((Get-Date) -lt $deadline)
    $process.Refresh()
    if ($process.HasExited -or $process.MainWindowHandle -eq [IntPtr]::Zero -or
        $process.MainWindowTitle -ne 'GLYPHIX // DESKTOP COMPANION' -or !$process.Responding) {
        throw 'Actual responsive WPF main window not observed; this runner may lack an interactive desktop'
    }
    Record "WPF main window observed and responding: $($process.MainWindowTitle)"
    Start-Sleep -Seconds 3
    $process.Refresh()
    if ($process.HasExited -or !$process.Responding) { throw 'App stopped responding during idle smoke test' }
    # Fresh defaults must not start sender, discovery listener or RGB connection.
    # Capture itself is never invoked; no input is synthesised and no media is played.
    $tcp = @(Get-NetTCPConnection -ErrorAction Stop | Where-Object OwningProcess -eq $process.Id)
    $udp = @(Get-NetUDPEndpoint -ErrorAction Stop | Where-Object OwningProcess -eq $process.Id)
    if ($tcp.Count -ne 0 -or $udp.Count -ne 0) { throw 'Unexpected socket in idle QA app' }
    if (Get-Process -Name 'OpenRGB' -ErrorAction SilentlyContinue) { throw 'Unexpected OpenRGB process after startup' }
    Record 'Idle process: no TCP/UDP endpoints observed; no OpenRGB process.'
    if (!$process.CloseMainWindow()) { throw 'Could not request graceful window close' }
    if (!$process.WaitForExit(15000)) { throw 'App did not exit after normal window close' }
    if ($process.ExitCode -ne 0) { throw "Unexpected exit code $($process.ExitCode)" }
    if (!(Test-Path -LiteralPath $settings -PathType Leaf)) { throw 'Expected normal-close settings file missing' }
    $saved = Get-Content -LiteralPath $settings -Raw | ConvertFrom-Json
    if ($saved.OpenRgbEnabled -ne $false -or $saved.Direction -ne 'PHONE_TO_PC') { throw 'Unexpected fresh idle settings on close' }
    Record 'PASS: native WPF startup, responsive idle, no app network endpoint, normal close and exit code 0.'
    Record 'No media capture/playback, physical RGB, phone pairing, hardware or signer verification attempted.'
} catch {
    Record "FAIL: $($_.Exception.Message)"
    # Only errors naming this application, from this trial; avoid unrelated event data.
    Get-WinEvent -FilterHashtable @{ LogName = 'Application'; StartTime = $started; Level = 2 } -ErrorAction SilentlyContinue |
        Where-Object { $_.Message -match 'GlyphixDesktopCompanion|glyphix-dc-windows-v1\.0\.0' } |
        Select-Object -First 4 |
        ForEach-Object { Record ("Application error: " + $_.Message) }
    throw
} finally {
    if ($null -ne $process) {
        $process.Refresh()
        if (!$process.HasExited) {
            try { [void]$process.CloseMainWindow() } catch {}
            if (!$process.WaitForExit(5000)) { $process.Kill(); $process.WaitForExit() }
        }
        $process.Dispose()
    }
}
