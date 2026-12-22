[CmdletBinding()]
param(
    [string]$SdkRoot = $(if ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT }
        elseif ($env:ANDROID_HOME) { $env:ANDROID_HOME }
        else { Join-Path $env:LOCALAPPDATA 'Android/Sdk' }),
    [string]$BuildToolsVersion = '36.0.0',
    [string]$Platform = 'android-36',
    [string]$NdkRoot = $env:ANDROID_NDK_HOME,
    [string]$PrebuiltSerialLibrary,
    [string]$PlatformJar,
    [switch]$LocalMotorTest,
    [switch]$EmulatorX86,
    [switch]$Cba9Trial
)

$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$sdkTools = Join-Path $SdkRoot "build-tools/$BuildToolsVersion"
$androidJar = Join-Path $SdkRoot "platforms/$Platform/android.jar"
if ($PlatformJar) { $androidJar = (Resolve-Path -LiteralPath $PlatformJar).Path }
$module = Join-Path $PSScriptRoot 'src/main'
$out = Join-Path $repoRoot 'build/android-vending'
$sdkJar = Join-Path $repoRoot 'build/tcn-protocol.jar'
$debugKey = Join-Path $PSScriptRoot 'vending-debug.jks'
$alias = 'tcn-vending-debug'
$manifest = "$module/AndroidManifest.xml"
$apkName = 'tcn-vending-debug.apk'
$abi = 'armeabi-v7a'
$nativeTarget = 'armv7a-linux-androideabi17'
$packageFlags = @()
if ($Cba9Trial) {
    if ($LocalMotorTest -or $EmulatorX86) { throw 'The CBA9 trial uses the ARM customer app only.' }
    # Keep the base version code so the signed backup can be restored with install -r.
    $baseName = ([xml](Get-Content -LiteralPath $manifest -Raw -Encoding UTF8)).manifest.versionName
    if (!$baseName) { throw 'Missing base version name.' }
    $trialName = "$baseName-cba9-test"
    $apkName = "tcn-vending-$trialName.apk"
    $packageFlags = @('--replace-version','--version-name',$trialName)
}
if ($EmulatorX86) {
    if ($LocalMotorTest) { throw 'The x86 build is for Customer UI checks.' }
    $abi = 'x86'
    $nativeTarget = 'i686-linux-android17'
    $apkName = 'tcn-vending-api17-x86-debug.apk'
}
if ($LocalMotorTest) {
    $manifest = "$module/AndroidManifest.motor-test.xml"
    $apkName = 'tcn-motor-test-debug.apk'
    $packageFlags = @('--rename-manifest-package','vn.tcn.vending.motortest','--custom-package','vn.tcn.vending')
}
if (-not $NdkRoot) {
    $installedNdk = Join-Path $SdkRoot 'ndk/23.2.8568313'
    $NdkRoot = if (Test-Path -LiteralPath $installedNdk) { $installedNdk }
        else { Join-Path $repoRoot 'build/ndk/android-ndk-r23c' }
}
$clang = Join-Path $NdkRoot 'toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe'

function Invoke-BuildTool {
    param([string]$Executable, [string[]]$Arguments)
    # Informational stderr (e.g. javac's "uses a deprecated API" note) must not abort the build:
    # PowerShell otherwise promotes any native stderr line to a terminating error under 'Stop'.
    $ErrorActionPreference = 'Continue'
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Executable exited with code $LASTEXITCODE" }
}

