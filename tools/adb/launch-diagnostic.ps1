[CmdletBinding()]
param(
    [string]$AdbPath = 'C:/platform-tools/adb.exe',
    [string]$Serial = '192.168.1.29:5555'
)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/common.ps1"
Assert-DiagnosticDevice
$launch = Invoke-DiagnosticAdb @('shell',"am start -W -n $DiagnosticActivity")
$launch
if (-not ($launch -match '^Status:\s+ok') -or $launch -match '^Error') {
    throw 'Diagnostic Activity did not launch successfully.'
}
Write-Output "Diagnostic PID: $(Get-DiagnosticPid)"
