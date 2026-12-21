[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$LanAddress,
    [int]$Port = 8098
)
$ErrorActionPreference = 'Stop'
if (-not (Get-NetIPAddress -IPAddress $LanAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue)) {
    throw "This computer does not own $LanAddress."
}
$monitorDir = Join-Path $env:LOCALAPPDATA 'TCN-Vending/cash-monitor'
New-Item -ItemType Directory -Force $monitorDir | Out-Null
$generator = [Security.Cryptography.RandomNumberGenerator]::Create()
try {
    foreach ($name in 'legacy.token','watch.token','cash-admin.token','import.token') {
        $file = Join-Path $monitorDir $name
        if (-not (Test-Path -LiteralPath $file)) {
            $bytes = New-Object byte[] 32
            $generator.GetBytes($bytes)
            [IO.File]::WriteAllText($file, [BitConverter]::ToString($bytes).Replace('-','').ToLowerInvariant())
        }
    }
} finally { $generator.Dispose() }
$env:TCN_PORT = [string]$Port
$env:TCN_BIND_HOST = $LanAddress
$env:TCN_TOKEN_FILE = Join-Path $monitorDir 'legacy.token'
$env:TCN_DATA_FILE = Join-Path $monitorDir 'unused-vend.json'
$env:TCN_CASH_HARDWARE_FILE = Join-Path $monitorDir 'hardware.json'
$env:TCN_CASH_HARDWARE_OBSERVATION = '1'
$env:TCN_CASH_MONITOR_ONLY = '1'
$env:TCN_CASH_SIMULATION = '0'
$env:TCN_CASH_CUSTOMER_TOKEN_FILE = Join-Path $monitorDir 'watch.token'
$env:TCN_CASH_ADMIN_TOKEN_FILE = Join-Path $monitorDir 'cash-admin.token'
$env:TCN_CASH_INGEST_TOKEN_FILE = Join-Path $monitorDir 'import.token'
$repo = Split-Path -Parent $PSScriptRoot
$node = (Get-Command node).Source
$start = @{
    FilePath = $node
    ArgumentList = 'apps/admin-web/server.js'
    WorkingDirectory = $repo
    WindowStyle = 'Hidden'
    PassThru = $true
    RedirectStandardOutput = "$monitorDir/server-out.log"
    RedirectStandardError = "$monitorDir/server-err.log"
}
$server = Start-Process @start
Start-Sleep -Milliseconds 650
if ($server.HasExited) { throw "Monitoring server failed to start. See $monitorDir/server-err.log." }
Write-Output ('Monitoring service PID ' + $server.Id + ' at http://' + $LanAddress + ':' + $Port)
