[CmdletBinding(SupportsShouldProcess)]
param(
    [string]$AdbPath = 'C:/platform-tools/adb.exe',
    [string]$Serial = '192.168.1.29:5555',
    [string]$BaselineSummary,
    [switch]$Apply,
    [switch]$ConfirmOriginalStop,
    [switch]$WatchdogReviewed,
    [switch]$VerifiedStockResponse,
    [ValidateRange(30,180)][int]$SessionSeconds = 90
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/common.ps1"
. "$PSScriptRoot/uart-audit-common.ps1"
function Write-MaintenanceEvent([string]$Message) {
    Write-Host "$([DateTimeOffset]::UtcNow.ToString('o')) $Message"
}
if (-not $Apply) {
    Write-Output 'REVIEW ONLY. No device action.'
    Write-Output 'Requires fresh bidirectional baseline, verified stock RX, watchdog review and separate operator confirmation to stop stock.'
    Write-Output 'Apply stops only com.tcn.vending, audits UART holders and supervises a short-lived inspection/query lease.'
    Write-Output 'Run restore-original-app.ps1 after review to revoke the lease and launch stock.'
    return
}
if (-not $ConfirmOriginalStop -or -not $WatchdogReviewed -or -not $VerifiedStockResponse) {
    throw 'Separate operator approval, watchdog review, and confirmation of a verified stock response are required.'
}
if (-not $BaselineSummary) { throw 'Provide the reviewed baseline summary.' }
$baseline = Get-Content -Raw -Encoding UTF8 -LiteralPath $BaselineSummary | ConvertFrom-Json
$age = [DateTimeOffset]::UtcNow - [DateTimeOffset]::Parse($baseline.FinishedUtc)
if ($baseline.Serial -ne $Serial -or -not $baseline.OperatorConfirmedReconnect -or
    -not $baseline.StockHeldPrimary -or $baseline.Status -ne 'BIDIRECTIONAL_COUNTERS' -or
    -not $baseline.StockReceivedLog -or $baseline.ValidatedChecksumCandidates -le 0 -or
    $baseline.DurationSeconds -lt 60 -or $baseline.DurationSeconds -gt 120 -or
    $baseline.PrimaryTxDelta -le 0 -or $baseline.PrimaryRxDelta -le 0 -or
    $age.TotalMinutes -lt 0 -or $age.TotalMinutes -gt 30) {
    throw 'Maintenance blocked. A current, bidirectional stock baseline is required.'
}
if (-not $PSCmdlet.ShouldProcess($Serial, 'Stop stock app and supervise UART maintenance')) { return }
Assert-DiagnosticDevice
Initialize-UartAudit
$initial = @(Get-UartAudit)
if (-not ($initial -match '^STOCK ') -or
    -not ($initial -match '^HOLDER 1 \d+ \d+ com\.tcn\.vending(?::\S+)?$')) {
    throw 'The stock app no longer matches the baseline ownership.'
}
$diagnosticPid = Get-DiagnosticPid
$startTicks = Get-ProcessStartTicks $diagnosticPid
Write-MaintenanceEvent "Preflight Diagnostic PID=$diagnosticPid startTicks=$startTicks; $($initial -join '; ')"
$claim = Invoke-DiagnosticAdb @('shell',"mkdir $UartGuardPath/active && echo TCN_GUARD_CLAIMED")
if (-not ($claim -match '^TCN_GUARD_CLAIMED\s*$')) { throw 'A maintenance guard is already active or needs rollback.' }
try {
    Remove-UartLease
    Write-MaintenanceEvent 'Stopping stock process.'
    Invoke-DiagnosticAdb @('shell',"rm -f $UartGuardPath/revoke; am force-stop com.tcn.vending") | Out-Host
    for ($check=0; $check -lt 3; $check++) {
        Start-Sleep -Seconds 2
        $quiet = @(Get-UartAudit)
        if ($quiet -match '^STOCK |^HOLDER 1 ') { throw 'Stock auto-start or another primary UART holder detected.' }
    }
    $duration = [Diagnostics.Stopwatch]::StartNew()
    $seenDiagnostic = $false
    $announcedPhase = 0
    while ($duration.Elapsed.TotalSeconds -lt $SessionSeconds) {
        $audit = @(Get-UartAudit)
        $primary = @($audit | Where-Object { $_ -match '^HOLDER 1 ' })
        if ($audit -match '^STOCK ' -or $primary.Count -gt 1 -or
            ($primary.Count -eq 1 -and $primary[0] -notmatch "^HOLDER 1 $diagnosticPid \d+ vn\.tcn\.diagnostic$")) {
            Write-MaintenanceEvent "Ownership lost; $($audit -join '; ')"
            throw 'Primary UART ownership was lost.'
        }
        if ((Get-ProcessStartTicks $diagnosticPid) -ne $startTicks) { throw 'Diagnostic process changed.' }
        $phase = 1
        if ($primary.Count -eq 1) {
            $seenDiagnostic = $true
            $phase = 2
        } elseif ($seenDiagnostic) {
            Write-MaintenanceEvent 'Diagnostic FD closed.'
            break
        }
        $uptime = (Invoke-DiagnosticAdb @('shell','cat /proc/uptime') | Out-String).Trim().Split(' ')[0]
        $centis = [long]([Math]::Floor(100 * [double]::Parse($uptime, [Globalization.CultureInfo]::InvariantCulture))) + 550
        $published = Invoke-DiagnosticAdb @('shell',
            "if [ ! -e $UartGuardPath/revoke ]; then (umask 022; echo '$diagnosticPid $startTicks $centis $phase' > $UartGuardPath/lease.new) && mv $UartGuardPath/lease.new $UartGuardPath/lease && echo TCN_LEASE; fi")
        if (-not ($published -match '^TCN_LEASE\s*$')) { throw 'Lease publication interrupted or revoked.' }
        if ($phase -ne $announcedPhase) {
            if ($phase -eq 1) {
                Write-MaintenanceEvent "Inspect lease active for PID=$diagnosticPid. Confirm Open Hardware now."
            } else {
                Write-MaintenanceEvent "Query lease active; $($primary[0])."
            }
            $announcedPhase = $phase
        }
        Start-Sleep -Milliseconds 900
    }
    if ($duration.Elapsed.TotalSeconds -ge $SessionSeconds) {
        Write-MaintenanceEvent "Session deadline reached, Diagnostic FD observed=$seenDiagnostic."
    }
} catch {
    Write-MaintenanceEvent "Session failed: $($_.Exception.Message)"
    throw
} finally {
    try {
        Remove-UartLease
        Invoke-DiagnosticAdb @('shell',"rmdir $UartGuardPath/active") | Out-Host
        Write-MaintenanceEvent 'Lease ended. Run restore-original-app.ps1 under the approved rollback procedure.'
    } catch {
        Write-MaintenanceEvent 'Cleanup failed. Do not renew or reopen UART. After ADB recovers, confirm FD closure and run rollback.'
        throw
    }
}
