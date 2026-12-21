[CmdletBinding()]
param(
    [string]$SdkRoot = $(if ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT }
        elseif ($env:ANDROID_HOME) { $env:ANDROID_HOME }
        else { Join-Path $env:LOCALAPPDATA 'Android/Sdk' }),
    [string]$BuildToolsVersion = '36.0.0',
    [string]$Platform = 'android-36',
    [string]$NdkRoot = $env:ANDROID_NDK_HOME,
    [switch]$EmulatorX86
)

$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$sdkTools = Join-Path $SdkRoot "build-tools/$BuildToolsVersion"
$androidJar = Join-Path $SdkRoot "platforms/$Platform/android.jar"
$module = Join-Path $PSScriptRoot 'src/main'
$out = Join-Path $repoRoot 'build/android-diagnostic'
$sdkJar = Join-Path $repoRoot 'build/tcn-protocol.jar'
$debugKey = Join-Path $PSScriptRoot 'diagnostic-debug.jks'
$alias = 'tcn-diagnostic-debug'
$abi = if ($EmulatorX86) { 'x86' } else { 'armeabi-v7a' }
$nativeTarget = if ($EmulatorX86) { 'i686-linux-android17' } else { 'armv7a-linux-androideabi17' }
$apkName = if ($EmulatorX86) { 'tcn-diagnostic-api17-x86-debug.apk' } else { 'tcn-diagnostic-debug.apk' }
if (-not $NdkRoot) {
    $installedNdk = Join-Path $SdkRoot 'ndk/23.2.8568313'
    $NdkRoot = if (Test-Path -LiteralPath $installedNdk) { $installedNdk }
        else { Join-Path $repoRoot 'build/ndk/android-ndk-r23c' }
}
$clang = Join-Path $NdkRoot 'toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe'

function Invoke-BuildTool {
    param([string]$Executable, [string[]]$Arguments)
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Executable exited with code $LASTEXITCODE" }
}

foreach ($tool in 'aapt2.exe','d8.bat','zipalign.exe','apksigner.bat') {
    if (-not (Test-Path -LiteralPath (Join-Path $sdkTools $tool))) {
        throw "Missing Android SDK build tool: $tool in $sdkTools"
    }
}
if (-not (Test-Path -LiteralPath $androidJar)) { throw "Missing platform JAR: $androidJar" }
if (-not (Test-Path -LiteralPath $clang)) { throw "Install Android NDK r23c or pass -NdkRoot. Missing: $clang" }
if (-not (Test-Path -LiteralPath $debugKey)) {
    Invoke-BuildTool 'keytool' @('-genkeypair','-keystore',$debugKey,'-storetype','JKS',
        '-storepass','android','-keypass','android','-alias',$alias,'-keyalg','RSA','-keysize','2048',
        '-validity','10000','-dname','CN=TCN Diagnostic Debug,O=TCN Vending')
}

& (Join-Path $repoRoot 'tools/build.ps1')
New-Item -ItemType Directory -Force $out | Out-Null
$work = Join-Path $out ([Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory $work | Out-Null
Push-Location $work
try {
    New-Item -ItemType Directory 'generated','classes' | Out-Null
    $nativeFlags = @("--target=$nativeTarget",'-std=c11','-O2','-Wall','-Wextra','-Werror')
    Invoke-BuildTool $clang ($nativeFlags + @('-fPIC','-shared','-Wl,-soname,libtcn_serial.so',
        '-Wl,--no-undefined',"$module/c/serial_jni.c",'-llog','-o','libtcn_serial.so'))
    Invoke-BuildTool $clang ($nativeFlags + @('-fPIE','-pie',"$module/c/uart_audit.c",'-o','tcn-uart-audit'))
    Invoke-BuildTool (Join-Path $sdkTools 'aapt2.exe') @('compile','--dir',"$module/res",'-o','resources.zip')
    Invoke-BuildTool (Join-Path $sdkTools 'aapt2.exe') @('link','-I',$androidJar,
        '--manifest',"$module/AndroidManifest.xml",'--java','generated','-o','unsigned.apk','resources.zip')

    $sources = @(Get-ChildItem "$module/java",(Join-Path $repoRoot 'packages/tcn-mock/src/main/java'),
        'generated' -Recurse -Filter '*.java' | ForEach-Object FullName)
    Invoke-BuildTool 'javac' (@('--release','7','-encoding','UTF-8','-Xlint:all,-options,-deprecation','-Werror',
            '-cp',"$androidJar;$sdkJar",'-d','classes') + $sources)
    Invoke-BuildTool 'jar' @('cf','app-classes.jar','-C','classes','.')
    Invoke-BuildTool (Join-Path $sdkTools 'd8.bat') @('--debug','--min-api','17','--lib',$androidJar,
        '--output','.','app-classes.jar',$sdkJar)

    Add-Type -AssemblyName System.IO.Compression
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::Open((Join-Path $work 'unsigned.apk'), [IO.Compression.ZipArchiveMode]::Update)
    try {
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,
            (Join-Path $work 'classes.dex'), 'classes.dex') | Out-Null
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,
            (Join-Path $work 'libtcn_serial.so'), "lib/$abi/libtcn_serial.so") | Out-Null
    } finally {
        $zip.Dispose()
    }
    Invoke-BuildTool (Join-Path $sdkTools 'zipalign.exe') @('-f','4','unsigned.apk','aligned.apk')
    Invoke-BuildTool (Join-Path $sdkTools 'apksigner.bat') @('sign','--ks',$debugKey,'--ks-key-alias',$alias,
        '--ks-pass','pass:android','--key-pass','pass:android','--min-sdk-version','17',
        '--v1-signing-enabled','true','--v4-signing-enabled','false','--out','signed.apk','aligned.apk')
    Invoke-BuildTool (Join-Path $sdkTools 'apksigner.bat') @('verify','--min-sdk-version','17',
        '--max-sdk-version','17','--verbose','signed.apk')
    Copy-Item -LiteralPath 'signed.apk' -Destination (Join-Path $repoRoot "build/$apkName") -Force
    if (-not $EmulatorX86) {
        Copy-Item -LiteralPath 'classes.dex' -Destination (Join-Path $out 'classes.dex') -Force
        Copy-Item -LiteralPath 'libtcn_serial.so' -Destination (Join-Path $out 'libtcn_serial.so') -Force
        Copy-Item -LiteralPath 'tcn-uart-audit' -Destination (Join-Path $repoRoot 'build/tcn-uart-audit') -Force
    }
    Write-Output "Built build/$apkName using $Platform and Build Tools $BuildToolsVersion"
} finally {
    Pop-Location
    $resolvedWork = (Resolve-Path -LiteralPath $work).Path
    $resolvedOutput = (Resolve-Path -LiteralPath $out).Path.TrimEnd('\') + '\'
    if (-not $resolvedWork.StartsWith($resolvedOutput, [System.StringComparison]::OrdinalIgnoreCase)) {
        throw "Unexpected Android build directory: $resolvedWork"
    }
    Remove-Item -LiteralPath $resolvedWork -Recurse -Force
}
