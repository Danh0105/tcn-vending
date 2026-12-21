[CmdletBinding()]
param(
    [string]$AdbPath = 'C:/platform-tools/adb.exe',
    [string]$Serial = '192.168.1.29:5555',
    [switch]$ConfirmedPoweredOffReconnect,
    [string]$OutputDirectory,
    [ValidateRange(60,120)][int]$Seconds = 65
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/common.ps1"
. "$PSScriptRoot/common-rx-evidence.ps1"
if (-not $ConfirmedPoweredOffReconnect) { throw 'Operator must confirm the powered-off reconnection and safe bench.' }
if (-not $OutputDirectory) {
    $OutputDirectory = Join-Path $PSScriptRoot ("../../reports/hardware/baseline-" + [DateTime]::UtcNow.ToString('yyyyMMdd-HHmmss'))
}
Assert-DiagnosticDevice
New-Item -ItemType Directory -Force $OutputDirectory | Out-Null
function Get-Stock {
    $results = @()
    foreach ($line in (Invoke-DiagnosticAdb @('shell','ps'))) {
        if ($line -match '^\s*\S+\s+(\d+)\s+.*\scom\.tcn\.vending(?::\S+)?\s*$') {
            $results += [int]$Matches[1]
        }
    }
    return $results
}
function Get-StockUartFd([int[]]$StockPids) {
    foreach ($stockPid in $StockPids) {
        Invoke-DiagnosticAdb @('shell',"ls -l /proc/$stockPid/fd") |
            Where-Object { $_ -match '->\s+/dev/ttymxc[12]\s*$' } |
            ForEach-Object { "PID $stockPid $($_.Trim())" }
    }
}
function Save-Interrupts([string]$Name) {
    Invoke-DiagnosticAdb @('shell','cat /proc/interrupts') |
        Where-Object { $_ -match '^\s*(58|59|60|61|62):|UART|ttymxc' } |
        Set-Content -LiteralPath (Join-Path $OutputDirectory $Name) -Encoding UTF8
}
$before = @(Get-Stock)
if ($before.Count -eq 0) { throw 'Stock app is not running. Baseline aborted.' }
$fdsBefore = @(Get-StockUartFd $before)
Save-Interrupts 'interrupts-before.txt'
$start = [DateTimeOffset]::UtcNow
$deviceLogStart = (Invoke-DiagnosticAdb @('shell','date +%m-%dT%H:%M:%S') | Out-String).Trim()
$counterFile = Join-Path $OutputDirectory 'uart-counters.csv'
& "$PSScriptRoot/monitor-uart-counters.ps1" -AdbPath $AdbPath -Serial $Serial -Seconds $Seconds |
    Export-Csv -NoTypeInformation -LiteralPath $counterFile -Encoding UTF8
$samples = @(Import-Csv -LiteralPath $counterFile)
$end = [DateTimeOffset]::UtcNow
$deviceLogEnd = (Invoke-DiagnosticAdb @('shell','date +%m-%dT%H:%M:%S') | Out-String).Trim()
Save-Interrupts 'interrupts-after.txt'
$after = @(Get-Stock)
$fdsAfter = @(Get-StockUartFd $after)
@('Before UTC ' + $start.ToString('o')) + $fdsBefore + @('After UTC ' + $end.ToString('o')) + $fdsAfter |
    Set-Content -LiteralPath (Join-Path $OutputDirectory 'stock-fds.txt') -Encoding UTF8

# Keep timestamp/tag/recognized message type only. Full stock messages can contain private data.
$signals = New-Object 'System.Collections.Generic.List[string]'
$frames = New-Object 'System.Collections.Generic.List[object]'
foreach ($line in (Invoke-DiagnosticAdb @('shell','logcat -d -v threadtime'))) {
    if ($line -notmatch '^(\d\d-\d\d)\s+(\d\d:\d\d:\d\d)\.\d+\s+(\d+)\s+\d+\s+[A-Z]\s+([a-zA-Z0-9_.-]+)\s*:\s*(.*)$') { continue }
    $stamp = $Matches[1] + 'T' + $Matches[2]
    if ($before -notcontains [int]$Matches[3] -or [string]::CompareOrdinal($stamp,$deviceLogStart) -lt 0 -or
        [string]::CompareOrdinal($stamp,$deviceLogEnd) -gt 0) { continue }
    $tag = $Matches[4]
    $message = $Matches[5]
    $events = @(Get-CommonRxEvidence -Message $message -Timestamp $stamp)
    foreach ($event in $events) {
        if ($event.Origin -eq 'dispatch') { $frames.Add($event) }
    }
    if ($events.Count -gt 0) {
        $signals.Add("$stamp $tag Common RX log; $($events.Count) candidate(s)")
    } elseif ($tag -match 'SerialPortController|CommunicationCommon|HandlerThreadVend' -or
        $message -match 'SerialPortController|CommunicationCommon|HandlerThreadVend|reqSlotNoInfo|reqTemperatureInfo|writeData|ReadThread|serial_port') {
        $component = if ($tag -match 'SerialPortController|CommunicationCommon|HandlerThreadVend') { $Matches[0] }
            elseif ($message -match 'SerialPortController|CommunicationCommon|HandlerThreadVend') { $Matches[0] }
            else { 'serial' }
        $signals.Add("$stamp $tag $component activity; payload omitted")
    }
}
@("Device log window $deviceLogStart to $deviceLogEnd", "Filtered stock serial entries: $($signals.Count)") + $signals.ToArray() |
    Set-Content -LiteralPath (Join-Path $OutputDirectory 'stock-logcat-filtered.txt') -Encoding UTF8
ConvertTo-Json -InputObject ($frames.ToArray()) |
    Set-Content -LiteralPath (Join-Path $OutputDirectory 'rx-frame-evidence.json') -Encoding UTF8
$validFrames = @($frames | Where-Object Checksum -eq 'VALID').Count
$stockReceivedLog = $validFrames -gt 0
$primary = @($samples | Where-Object Port -eq '/dev/ttymxc1')
$tx = [long]$primary[-1].Tx - [long]$primary[0].Tx
$rx = [long]$primary[-1].Rx - [long]$primary[0].Rx
$duration = ([DateTimeOffset]::Parse($primary[-1].Utc) - [DateTimeOffset]::Parse($primary[0].Utc)).TotalSeconds
$stable = ($before -join ',') -eq ($after -join ',')
$held = [bool]($fdsBefore -match '/dev/ttymxc1\s*$') -and [bool]($fdsAfter -match '/dev/ttymxc1\s*$')
$status = 'NO_CONFIRMED_EXCHANGE'
if ($duration -lt 60 -or $duration -gt 120 -or -not $stable -or -not $held -or ($primary.CounterReset -contains 'True')) {
    $status = 'INCONSISTENT_BASELINE'
} elseif ($tx -gt 0 -and $rx -eq 0) {
    $status = 'TX_WITHOUT_RX'
} elseif ($tx -gt 0 -and $rx -gt 0) {
    $status = 'BIDIRECTIONAL_COUNTERS'
}
$result = [pscustomobject]@{
    Serial = $Serial; OperatorConfirmedReconnect = $true; StartedUtc = $start.ToString('o')
    FinishedUtc = $end.ToString('o'); StockPids = $after; PrimaryTxDelta = $tx; PrimaryRxDelta = $rx
    StockHeldPrimary = $held; StockReceivedLog = $stockReceivedLog; Status = $status
    DurationSeconds = $duration
    RxLogCandidates = $frames.Count
    ValidatedChecksumCandidates = $validFrames
    Firmware = 'UNKNOWN'; MachineInfo = 'UNKNOWN'; SlotInfo = 'UNKNOWN'
}
$result | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $OutputDirectory 'summary.json') -Encoding UTF8
$result
Write-Host "Passive baseline saved to $OutputDirectory"
