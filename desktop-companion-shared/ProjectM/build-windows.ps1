# SPDX-License-Identifier: MIT
# Build official shared projectM/SDL2/GLEW from pinned source on a native x64 Windows build host.
[CmdletBinding()]
param([Parameter(Mandatory=$true)][string]$OutputDirectory)
$ErrorActionPreference='Stop'
if (!$IsWindows -or [System.Runtime.InteropServices.RuntimeInformation]::OSArchitecture -ne 'X64') { throw 'Use an x64 Windows build host with CMake and Visual Studio C++.' }
$here=$PSScriptRoot
$root=if($env:GLYPHIX_PROJECTM_BUILD_DIR){$env:GLYPHIX_PROJECTM_BUILD_DIR}else{Join-Path $here '../../.artifacts/projectm-windows/x64'}
New-Item -ItemType Directory -Force $root,$OutputDirectory | Out-Null
$root=(Resolve-Path -LiteralPath $root).Path; $out=(Resolve-Path -LiteralPath $OutputDirectory).Path
function Invoke-Checked([string]$Executable, [string[]]$Arguments) {
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Executable failed (exit $LASTEXITCODE)" }
}
function Get-Source([string]$Url,[string]$File,[string]$Sha,[string]$Folder) {
    $path=Join-Path $root $File; $dir=Join-Path $root $Folder
    if (!(Test-Path -LiteralPath $path -PathType Leaf)) {
        Invoke-WebRequest -Uri $Url -OutFile "$path.part"
        Move-Item -LiteralPath "$path.part" -Destination $path
    }
    if ((Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant() -ne $Sha) { throw "Pinned checksum mismatch: $File" }
    if (!(Test-Path -LiteralPath $dir -PathType Container)) { Invoke-Checked 'tar' @('-xzf',$path,'-C',$root) }
}
Get-Source 'https://github.com/projectM-visualizer/projectm/releases/download/v4.1.8/libprojectM-4.1.8.tar.gz' 'libprojectM-4.1.8.tar.gz' 'f72135e8b8e5fd807f908537255b41ac7ba4830309265e830cb756535487239e' 'libprojectM-4.1.8'
Get-Source 'https://github.com/libsdl-org/SDL/releases/download/release-2.32.10/SDL2-2.32.10.tar.gz' 'SDL2-2.32.10.tar.gz' '5f5993c530f084535c65a6879e9b26ad441169b3e25d789d83287040a9ca5165' 'SDL2-2.32.10'
Get-Source 'https://github.com/nigels-com/glew/releases/download/glew-2.2.0/glew-2.2.0.tgz' 'glew-2.2.0.tgz' 'd4fc82893cfb00109578d0a1a2337fb8ca335b3ceccf97b97e5cc7f08e4353e1' 'glew-2.2.0'
$prefix=Join-Path $root 'install'
$generator=if($env:GLYPHIX_CMAKE_GENERATOR){$env:GLYPHIX_CMAKE_GENERATOR}else{'Visual Studio 17 2022'}
$common=@('-G',$generator,'-A','x64',"-DCMAKE_INSTALL_PREFIX=$prefix",'-DCMAKE_INSTALL_LIBDIR=lib','-DCMAKE_POLICY_VERSION_MINIMUM=3.5')
function Build-Install([string]$Source,[string]$Name,[string[]]$Options) {
    $build=Join-Path $root $Name
    Invoke-Checked 'cmake' (@('-S',$Source,'-B',$build)+$common+$Options)
    Invoke-Checked 'cmake' @('--build',$build,'--config','Release','--parallel','2')
    Invoke-Checked 'cmake' @('--install',$build,'--config','Release')
}
Build-Install (Join-Path $root 'glew-2.2.0/build/cmake') 'glew-build' @('-DBUILD_SHARED_LIBS=ON','-DBUILD_UTILS=OFF')
Build-Install (Join-Path $root 'libprojectM-4.1.8') 'projectm-build' @("-DCMAKE_PREFIX_PATH=$prefix",'-DGLEW_USE_STATIC_LIBS=OFF','-DBUILD_SHARED_LIBS=ON','-DENABLE_SYSTEM_PROJECTM_EVAL=OFF','-DENABLE_PLAYLIST=OFF','-DENABLE_INSTALL=ON','-DBUILD_TESTING=OFF','-DENABLE_SDL_UI=OFF')
Build-Install (Join-Path $root 'SDL2-2.32.10') 'sdl-build' @('-DSDL_SHARED=ON','-DSDL_STATIC=OFF','-DSDL_TEST=OFF','-DSDL_TESTS=OFF','-DSDL_AUDIO=OFF','-DSDL_JOYSTICK=OFF','-DSDL_HAPTIC=OFF','-DSDL_HIDAPI=OFF','-DSDL_SENSOR=OFF')
$previewBuild=Join-Path $root 'preview-build'
Invoke-Checked 'cmake' (@('-S',$here,'-B',$previewBuild)+$common+@("-DCMAKE_PREFIX_PATH=$prefix"))
Invoke-Checked 'cmake' @('--build',$previewBuild,'--config','Release','--parallel','2')
Invoke-Checked 'cmake' @('--install',$previewBuild,'--config','Release','--prefix',$out)
$bin=Join-Path $prefix 'bin'; $pm=@(Get-ChildItem -LiteralPath $bin -File -Filter '*projectM*4*.dll')
if ($pm.Count -ne 1) { throw 'Expected one pinned native projectM DLL.' }
Copy-Item -LiteralPath $pm[0].FullName -Destination $out
foreach($name in @('SDL2.dll','glew32.dll')) { Copy-Item -LiteralPath (Join-Path $bin $name) -Destination $out }
$notices=Join-Path $out 'notices'; New-Item -ItemType Directory -Force $notices | Out-Null
Copy-Item -LiteralPath (Join-Path $root 'libprojectM-4.1.8/LICENSE.txt') -Destination (Join-Path $notices 'projectM-LICENSE.txt')
Copy-Item -LiteralPath (Join-Path $root 'libprojectM-4.1.8/AUTHORS.txt') -Destination (Join-Path $notices 'projectM-AUTHORS.txt')
Copy-Item -LiteralPath (Join-Path $root 'SDL2-2.32.10/LICENSE.txt') -Destination (Join-Path $notices 'SDL2-LICENSE.txt')
Copy-Item -LiteralPath (Join-Path $root 'glew-2.2.0/LICENSE.txt') -Destination (Join-Path $notices 'GLEW-LICENSE.txt')
foreach($name in @('libprojectM-4.1.8.tar.gz','SDL2-2.32.10.tar.gz','glew-2.2.0.tgz')) { Copy-Item -LiteralPath (Join-Path $root $name) -Destination $notices }
Copy-Item -LiteralPath (Join-Path $here 'THIRD-PARTY-NOTICES.txt') -Destination $notices
if (!(Test-Path -LiteralPath (Join-Path $out 'glyphix-projectm-preview.exe') -PathType Leaf)) { throw 'Renderer executable missing.' }
Write-Host "projectM x64 preview built at $out; native OpenGL 3.3 runtime verification still required."
