[CmdletBinding(SupportsShouldProcess)]
param(
    [string]$AdbPath = 'C:/platform-tools/adb.exe',
    [string]$Serial = '192.168.1.29:5555',
    [switch]$Apply,
    [string]$CaptureDirectory
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/common.ps1"
. "$PSScriptRoot/uart-audit-common.ps1"
if (-not $Apply) {
    Write-Output 'REVIEW ONLY. No device action.'
    Write-Output 'Apply revokes the lease, waits for Diagnostic to close, verifies holders, then launches the stock Activity if needed.'
    return
}
if (-not $PSCmdlet.ShouldProcess($Serial, 'Revoke maintenance lease and restore stock app')) { return }
Assert-DiagnosticDevice
Initialize-UartAudit
$revoked = Invoke-DiagnosticAdb @('shell',"echo revoked > $UartGuardPath/revoke && echo TCN_REVOKED")
if (-not ($revoked -match '^TCN_REVOKED\s*$')) { throw 'Could not publish the lease revocation marker.' }
Remove-UartLease
$watch = [Diagnostics.Stopwatch]::StartNew()
do {
    $audit = @(Get-UartAudit)
    $foreign = @($audit | Where-Object { $_ -match '^HOLDER [12] ' -and $_ -notmatch ' com\.tcn\.vending(?::\S+)?$' })
    if ($foreign.Count -eq 0) { break }
    Start-Sleep -Seconds 1
} while ($watch.Elapsed.TotalSeconds -lt 12)
if ($foreign.Count -gt 0) { throw 'A stock UART still has a non-stock holder. Resolve ownership before restoring.' }
if (-not ($audit -match '^STOCK ')) {
    $launch = Invoke-DiagnosticAdb @('shell',"am start -W -n $StockComponent")
    if (-not ($launch -match '^Status:\s+ok')) { throw 'Could not launch the stock Activity.' }
}
Get-UartAudit
if ($CaptureDirectory) {
    New-Item -ItemType Directory -Force $CaptureDirectory | Out-Null
    $capturePath = '/data/data/vn.tcn.diagnostic/files/hardware-last.txt'
    $capture = Invoke-DiagnosticAdb @('shell',"if [ -f $capturePath ]; then echo TCN_CAPTURE_PRESENT; fi")
    if ($capture -match '^TCN_CAPTURE_PRESENT\s*$') {
        Invoke-DiagnosticAdb @('pull',$capturePath,(Join-Path $CaptureDirectory 'hardware-last.txt')) | Out-Host
    }
}
