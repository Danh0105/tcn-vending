[CmdletBinding()]
param(
    [string]$AdbPath = 'C:/platform-tools/adb.exe',
    [string]$Serial = '192.168.1.29:5555',
    [string]$SdkRoot = $(if ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT }
        elseif ($env:ANDROID_HOME) { $env:ANDROID_HOME }
        else { Join-Path $env:LOCALAPPDATA 'Android/Sdk' }),
    [string]$BuildToolsVersion = '36.0.0'
)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/common.ps1"
$apk = Join-Path $PSScriptRoot '../../build/tcn-diagnostic-debug.apk'
$aapt = Join-Path $SdkRoot "build-tools/$BuildToolsVersion/aapt.exe"
$signer = Join-Path $SdkRoot "build-tools/$BuildToolsVersion/apksigner.bat"
if (-not (Test-Path -LiteralPath $apk)) { throw "Diagnostic APK is missing: $apk" }
$apk = (Resolve-Path -LiteralPath $apk).Path

function Get-DiagnosticCertificate {
    param([string]$Artifact)
    $verification = & $signer verify --min-sdk-version 17 --max-sdk-version 17 --print-certs $Artifact
    $verificationCode = $LASTEXITCODE
    $fingerprints = @($verification | Select-String '^Signer #\d+ certificate SHA-256 digest: ([a-fA-F0-9]{64})$')
    if ($verificationCode -ne 0 -or $fingerprints.Count -ne 1) {
        throw 'Could not verify the APK certificate for API 17.'
    }
    return $fingerprints[0].Matches[0].Groups[1].Value
}

function Assert-DiagnosticApk {
    param([string]$Artifact)
    $badging = & $aapt dump badging $Artifact
    $packagePattern = "^package: name='" + [regex]::Escape($DiagnosticPackage) + "'"
    $activityPattern = "^launchable-activity: name='" + [regex]::Escape("$DiagnosticPackage.DiagnosticActivity") + "'"
    if ($LASTEXITCODE -ne 0 -or -not ($badging -match $packagePattern) -or
        -not ($badging -match "^sdkVersion:'17'") -or -not ($badging -match "^targetSdkVersion:'23'") -or
        -not ($badging -match $activityPattern)) {
        throw 'APK identity or API level does not match TCN Diagnostic.'
    }
}

Assert-DiagnosticApk $apk
$certificate = Get-DiagnosticCertificate $apk
Assert-DiagnosticDevice
$installed = @(Invoke-DiagnosticAdb @('shell',"pm path $DiagnosticPackage") |
    ForEach-Object { $_.Trim() } | Where-Object { $_ -like 'package:*' })
if ($installed.Count -eq 0) {
    $installation = Invoke-DiagnosticAdb @('install',$apk)
} else {
    if ($installed.Count -ne 1 -or $installed[0] -notmatch '^package:(/data/app/[a-zA-Z0-9._-]+\.apk)$') {
        throw 'Installed diagnostic package has an unexpected path.'
    }
    $installedPath = $Matches[1]
    $copy = [IO.Path]::GetTempFileName()
    try {
        Invoke-DiagnosticAdb @('pull',$installedPath,$copy) | Out-Host
        Assert-DiagnosticApk $copy
        if ((Get-DiagnosticCertificate $copy) -ne $certificate) {
            throw 'Installed package is signed with a different key. Update aborted.'
        }
        $installation = Invoke-DiagnosticAdb @('install','-r',$apk)
    } finally {
        Remove-Item -LiteralPath $copy -Force
    }
}
$installation
if (-not ($installation -match '^Success\s*$')) { throw 'ADB did not report a successful installation.' }
$finalPath = (Invoke-DiagnosticAdb @('shell',"pm path $DiagnosticPackage") | Out-String).Trim()
if ($finalPath -notmatch '^package:/data/app/') { throw 'Diagnostic installation could not be verified.' }
Write-Output $finalPath
