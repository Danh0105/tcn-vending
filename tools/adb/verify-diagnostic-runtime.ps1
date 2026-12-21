[CmdletBinding()]
param(
    [string]$AdbPath = 'C:/platform-tools/adb.exe',
    [string]$Serial = '192.168.1.29:5555'
)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/common.ps1"
Assert-DiagnosticDevice
$stockPattern = '^\s*\S+\s+(\d+)\s+.*\scom\.tcn\.vending\s*$'
$stockBefore = @(Invoke-DiagnosticAdb @('shell','ps') | Where-Object { $_ -match $stockPattern })

$test = Invoke-DiagnosticAdb @('shell',"am instrument -w -r $DiagnosticRunner")
$test
if (-not ($test -match 'INSTRUMENTATION_RESULT: failed=0') -or
    -not ($test -match 'PASS: \d+ Android Diagnostic test groups')) {
    throw 'Diagnostic instrumentation did not pass.'
}

function Start-DiagnosticForTest {
    $launch = Invoke-DiagnosticAdb @('shell',"am start -W -n $DiagnosticActivity")
    if (-not ($launch -match '^Status:\s+ok')) { throw 'Diagnostic Activity did not start.' }
    return Get-DiagnosticPid
}

$oldPid = Start-DiagnosticForTest
Invoke-DiagnosticAdb @('shell',"am force-stop $DiagnosticPackage") | Out-Host
$newPid = Start-DiagnosticForTest
if ($oldPid -eq $newPid) { throw 'Diagnostic process restart did not produce a new PID.' }

$focus = Invoke-DiagnosticAdb @('shell','dumpsys window windows') |
    Where-Object { $_ -match 'mCurrentFocus=' }
if (-not ($focus -match 'vn\.tcn\.diagnostic/')) { throw 'Diagnostic does not own the foreground window.' }
$fds = @(Invoke-DiagnosticAdb @('shell',"ls -l /proc/$newPid/fd"))
if (-not ($fds -match 'socket:|/data/|/dev/ashmem')) { throw 'Could not inspect diagnostic file descriptors.' }
if ($fds -match '/dev/ttymxc[0-9]+') { throw 'Diagnostic opened a physical UART.' }
$trace = Invoke-DiagnosticAdb @('shell',"ls -l /data/data/$DiagnosticPackage/files/tcn-diagnostic-mock.txt")
if (-not ($trace -match 'tcn-diagnostic-mock\.txt$') -or $trace -match 'No such file') {
    throw 'Exported MOCK log did not survive restart.'
}
$stockAfter = @(Invoke-DiagnosticAdb @('shell','ps') | Where-Object { $_ -match $stockPattern })
$beforeIds = @($stockBefore | ForEach-Object { [regex]::Match($_,$stockPattern).Groups[1].Value })
$afterIds = @($stockAfter | ForEach-Object { [regex]::Match($_,$stockPattern).Groups[1].Value })
if (($beforeIds -join ',') -ne ($afterIds -join ',')) {
    throw 'The stock process PID changed during verification.'
}
Invoke-DiagnosticAdb @('shell','pm path com.tcn.vending')
Write-Output "[PASS] Restart foreground, MOCK export persistence, UART FD audit. Diagnostic PIDs: $oldPid -> $newPid"
Write-Output "[PASS] Stock process unchanged. PID: $($afterIds -join ',')"
