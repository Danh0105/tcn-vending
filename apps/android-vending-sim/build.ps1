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
$output = Join-Path $repoRoot 'build'
$debugKey = Join-Path $PSScriptRoot 'vending-sim-debug.jks'
$alias = 'tcn-vending-sim-debug'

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
if (-not (Test-Path -LiteralPath $debugKey)) {
    Invoke-BuildTool 'keytool' @('-genkeypair','-keystore',$debugKey,'-storetype','JKS',
        '-storepass','android','-keypass','android','-alias',$alias,'-keyalg','RSA','-keysize','2048',
        '-validity','10000','-dname','CN=TCN Vending Simulation Debug,O=TCN Vending')
}

New-Item -ItemType Directory -Force $output | Out-Null
$work = Join-Path $output ('android-vending-sim-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory $work | Out-Null
Push-Location $work
try {
    New-Item -ItemType Directory 'classes' | Out-Null
    Invoke-BuildTool (Join-Path $sdkTools 'aapt2.exe') @('compile','--dir',"$module/res",'-o','resources.zip')
    Invoke-BuildTool (Join-Path $sdkTools 'aapt2.exe') @('link','-I',$androidJar,
        '--manifest',"$module/AndroidManifest.xml",'-o','unsigned.apk','resources.zip')
    $sources = @(Get-ChildItem "$module/java" -Recurse -Filter '*.java' | ForEach-Object FullName)
    Invoke-BuildTool 'javac' (@('--release','7','-encoding','UTF-8','-Xlint:all,-options,-deprecation',
        '-Werror','-cp',$androidJar,'-d','classes') + $sources)
    Invoke-BuildTool 'jar' @('cf','app-classes.jar','-C','classes','.')
    Invoke-BuildTool (Join-Path $sdkTools 'd8.bat') @('--min-api','17','--lib',$androidJar,
        '--output','.','app-classes.jar')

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
    Invoke-BuildTool (Join-Path $sdkTools 'apksigner.bat') @('verify','--min-sdk-version','17','--verbose','signed.apk')
    Copy-Item -LiteralPath 'signed.apk' -Destination (Join-Path $output 'tcn-vending-sim-debug.apk') -Force
    Write-Output 'Built build/tcn-vending-sim-debug.apk'
} finally {
    Pop-Location
    $resolvedWork = (Resolve-Path -LiteralPath $work).Path
    $resolvedOutput = (Resolve-Path -LiteralPath $output).Path.TrimEnd('\') + '\'
    if (-not $resolvedWork.StartsWith($resolvedOutput, [System.StringComparison]::OrdinalIgnoreCase)) {
        throw "Unexpected Android build directory: $resolvedWork"
    }
    Remove-Item -LiteralPath $resolvedWork -Recurse -Force
}
