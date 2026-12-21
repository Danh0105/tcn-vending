[CmdletBinding(SupportsShouldProcess)]
param(
    [string]$AdbPath = 'C:/platform-tools/adb.exe',
    [string]$Serial = '192.168.1.176:5555',
    [Parameter(Mandatory)][ValidateRange(1,999)][int]$Slot,
    [switch]$ConfirmOneRun,
    [switch]$ConfirmSafeArea,
    [string]$Inventory = (Join-Path $PSScriptRoot '../../reports/hardware/motor-test/inventory.json')
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/common.ps1"
. "$PSScriptRoot/uart-audit-common.ps1"
if (-not $ConfirmOneRun -or -not $ConfirmSafeArea) { throw 'Operator must approve this slot, one activation, safe area and no transaction.' }
$evidence = Get-Content -LiteralPath $Inventory -Raw -Encoding UTF8 | ConvertFrom-Json
if ($evidence.Serial -ne $Serial -or $evidence.Firmware -notmatch '^[0-9]{5}(\.[0-9]+)+$' -or
    -not ($evidence.Slots | Where-Object { $_.Slot -eq $Slot -and $_.WorkStatus -eq 0 })) { throw 'Missing board evidence for this slot.' }
$digits = $evidence.Firmware.Replace('.','')
$version = 0L
if (-not [long]::TryParse($digits,[ref]$version) -or ($digits.StartsWith('16055') -and $version -le 1605522)) {
    throw 'Firmware does not support the dedicated Common motor command according to the stock branch.'
}
if (-not $PSCmdlet.ShouldProcess($Serial, "Arm one Common motor test for slot $Slot")) { return }
Assert-DiagnosticDevice
$diagnosticPid = Get-DiagnosticPid
$startTicks = Get-ProcessStartTicks $diagnosticPid
if ($startTicks -notmatch '^\d+$') { throw 'Invalid process identity.' }
$audit = @(Get-UartAudit)
$holders = @($audit | Where-Object { $_ -match '^HOLDER [12] ' })
if ($audit -match '^STOCK ' -or $holders.Count -ne 1 -or
    $holders[0] -notmatch "^HOLDER 1 $diagnosticPid \d+ vn\.tcn\.diagnostic$") {
    throw 'Diagnostic must exclusively own the primary UART with stock stopped.'
}
$lease = (Invoke-DiagnosticAdb @('shell',"cat $UartGuardPath/lease") | Out-String).Trim()
if ($lease -notmatch "^$diagnosticPid $startTicks \d+ 2$") { throw 'A post-audit query lease for this Diagnostic process is required.' }
$uptime = (Invoke-DiagnosticAdb @('shell','cat /proc/uptime') | Out-String).Trim().Split(' ')[0]
$expires = [long][Math]::Floor(100 * [double]::Parse($uptime,[Globalization.CultureInfo]::InvariantCulture)) + 3000
$status = Invoke-DiagnosticAdb @('shell',"[ -d $UartGuardPath/active ] && [ ! -e $UartGuardPath/revoke ] && (umask 022; echo '$diagnosticPid $startTicks $expires $Slot' > $UartGuardPath/motor-arm.new) && mv $UartGuardPath/motor-arm.new $UartGuardPath/motor-arm && echo MOTOR_ARMED")
if (-not ($status -match '^MOTOR_ARMED\s*$')) { throw 'Could not arm motor test.' }
Write-Output "Armed slot $Slot for Diagnostic PID $diagnosticPid for up to 30 seconds. Confirm the displayed frame in Diagnostic."
