[CmdletBinding()]
param(
    [string]$AdbPath = "$env:LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe",
    [ValidatePattern('^[0-9.]+:[0-9]+$')][string]$Serial = '192.168.1.166:5555',
    [ValidateRange(1,15)][int]$Timeout = 15,
    [ValidateRange(45,60)][int]$BaselineSeconds = 60,
    [ValidateSet('FULL','PAYMENT','BALANCE','ACTIVE_PAYMENT','ACTIVE_BALANCE')][string]$QueryMode = 'FULL',
    [string]$OutputDirectory = (Join-Path $PSScriptRoot '../../reports/hardware/common-cash-diagnostics'),
    [switch]$RunHardware,
    [switch]$OperatorConfirmedIdle,
    [switch]$ActiveQueryApproved,
    [switch]$UseLocalAdmin,
    [switch]$AllowParameters,
    [uri]$CashMonitorUri,
    [string]$CashTokenFile,
    [switch]$RestoreCustomer
)

$ErrorActionPreference = 'Stop'
$QueryMode = $QueryMode.ToUpperInvariant()
$activeDiscovery = $QueryMode -in @('ACTIVE_PAYMENT','ACTIVE_BALANCE')
if ($QueryMode -ne 'FULL' -and $AllowParameters) {
    throw 'Independent cash queries cannot use AllowParameters.'
}

if ($QueryMode -ne 'FULL' -and $RestoreCustomer) {
    throw 'Independent diagnostic sessions cannot restore Customer automatically.'
}
$repo = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$stamp = [DateTimeOffset]::UtcNow.ToOffset([TimeSpan]::FromHours(7))
New-Item -ItemType Directory -Force $OutputDirectory | Out-Null
$report = Join-Path $OutputDirectory ("common-cash-{0}.txt" -f $stamp.ToString('yyyyMMdd-HHmmss-fff'))
function Log([string]$Line) {
    Add-Content -LiteralPath $report -Encoding UTF8 -Value $Line
    Write-Host $Line
}
Log "START  $($stamp.ToString('o')) TARGET $Serial QUERY_MODE $QueryMode TIMEOUT_PER_QUERY $($Timeout)s BASELINE $($BaselineSeconds)s"
if (-not $RunHardware) {
    Log 'MODE DRY_RUN. No ADB, backend requests, app launch or UART access.'
    $plan = switch ($QueryMode) {
        FULL { 'D/RX18 -> B/RX22 or RX23 -> G/RX5' }
        PAYMENT { 'B/RX22 or RX23 only; requires valid RX38 in passive baseline' }
        BALANCE { 'G/RX5 only; requires valid RX38 in passive baseline' }
        ACTIVE_PAYMENT { 'ACTIVE_READ_ONLY_DISCOVERY: one B, wait for RX22/RX23; a clean silent baseline is eligible' }
        ACTIVE_BALANCE { 'ACTIVE_READ_ONLY_DISCOVERY: one G, wait for RX5; a clean silent baseline is eligible' }
    }
    Log "Plan: verify INBOX310/API17, uptime, idle transactions and ownership; passive baseline $($BaselineSeconds)s; $plan."
    Log 'CLASSIFICATION SOURCE_CONFIRMED; hardware not attempted.'
    return
}
if (-not $OperatorConfirmedIdle) { throw 'Confirm zero pending customer cash and local transactions before authorizing hardware.' }
if ($activeDiscovery -ne [bool]$ActiveQueryApproved) {
    throw 'An active mode requires separate operator approval for the selected B or G query.'
}
if ($UseLocalAdmin -and -not $activeDiscovery) {
    throw 'Local Admin entry is available only for the active modes.'
}
if ($QueryMode -eq 'FULL' -or $AllowParameters -or $RestoreCustomer) {
    throw 'FULL, parameter queries and automatic restoration are unavailable in hardware sessions.'
}
if ([bool]$CashMonitorUri -ne [bool]$CashTokenFile) { throw 'Provide both CashMonitorUri and CashTokenFile for an enabled cash monitor.' }
. "$PSScriptRoot/common.ps1"
. "$PSScriptRoot/uart-audit-common.ps1"

