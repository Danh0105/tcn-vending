[CmdletBinding()]
param(
    [string]$AdbPath = 'C:/platform-tools/adb.exe',
    [string]$Serial = '192.168.1.29:5555',
    [ValidateRange(1, 600)][int]$Seconds = 60,
    [ValidateRange(1, 30)][int]$IntervalSeconds = 5
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/common.ps1"
Assert-DiagnosticDevice
$elapsed = [Diagnostics.Stopwatch]::StartNew()
$previous = @{}
do {
    $sampleElapsed = $elapsed.Elapsed.TotalSeconds
    $stamp = [DateTimeOffset]::UtcNow.ToString('o')
    $rows = @(Invoke-DiagnosticAdb @('shell','cat /proc/tty/driver/IMX-uart'))
    foreach ($port in 1,2) {
        $pattern = "^$($port):\s+.*?\btx:(\d+)\s+rx:(\d+)"
        $row = @($rows | Where-Object { $_ -match $pattern })
        if ($row.Count -ne 1 -or $row[0] -notmatch $pattern) { throw "UART counter row $port unavailable." }
        $tx = [long]$Matches[1]
        $rx = [long]$Matches[2]
        $prior = $previous[$port]
        $sample = [pscustomobject]@{
            Utc = $stamp; ElapsedSeconds = [Math]::Round($sampleElapsed,3)
            Port = "/dev/ttymxc$port"; Tx = $tx; Rx = $rx
            DeltaTx = $(if ($prior -and $tx -ge $prior.Tx) { $tx - $prior.Tx })
            DeltaRx = $(if ($prior -and $rx -ge $prior.Rx) { $rx - $prior.Rx })
            CounterReset = [bool]($prior -and ($tx -lt $prior.Tx -or $rx -lt $prior.Rx))
        }
        $previous[$port] = $sample
        $sample
    }
    $remaining = $Seconds - $elapsed.Elapsed.TotalSeconds
    if ($remaining -gt 0) {
        Start-Sleep -Milliseconds ([int]([Math]::Ceiling(1000 * [Math]::Min($IntervalSeconds, $remaining))))
    }
} while ($sampleElapsed -lt $Seconds)