foreach ($tool in 'aapt2.exe','d8.bat','zipalign.exe','apksigner.bat') {
    if (-not (Test-Path -LiteralPath (Join-Path $sdkTools $tool))) {
        throw "Missing Android SDK build tool: $tool in $sdkTools"
    }
}
if (-not (Test-Path -LiteralPath $androidJar)) { throw "Missing platform JAR: $androidJar" }
if ($PrebuiltSerialLibrary) {
    if ($EmulatorX86) { throw 'Prebuilt serial library is only supported for ARM device builds.' }
    $PrebuiltSerialLibrary = (Resolve-Path -LiteralPath $PrebuiltSerialLibrary).Path
    $nativeBytes = [IO.File]::ReadAllBytes($PrebuiltSerialLibrary)
    if ($nativeBytes.Length -lt 20 -or $nativeBytes[0] -ne 127 -or
        $nativeBytes[1] -ne 69 -or $nativeBytes[2] -ne 76 -or $nativeBytes[3] -ne 70 -or
        $nativeBytes[4] -ne 1 -or $nativeBytes[5] -ne 1 -or
        $nativeBytes[16] -ne 3 -or $nativeBytes[17] -ne 0 -or
        $nativeBytes[18] -ne 40 -or $nativeBytes[19] -ne 0) {
        throw 'Expected an ELF32 little-endian ARM shared library from a trusted device APK.'
    }
    Write-Output "Reusing serial library SHA256: $((Get-FileHash -LiteralPath $PrebuiltSerialLibrary -Algorithm SHA256).Hash)"
} elseif (-not (Test-Path -LiteralPath $clang)) {
    throw "Install Android NDK r23c or pass -NdkRoot. Missing: $clang"
}
if (-not (Test-Path -LiteralPath $debugKey)) {
    Invoke-BuildTool 'keytool' @('-genkeypair','-keystore',$debugKey,'-storetype','JKS',
        '-storepass','android','-keypass','android','-alias',$alias,'-keyalg','RSA','-keysize','2048',
        '-validity','10000','-dname','CN=TCN Vending Debug,O=TCN Vending')
}

& (Join-Path $repoRoot 'tools/build.ps1')
New-Item -ItemType Directory -Force $out | Out-Null
$work = Join-Path $out ([Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory $work | Out-Null
Push-Location $work
try {
    New-Item -ItemType Directory 'generated','classes' | Out-Null
    $nativeFlags = @("--target=$nativeTarget",'-std=c11','-O2','-Wall','-Wextra','-Werror')
    if ($PrebuiltSerialLibrary) {
        Copy-Item -LiteralPath $PrebuiltSerialLibrary -Destination 'libtcn_vend_serial.so'
    } else {
        Invoke-BuildTool $clang ($nativeFlags + @('-fPIC','-shared','-Wl,-soname,libtcn_vend_serial.so',
            '-Wl,--no-undefined',"$module/c/serial_jni.c",'-llog','-o','libtcn_vend_serial.so'))
    }
    Invoke-BuildTool (Join-Path $sdkTools 'aapt2.exe') @('compile','--dir',"$module/res",'-o','resources.zip')
    $adminModule = "$repoRoot/apps/android-admin/src/main"
    New-Item -ItemType Directory 'admin-res/layout' -Force | Out-Null
    Copy-Item "$adminModule/res/layout/admin.xml","$adminModule/res/layout/module.xml" 'admin-res/layout/'
    Invoke-BuildTool (Join-Path $sdkTools 'aapt2.exe') @('compile','--dir','admin-res','-o','admin-resources.zip')
    Invoke-BuildTool (Join-Path $sdkTools 'aapt2.exe') (@('link','-I',$androidJar,
        '--manifest',$manifest,'--java','generated','--extra-packages','vn.tcn.admin',
        '-o','unsigned.apk','resources.zip','admin-resources.zip') + $packageFlags)

    $trialEnabled = $Cba9Trial.IsPresent.ToString().ToLowerInvariant()
    Set-Content -LiteralPath 'generated/CashBuild.java' -Encoding ASCII -Value (
        "package vn.tcn.vending; final class CashBuild { static final boolean CBA9_TRIAL = $trialEnabled; }")
    $sourceDirs = @("$module/java",'generated',"$adminModule/java",
        "$repoRoot/packages/tcn-cash-android/src/main/java",
        "$repoRoot/packages/tcn-mock/src/main/java")
    $sources = @(Get-ChildItem $sourceDirs -Recurse -Filter '*.java' | ForEach-Object FullName)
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
            (Join-Path $work 'libtcn_vend_serial.so'), "lib/$abi/libtcn_vend_serial.so") | Out-Null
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