# UART1 samples for this session, oldest first. Each delta is only the change since the previous
# labeled sample: PASSIVE_BASELINE already includes idle/unsolicited traffic, and a TX phase's
# delta is whatever the UART did in that whole window, not necessarily just the query's own reply.
$counterLog = @()
function Record-UartCounters([string]$Label) {
    $sample = Get-UartCounters
    $previous = if ($counterLog.Count) { $counterLog[-1] } else { $null }
    $deltaTx = if ($previous) { $sample.Tx - $previous.Tx }
    $deltaRx = if ($previous) { $sample.Rx - $previous.Rx }
    $script:counterLog += [pscustomobject]@{
        Label = $Label; Tx = $sample.Tx; Rx = $sample.Rx; DeltaTx = $deltaTx; DeltaRx = $deltaRx
    }
    $suffix = if ($previous) { " deltaTx:$deltaTx deltaRx:$deltaRx (since $($previous.Label))" } else { '' }
    Log "UART1 $Label tx:$($sample.Tx) rx:$($sample.Rx)$suffix"
}

$config = Get-Content (Join-Path $repo 'apps/android-vending/src/main/java/vn/tcn/vending/RemoteConfig.java') -Raw
$deviceId = [regex]::Match($config, 'DEVICE_ID = "([^"]+)"').Groups[1].Value
if (-not $deviceId) { throw 'Remote vending configuration unavailable.' }
$cashToken = if ($CashTokenFile) { (Get-Content -LiteralPath $CashTokenFile -Raw).Trim() } else { $null }
if ($CashMonitorUri -and (-not $cashToken -or $CashMonitorUri.Scheme -notin @('http','https'))) { throw 'Invalid cash monitor configuration.' }

function Assert-NoTransactions {
    if ($deviceId -cne 'inbox310-1') { throw 'No Phase 13 maintenance authority configured for this device.' }
    $proofText = @(& ssh -o BatchMode=yes -o StrictHostKeyChecking=yes -o ConnectTimeout=3 -o ServerAliveInterval=2 -o ServerAliveCountMax=2 tcn-vps 'node /opt/tcn-vending/cash-maintenance-proof.js inbox310-1')
    if ($LASTEXITCODE -ne 0) { throw 'Could not verify authenticated backend maintenance proof.' }
    $proof = ($proofText -join '') | ConvertFrom-Json
    if ($proof.device -cne $deviceId -or $proof.mode -cne 'CASH_MAINTENANCE' -or
        $proof.dispatchBlocked -ne $true -or $proof.creationBlocked -ne $true -or $proof.inventoryBlocked -ne $true -or
        $proof.dispatched -ne 0 -or $proof.inventoryRunning -ne $false -or $proof.generation -notmatch '^[0-9a-f-]{36}$') {
        throw 'Backend did not prove vending and inventory dispatch are blocked.'
    }
    if ($script:cashMaintenanceGeneration -and $script:cashMaintenanceGeneration -cne $proof.generation) {
        throw 'Backend maintenance generation changed.'
    }
    $script:cashMaintenanceGeneration = $proof.generation
    if (!$proof.cash -or $proof.cash.pending -ne 0 -or $proof.cash.reviewRequired -ne $false -or
        $proof.cash.balanceConflict -ne $false -or $proof.cash.positiveBalance -ne $false) {
        throw 'Cash ledger has unresolved activity or a positive balance.'
    }
    if ($CashMonitorUri) {
        $cash = Invoke-RestMethod $CashMonitorUri -Headers @{Authorization="Bearer $cashToken"} -TimeoutSec 3 -MaximumRedirection 0
        if ($cash.PSObject.Properties.Name -notcontains 'pending' -or $cash.pending -ne 0 -or $cash.balanceConflict) {
            throw 'Cash monitor has pending records or cannot confirm the queue.'
        }
    }
}
function Assert-SoftwareIdle {
    if ((Invoke-DiagnosticAdb @('shell','ps')) -match '\s(?:com\.tcn\.vending|vn\.tcn\.vending(?:\.motortest|\.shelfcheck)?)(?::\S+)?\s*$') {
        throw 'Vending software is still running. Use the approved local maintenance procedure.'
    }
    $disabled = @(Invoke-DiagnosticAdb @('shell','pm list packages -d') | ForEach-Object { $_.Trim() })
    foreach ($package in 'vn.tcn.vending','vn.tcn.vending.motortest','vn.tcn.vending.shelfcheck') {
        if ($disabled -notcontains "package:$package") { throw "Vending package isolation could not be proved for $package." }
    }
    $enabled = @(Invoke-DiagnosticAdb @('shell','pm list packages -e'))
    if (-not ($enabled -match '^package:vn\.tcn\.diagnostic\s*$') -or $enabled -match '^package:com\.tcn\.vending\s*$') {
        throw 'Diagnostic must be enabled and stock vending must stay isolated.'
    }
}
function Get-Uptime {
    $line = (Invoke-DiagnosticAdb @('shell','cat /proc/uptime') | Out-String).Trim()
    if ($line -notmatch '^(\d+)\.(\d{2})\s') { throw 'Cannot verify device uptime.' }
    return [long]$Matches[1] * 100 + [int]$Matches[2]
}

