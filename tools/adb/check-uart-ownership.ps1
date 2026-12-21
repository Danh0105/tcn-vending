[CmdletBinding()]
param(
    [string]$AdbPath = 'C:/platform-tools/adb.exe',
    [string]$Serial = '192.168.1.29:5555'
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/common.ps1"
. "$PSScriptRoot/uart-audit-common.ps1"
Assert-DiagnosticDevice
Initialize-UartAudit
Get-UartAudit
