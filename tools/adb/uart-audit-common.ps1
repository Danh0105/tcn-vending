$UartGuardPath = '/data/local/tmp/tcn-diagnostic-guard'
$StockComponent = 'com.tcn.vending/.MainAct'

function Initialize-UartAudit {
    $binary = Join-Path $PSScriptRoot '../../build/tcn-uart-audit'
    if (-not (Test-Path -LiteralPath $binary)) { throw 'Build the ARMv7 UART auditor first.' }
    $identity = Invoke-DiagnosticAdb @('shell','id')
    if (-not ($identity -match '^uid=0\(root\)')) { throw 'A root adb shell is required to audit other PIDs.' }
    $setup = Invoke-DiagnosticAdb @('shell',
        "[ ! -L $UartGuardPath ] && mkdir -p $UartGuardPath && chown 0:0 $UartGuardPath && chmod 755 $UartGuardPath && echo TCN_AUDIT_DIR")
    if (-not ($setup -match '^TCN_AUDIT_DIR\s*$')) { throw 'Could not prepare the root-owned audit directory.' }
    Invoke-DiagnosticAdb @('push',(Resolve-Path -LiteralPath $binary).Path,"$UartGuardPath/audit") | Out-Host
    $ready = Invoke-DiagnosticAdb @('shell',"chmod 700 $UartGuardPath/audit && echo TCN_AUDIT_READY")
    if (-not ($ready -match '^TCN_AUDIT_READY\s*$')) { throw 'Could not prepare the ARMv7 UART auditor.' }
}

function Get-UartAudit {
    $rows = @(Invoke-DiagnosticAdb @('shell',"$UartGuardPath/audit") | ForEach-Object { $_.Trim() })
    if ($rows -notcontains 'AUDIT COMPLETE' -or $rows -contains 'AUDIT INCOMPLETE') {
        throw "Incomplete procfs audit. $($rows -join '; ')"
    }
    $rows
}

function Get-ProcessStartTicks([int]$TargetPid) {
    $line = (Invoke-DiagnosticAdb @('shell',"cat /proc/$TargetPid/stat") | Out-String).Trim()
    $end = $line.LastIndexOf(')')
    if ($end -lt 0) { throw "Cannot read process start ticks for PID $TargetPid" }
    $fields = $line.Substring($end+1).Trim() -split '\s+'
    if ($fields.Count -lt 20 -or $fields[19] -notmatch '^\d+$') { throw 'Invalid proc stat format.' }
    return $fields[19]
}

function Remove-UartLease {
    Invoke-DiagnosticAdb @('shell',"rm -f $UartGuardPath/lease $UartGuardPath/lease.new $UartGuardPath/motor-arm $UartGuardPath/motor-arm.new") | Out-Host
}

<#
    UART1 (/dev/ttymxc1, Common/motor bus) cumulative tx/rx from /proc/tty/driver/IMX-uart.
    Read-only; never writes to procfs or changes its permissions. The app itself reads the same
    file from its own UID (vn.tcn.diagnostic), so root is not strictly required here, but this
    reuses the root adb session common-cash-discovery.ps1 already holds for Get-UartAudit, giving
    an observation independent of the app process in case its own self-reported counters are wrong.
#>
function Get-UartCounters {
    $rows = @(Invoke-DiagnosticAdb @('shell','cat /proc/tty/driver/IMX-uart'))
    $row = @($rows | Where-Object { $_ -match '^1:\s+.*?\btx:(\d+)\s+rx:(\d+)' })
    if ($row.Count -ne 1) { throw 'UART1 counter row unavailable.' }
    [void]($row[0] -match '^1:\s+.*?\btx:(\d+)\s+rx:(\d+)')
    [pscustomobject]@{ Tx = [long]$Matches[1]; Rx = [long]$Matches[2] }
}
