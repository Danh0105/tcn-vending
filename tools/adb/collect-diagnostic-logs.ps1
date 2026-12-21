[CmdletBinding()]
param(
    [string]$AdbPath = 'C:/platform-tools/adb.exe',
    [string]$Serial = '192.168.1.29:5555',
    [string]$OutputPath
)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/common.ps1"
if (-not $OutputPath) { $OutputPath = Join-Path $PSScriptRoot '../../reports/diagnostic-logcat.txt' }
Assert-DiagnosticDevice
$diagnosticPid = Get-DiagnosticPid
$pattern = '^\d\d-\d\d\s+\d\d:\d\d:\d\d\.\d+\s+' + $diagnosticPid + '\s+\d+\s+'
$lines = @(Invoke-DiagnosticAdb @('shell','logcat -d -v threadtime') |
    Where-Object { $_ -match $pattern } | ForEach-Object { $_.TrimEnd() })
if ((Get-DiagnosticPid) -ne $diagnosticPid) {
    throw 'Diagnostic PID changed during capture. Run again for the current process.'
}
$OutputPath = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputPath)
New-Item -ItemType Directory -Force (Split-Path -Parent $OutputPath) | Out-Null
@("TCN Diagnostic PID=$diagnosticPid serial=$Serial", "Matched lines=$($lines.Count)") + $lines |
    Set-Content -LiteralPath $OutputPath -Encoding UTF8
Write-Output "$($lines.Count) Diagnostic lines saved to $OutputPath"
