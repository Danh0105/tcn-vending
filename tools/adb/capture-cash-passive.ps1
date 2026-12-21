[CmdletBinding()]
param(
    [string]$Adb = (Join-Path $env:LOCALAPPDATA 'Android/Sdk/platform-tools/adb.exe'),
    [string]$Serial = '192.168.1.108:5555',
    [ValidateRange(0,60)][int]$Seconds = 30,
    [string]$OutputDirectory = (Join-Path $PSScriptRoot '../../reports/hardware/cash-payment')
)
$ErrorActionPreference = 'Stop'
$start = [DateTimeOffset]::UtcNow
$prefix = Join-Path $OutputDirectory ('capture-' + $start.ToString('yyyyMMdd-HHmmss-fff') + 'Z')
New-Item -ItemType Directory -Force $OutputDirectory | Out-Null

function Read-Device([string[]]$Command) {
    $output = & $Adb -s $Serial @Command
    if ($LASTEXITCODE -ne 0) { throw "ADB read failed: $($Command[0])" }
    $output
}

function Snapshot {
    'UTC ' + [DateTimeOffset]::UtcNow.ToString('o')
    Read-Device @('shell','dumpsys','activity','activities') | Select-String 'mResumedActivity'
    Read-Device @('shell','/data/local/tmp/tcn-diagnostic-guard/audit')
    Read-Device @('shell','cat','/proc/tty/driver/IMX-uart') | Select-String '^[12]:'
}

$before = @(Snapshot)
if ($Seconds -gt 0) { Start-Sleep -Seconds $Seconds }
$after = @(Snapshot)
$zone = Read-Device @('shell','getprop','persist.sys.timezone')
@("ADB $Serial", "Device timezone $zone", 'BEFORE') + $before + @('AFTER') + $after |
    Set-Content -Encoding UTF8 "$prefix-baseline.txt"
@(Read-Device @('logcat','-d','-v','threadtime','-s','TcnVendUart:I') |
    Where-Object { $_ -match 'TcnVendUarts*:' }) | Set-Content -Encoding UTF8 "$prefix-uart.txt"
Write-Output "$prefix-uart.txt"
