[CmdletBinding()]
param(
    [string]$AdbPath = 'C:/platform-tools/adb.exe',
    [string]$Serial = '192.168.1.176:5555',
    [string]$OutputPath = (Join-Path $PSScriptRoot '../../reports/hardware/motor-test/inventory.json'),
    [switch]$StageForDiagnostic
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/common.ps1"
. "$PSScriptRoot/uart-audit-common.ps1"
Assert-DiagnosticDevice
$owners = @(Get-UartAudit)
$stock = @($owners | Where-Object { $_ -match '^STOCK \d+ com\.tcn\.vending$' })
if ($stock.Count -ne 1 -or $stock[0] -notmatch '^STOCK (\d+) ') { throw 'Stock PID unavailable.' }
$stockPid = [int]$Matches[1]
if (-not ($owners -match "^HOLDER 1 $stockPid \d+ com\.tcn\.vending$")) { throw 'Stock does not own the primary UART.' }
$firmware = $null
$firmwareStamp = $null
$firmwareSource = 'Checksummed Common RX 31'
$slots = @{}
$dispatch = '^(\d\d-\d\d\s+\d\d:\d\d:\d\d\.\d+)\s+{0}\s+.*?commondAnalyse\(\).*?replyData:' -f $stockPid
foreach ($line in (Invoke-DiagnosticAdb @('shell','logcat -d -t 4500 -v threadtime Microlog:D *:S'))) {
    if ($line -notmatch $dispatch) { continue }
    $stamp = $Matches[1]
    if ($line -notmatch 'replyData:\s*\$\$\$(\|(?:25|31)\|[^%]*\|)([0-9]+)%%%') { continue }
    $payload = $Matches[1]
    $checksum = $Matches[2]
    $expected = 0
    foreach ($character in $payload.ToCharArray()) { $expected += [int]$character }
    if ($checksum -cne "$expected" -or $payload -match '[^\x20-\x7e]') { continue }
    $fields = $payload.Substring(1,$payload.Length - 2).Split('|')
    if ($fields[0] -eq '31' -and $fields.Count -ge 4 -and $fields[2] -match '^[0-9]{5}(\.[0-9]+)+$') {
        $firmware = $fields[2]; $firmwareStamp = $stamp
    }
    if ($fields[0] -eq '25' -and $fields.Count -ge 11 -and $fields[2] -match '^[0-9]{1,3}$' -and
        [int]$fields[2] -gt 0 -and $fields[6].Trim() -match '^([0-9]{1,3})(\.[0-9]+)?$') {
        $workStatus = [int]$Matches[1]
        $slot = [int]$fields[2]
        $slots[$slot] = [pscustomobject]@{ Slot = $slot; WorkStatus = $workStatus; AndroidTimestamp = $stamp }
    }
}
if (-not $firmware) {
    # HandlerThreadVend stores RX 31 in this exact stock preference. Read only the version field.
    $cached = Invoke-DiagnosticAdb @('shell','cat /data/data/com.tcn.vending/shared_prefs/info_config.xml') | Out-String
    if ($cached -match '<string name="Version">([0-9]{5}(\.[0-9]+)+)</string>') {
        $firmware = $Matches[1]
        $firmwareSource = 'Stock info_config/Version, populated from Common RX 31'
    }
}
if (-not $firmware -or $slots.Count -eq 0) { throw 'Missing board firmware evidence or valid RX 25 records.' }
$inventory = [pscustomobject]@{
    Serial = $Serial; StockPid = $stockPid; CapturedUtc = [DateTimeOffset]::UtcNow.ToString('o'); Firmware = $firmware
    AndroidFirmwareTimestamp = $firmwareStamp; FirmwareSource = $firmwareSource; Source = 'Stock Common RX 25, checksum verified'
    Slots = @($slots.Values | Sort-Object Slot)
}
$inventory | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath $OutputPath -Encoding UTF8
if ($StageForDiagnostic) {
    $encoded = (@($firmware) + @($inventory.Slots | ForEach-Object { "$($_.Slot) $($_.WorkStatus)" })) -join "`n"
    $temporary = [IO.Path]::GetTempFileName()
    try {
        [IO.File]::WriteAllText($temporary,$encoded + "`n",[Text.Encoding]::ASCII)
        Invoke-DiagnosticAdb @('push',$temporary,"$UartGuardPath/motor-inventory.new") | Out-Host
        $published = Invoke-DiagnosticAdb @('shell',"chmod 644 $UartGuardPath/motor-inventory.new && mv $UartGuardPath/motor-inventory.new $UartGuardPath/motor-inventory && echo INVENTORY_READY")
        if (-not ($published -match '^INVENTORY_READY\s*$')) { throw 'Diagnostic inventory was not published.' }
    } finally {
        Remove-Item -LiteralPath $temporary -Force
    }
}
Write-Host "Observed firmware $firmware; $($slots.Count) slot records. $OutputPath"
