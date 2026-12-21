[CmdletBinding()]
param(
    [string]$SdkRoot = $(if ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT }
        elseif ($env:ANDROID_HOME) { $env:ANDROID_HOME }
        else { Join-Path $env:LOCALAPPDATA 'Android/Sdk' }),
    [string]$BuildToolsVersion = '36.0.0',
    [string]$Platform = 'android-36'
)

$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$sdkTools = Join-Path $SdkRoot "build-tools/$BuildToolsVersion"
$androidJar = Join-Path $SdkRoot "platforms/$Platform/android.jar"
$module = Join-Path $PSScriptRoot 'src/main'
$out = Join-Path $repoRoot 'build/android-admin'
$sdkJar = Join-Path $repoRoot 'build/tcn-protocol.jar'
$debugKey = Join-Path $PSScriptRoot 'admin-debug.jks'
$alias = 'tcn-admin-debug'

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
if (-not (Test-Path -LiteralPath $debugKey)) {
    Invoke-BuildTool 'keytool' @('-genkeypair','-keystore',$debugKey,'-storetype','JKS',
        '-storepass','android','-keypass','android','-alias',$alias,'-keyalg','RSA','-keysize','2048',
        '-validity','10000','-dname','CN=TCN Admin Debug,O=TCN Vending')
}

& (Join-Path $repoRoot 'tools/build.ps1')
New-Item -ItemType Directory -Force $out | Out-Null
$work = Join-Path $out ([Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory $work | Out-Null
Push-Location $work
try {
    New-Item -ItemType Directory 'generated','classes' | Out-Null
    Invoke-BuildTool (Join-Path $sdkTools 'aapt2.exe') @('compile','--dir',"$module/res",'-o','resources.zip')
    Invoke-BuildTool (Join-Path $sdkTools 'aapt2.exe') @('link','-I',$androidJar,
        '--manifest',"$module/AndroidManifest.xml",'--java','generated','-o','unsigned.apk','resources.zip')

    $sourceDirs = @("$module/java",'generated',"$repoRoot/packages/tcn-cash-android/src/main/java")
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
    } finally {
        $zip.Dispose()
    }
    Invoke-BuildTool (Join-Path $sdkTools 'zipalign.exe') @('-f','4','unsigned.apk','aligned.apk')
    Invoke-BuildTool (Join-Path $sdkTools 'apksigner.bat') @('sign','--ks',$debugKey,'--ks-key-alias',$alias,
        '--ks-pass','pass:android','--key-pass','pass:android','--min-sdk-version','17',
        '--v1-signing-enabled','true','--v4-signing-enabled','false','--out','signed.apk','aligned.apk')
    Invoke-BuildTool (Join-Path $sdkTools 'apksigner.bat') @('verify','--min-sdk-version','17',
        '--max-sdk-version','17','--verbose','signed.apk')
    Copy-Item -LiteralPath 'signed.apk' -Destination (Join-Path $repoRoot 'build/tcn-admin-debug.apk') -Force
    Write-Output "Built build/tcn-admin-debug.apk using $Platform and Build Tools $BuildToolsVersion"
} finally {
    Pop-Location
    $resolvedWork = (Resolve-Path -LiteralPath $work).Path
    $resolvedOutput = (Resolve-Path -LiteralPath $out).Path.TrimEnd('\') + '\'
    if (-not $resolvedWork.StartsWith($resolvedOutput, [System.StringComparison]::OrdinalIgnoreCase)) {
        throw "Unexpected Android build directory: $resolvedWork"
    }
    Remove-Item -LiteralPath $resolvedWork -Recurse -Force
}
