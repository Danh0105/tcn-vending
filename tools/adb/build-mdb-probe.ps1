[CmdletBinding()]
param([string]$NdkRoot = $env:ANDROID_NDK_HOME)

$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
if (-not $NdkRoot) {
    $installed = Join-Path $env:LOCALAPPDATA 'Android/Sdk/ndk/23.2.8568313'
    $NdkRoot = if (Test-Path -LiteralPath $installed) { $installed }
        else { Join-Path $repo 'build/ndk/android-ndk-r23c' }
}
$clang = Join-Path $NdkRoot 'toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe'
if (-not (Test-Path -LiteralPath $clang)) { throw "Install Android NDK r23c or set NdkRoot." }
$output = Join-Path $repo 'build/tcn-mdb-probe'
& $clang '--target=armv7a-linux-androideabi17' '-std=c11' '-O2' '-Wall' '-Wextra' '-Werror' '-fPIE' '-pie' `
    '-DTCN_UART_AUDIT_LIBRARY' (Join-Path $repo 'apps/android-vending/src/main/c/mdb_probe.c') `
    (Join-Path $repo 'apps/android-diagnostic/src/main/c/uart_audit.c') '-o' $output
if ($LASTEXITCODE -ne 0) { throw 'Could not build native MDB discovery helper.' }
Write-Output $output
