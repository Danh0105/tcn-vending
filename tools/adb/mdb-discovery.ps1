[CmdletBinding()]
param(
    [string]$AdbPath = "$env:LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe",
    [ValidatePattern('^[0-9.]+:[0-9]+$')][string]$Serial = '192.168.1.166:5555',
    [switch]$Apply,
    [ValidateSet('/dev/ttymxc3')][string]$ApprovedPort,
    [string]$WiringEvidence,
    [switch]$Verified9600_8N1NoFlow
)

$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$guard = '/data/local/tmp/tcn-diagnostic-guard'
$reportDir = Join-Path $repo 'reports/hardware/mdb-discovery'
$started = [DateTimeOffset]::UtcNow.ToOffset([TimeSpan]::FromHours(7))
New-Item -ItemType Directory -Force -Path $reportDir | Out-Null
$report = Join-Path $reportDir ("discovery-{0}.txt" -f $started.ToString('yyyyMMdd-HHmmss'))
function Log([string]$Line) {
    Add-Content -LiteralPath $report -Value $Line -Encoding UTF8
    Write-Host $Line
}
function Adb {
    & $AdbPath -s $Serial @args
    if ($LASTEXITCODE -ne 0) { throw "ADB returned $LASTEXITCODE" }
}
function Counters {
    @(Adb shell 'for f in /proc/tty/driver/IMX-uart /proc/tty/driver/sc16is7x2; do if [ -r "$f" ]; then cat "$f"; fi; done')
}

Log "START $($started.ToString('o')) SERIAL $Serial"
try {
    if ($Apply -and (-not $ApprovedPort -or [string]::IsNullOrWhiteSpace($WiringEvidence) -or -not $Verified9600_8N1NoFlow)) {
        throw 'Need explicit operator approval and verified port wiring and serial configuration.'
    }
    $online = @(Adb get-state)
    if (-not ($online -match '^device\s*$')) { throw 'INBOX310 ADB is offline.' }
    if ((Adb shell id) -notmatch 'uid=0\(root\)') { throw 'Need root adb for complete UART ownership audit.' }
    $model = (Adb shell getprop ro.product.model | Out-String).Trim()
    if ($model -ne 'INBOX310') { throw 'Device is not INBOX310.' }
    Adb shell ls -ln /dev/ttymxc3 /dev/ttyES0 /dev/ttyES1 | ForEach-Object { Log $_ }
    Log 'DRIVER_BEFORE'
    Counters | ForEach-Object { Log $_ }
    Adb shell 'dmesg | grep -i -e sc16is -e fifo -e overrun -e ttymxc3' | Select-Object -Last 25 | ForEach-Object { Log $_ }
    if (-not $Apply) {
        Log 'CLASSIFICATION UNKNOWN (passive metadata only, no UART opened)'
        return
    }
    Log "PORT $ApprovedPort WIRING_EVIDENCE $WiringEvidence"
    $probe = Join-Path $repo 'build/tcn-mdb-probe'
    $sdk = Join-Path $repo 'build/tcn-protocol.jar'
    if (-not (Test-Path -LiteralPath $probe) -or -not (Test-Path -LiteralPath $sdk)) {
        throw 'Build the probe and protocol SDK before starting an approved query.'
    }
    $nonce = [Guid]::NewGuid().ToString('N')
    $program = "$guard/mdb-probe-$nonce"
    $marker = "$guard/mdb-approval"
    $lock = "$guard/mdb-session"
    $locked = $false
    $temporary = [IO.Path]::GetTempFileName()
    try {
        $rootGuard = (Adb shell "ls -ld $guard" | Out-String).Trim()
        if ($rootGuard -notmatch '^drwxr-xr-x\s+root\s+') { throw 'Existing guard directory is not root-owned and mode 0755.' }
        $lockState = @(Adb shell "mkdir $lock && echo MDB_LOCK")
        if (-not ($lockState -match '^MDB_LOCK\s*$')) { throw 'An MDB session already holds the UART discovery lock.' }
        $locked = $true
        Adb push $probe $program | Out-Host
        Adb shell chmod 700 $program | Out-Host
        $audit = @(Adb shell "$program audit $ApprovedPort")
        $audit | ForEach-Object { Log $_ }
        if (-not ($audit -match '^RESULT audit 0\s*$')) { throw 'Candidate has a holder or could not be audited.' }

        $activation = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
        $wait = [Diagnostics.Stopwatch]::StartNew()
        [IO.File]::WriteAllText($temporary,"$nonce $ApprovedPort $($activation + 60000)`n",[Text.Encoding]::ASCII)
        Adb push $temporary "$marker.$nonce" | Out-Null
        Adb shell "chmod 644 $marker.$nonce && mv $marker.$nonce $marker" | Out-Null
        Log 'Approve the displayed one-shot query in Android Admin within 60 seconds.'
        $selected = $false
        while ($wait.ElapsedMilliseconds -lt 60000) {
            $request = @(Adb shell 'if [ -f /data/data/vn.tcn.admin/files/mdb-query ]; then cat /data/data/vn.tcn.admin/files/mdb-query; fi')
            if (($request -join '').Trim() -ceq "$nonce $ApprovedPort") {
                $selected = $true
                break
            }
            Start-Sleep -Milliseconds 500
        }
        Adb shell "if [ -f $marker ]; then rm $marker; fi" | Out-Null
        if (-not $selected -or $wait.ElapsedMilliseconds -ge 60000) { throw 'No fresh Android Admin approval.' }
        $radio = @(& $AdbPath -s $Serial shell "$program query-paper $ApprovedPort")
        @("SESSION $nonce", $radio) | ForEach-Object { Log $_ }
        & java -cp $sdk tcn.protocol.mdb.MdbDeviceDiscovery $report | ForEach-Object { Log $_ }
        if ($LASTEXITCODE -ne 0) { throw 'Could not classify captured bytes.' }
        $wire = (@("SESSION $nonce") + @($radio | ForEach-Object { $_.TrimEnd() })) -join "`n"
        [IO.File]::WriteAllText($temporary,$wire+"`n",[Text.Encoding]::ASCII)
        Adb push $temporary "$guard/mdb-result.$nonce" | Out-Null
        Adb shell "chmod 644 $guard/mdb-result.$nonce && mv $guard/mdb-result.$nonce $guard/mdb-result.txt" | Out-Null
        Log 'DRIVER_AFTER'
        Counters | ForEach-Object { Log $_ }
    } finally {
        if ($locked) {
            try {
                Adb shell "rm -f $marker $marker.$nonce $guard/mdb-result.$nonce $program && rmdir $lock" | Out-Null
            } catch {
                Log 'Could not clean up staging. The approval nonce expires automatically.'
            }
        }
        Remove-Item -LiteralPath $temporary -Force
    }
} catch {
    Log "BLOCKED $($_.Exception.Message)"
    Log 'CLASSIFICATION UNKNOWN'
    throw
}