$nonce = [Guid]::NewGuid().ToString('N')
$guard = $UartGuardPath
$remoteReport = "/data/data/vn.tcn.diagnostic/files/common-cash-$nonce.txt"
$claimed = $false
$ownsFiles = $false
$completed = $false
$trace = @()
try {
    Assert-DiagnosticDevice
    $uptime = Get-Uptime
    Log "MODE APPROVED_READ_ONLY UPTIME_CENTISECONDS $uptime"
    Assert-SoftwareIdle
    Assert-NoTransactions
    Record-UartCounters 'BEFORE_OPEN'
    Initialize-UartAudit
    $baseline = @(Get-UartAudit)
    Log ($baseline -join [Environment]::NewLine)
    if ($baseline -match '^HOLDER 1 |^STOCK ' -or ($activeDiscovery -and $baseline -match '^HOLDER 2 ')) {
        throw 'A reserved UART has an owner.'
    }
    $claim = @(Invoke-DiagnosticAdb @('shell', "mkdir $guard/active && echo CASH_GUARD_READY"))
    if (-not ($claim -match '^CASH_GUARD_READY$')) { throw 'Another maintenance session owns the guard.' }
    $claimed = $true
    $clean = @(Invoke-DiagnosticAdb @('shell', "if [ ! -e $guard/lease ] && [ ! -e $guard/cash-lease ] && [ ! -e $guard/cash-run ] && [ ! -e $guard/motor-arm ]; then echo CASH_GUARD_CLEAN; fi"))
    if (-not ($clean -match '^CASH_GUARD_CLEAN$')) { throw 'An earlier authorization or motor test file still exists.' }
    $ownsFiles = $true
    if ($UseLocalAdmin) {
        $screen = @(Invoke-DiagnosticAdb @('shell','dumpsys','activity','activities') |
            Where-Object { $_ -match 'mResumedActivity.*vn\.tcn\.diagnostic/\.(CommonCashDiagnosticsActivity)\b' })
        if (!$screen.Count) { throw 'Open the matching cash action from Local Admin before starting the supervisor.' }
    } else {
        $start = @(Invoke-DiagnosticAdb @('shell','am','start','-W','-n','vn.tcn.diagnostic/.CommonCashDiagnosticsActivity'))
        if (-not ($start -match '^Status: ok\s*$')) { throw 'Could not open the Diagnostic screen.' }
    }
    $diagnosticPid = Get-DiagnosticPid
    $startTicks = Get-ProcessStartTicks $diagnosticPid
    $marker = @(Invoke-DiagnosticAdb @('shell', "(umask 022; echo '$nonce $Timeout $BaselineSeconds $QueryMode' > $guard/cash-run.$nonce) && mv $guard/cash-run.$nonce $guard/cash-run && echo CASH_RUN_READY"))
    if (-not ($marker -match '^CASH_RUN_READY\s*$')) { throw 'Could not publish the cash maintenance request.' }
    Log 'In the Diagnostic app, press the enabled read-only query button.'
    $seenOwner = $false
    $seenBaseline = $false
    $seenTxAttempt = 0
    $seenTxAccepted = 0
    $clock = [Diagnostics.Stopwatch]::StartNew()
    $nextQueueCheck = 0
    while ($clock.Elapsed.TotalSeconds -lt (55 + 10 * $Timeout + $BaselineSeconds)) {
        $trace = @(Invoke-DiagnosticAdb @('shell', "if [ -f $remoteReport ]; then cat $remoteReport; fi"))
        $traceText = $trace -join "`n"
        if (-not $seenBaseline -and $traceText -match 'PASSIVE_BASELINE') {
            Record-UartCounters 'PASSIVE_BASELINE'
            $seenBaseline = $true
        }
        $txAttemptCount = ([regex]::Matches($traceText, 'HARDWARE TX attempted ASCII')).Count
        for ($i = $seenTxAttempt; $i -lt $txAttemptCount; $i++) { Record-UartCounters "BEFORE_TX_$($i + 1)" }
        $seenTxAttempt = $txAttemptCount
        $txAcceptedCount = ([regex]::Matches($traceText, 'TX accepted by native transport')).Count
        for ($i = $seenTxAccepted; $i -lt $txAcceptedCount; $i++) { Record-UartCounters "AFTER_TX_$($i + 1)" }
        $seenTxAccepted = $txAcceptedCount
        if ($trace -match '^SESSION_CLOSED\s*$') {
            for ($i = 1; $i -le 5; $i++) {
                Record-UartCounters "AFTER_SESSION_CLOSED_$i"
                if ($i -lt 5) { Start-Sleep -Milliseconds 1000 }
            }
            $completed = $true
            break
        }
        if ($clock.Elapsed.TotalMilliseconds -ge $nextQueueCheck) {
            Assert-SoftwareIdle
            Assert-NoTransactions
            $nextQueueCheck = $clock.Elapsed.TotalMilliseconds + 5000
        }
        if ((Get-ProcessStartTicks $diagnosticPid) -ne $startTicks) { throw 'Diagnostic process changed.' }
        $elapsed = Get-Uptime
        if ($elapsed -lt $uptime) { throw 'Uptime changed unexpectedly.' }
        $audit = @(Get-UartAudit)
        $owners = @($audit | Where-Object { $_ -match '^HOLDER 1 ' })
        if ($audit -match '^STOCK ' -or ($activeDiscovery -and $audit -match '^HOLDER 2 ') -or $owners.Count -gt 1 -or
            ($owners.Count -eq 1 -and $owners[0] -notmatch "^HOLDER 1 $diagnosticPid \d+ vn\.tcn\.diagnostic$")) {
            throw 'Exclusive UART ownership could not be verified.'
        }
        if ($owners.Count -eq 1 -and -not $seenOwner) { Log $owners[0] }
        if ($owners.Count -eq 0 -and $seenOwner) { Start-Sleep -Milliseconds 250; continue }
        $seenOwner = $owners.Count -eq 1
        $phase = if ($activeDiscovery) { 6 } else { 3 }
        if ($seenOwner -and $trace -match '^READER_PREPARED\s*$') { $phase++ }
        $expiry = $elapsed + 700
        $ready = @(Invoke-DiagnosticAdb @('shell', "(umask 022; echo '$diagnosticPid $startTicks $expiry $phase' > $guard/cash-lease.$nonce) && mv $guard/cash-lease.$nonce $guard/cash-lease && echo CASH_LEASE_READY"))
        if (-not ($ready -match '^CASH_LEASE_READY\s*$')) { throw 'Could not renew UART authorization.' }
        Start-Sleep -Milliseconds 500
    }
    if (-not $completed) { throw 'Session deadline reached; timeout does not establish device absence.' }
} catch {
    Log "STOPPED $($_.Exception.Message)"
    throw
} finally {
    if ($claimed) {
        try {
            if ($ownsFiles) {
                Invoke-DiagnosticAdb @('shell', "rm -f $guard/cash-lease $guard/cash-run $guard/cash-lease.$nonce $guard/cash-run.$nonce") | Out-Null
            }
            $close = [Diagnostics.Stopwatch]::StartNew()
            do {
                $remaining = @(Get-UartAudit | Where-Object { $_ -match '^HOLDER 1 ' })
                if (!$remaining.Count) { break }
                Start-Sleep -Milliseconds 250
            } while ($close.Elapsed.TotalSeconds -lt 9)
            if ($remaining.Count) { throw 'UART not confirmed closed; guard left in place.' }
            if ($ownsFiles) { $trace = @(Invoke-DiagnosticAdb @('shell', "if [ -f $remoteReport ]; then cat $remoteReport; fi")) }
            Invoke-DiagnosticAdb @('shell', "rmdir $guard/active") | Out-Null
        } finally {
            $trace | Add-Content -LiteralPath $report -Encoding UTF8
            if ($script:counterLog.Count) {
                $counterCsv = $report -replace '\.txt$', '-uart1-counters.csv'
                $script:counterLog | Export-Csv -LiteralPath $counterCsv -NoTypeInformation -Encoding UTF8
                Log "UART1_COUNTERS_CSV $counterCsv"
            }
            Log "REPORT $report"
        }
    }
}
