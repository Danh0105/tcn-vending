$DiagnosticPackage = 'vn.tcn.diagnostic'
$DiagnosticActivity = "$DiagnosticPackage/.DiagnosticActivity"
$DiagnosticRunner = "$DiagnosticPackage/.DiagnosticInstrumentation"

function Invoke-DiagnosticAdb {
    param([string[]]$Arguments)
    $output = & $AdbPath -s $Serial @Arguments
    if ($LASTEXITCODE -ne 0) { throw "ADB failed: $($Arguments -join ' ')" }
    return $output
}

function Assert-DiagnosticDevice {
    if (-not (Test-Path -LiteralPath $AdbPath)) { throw "ADB not found: $AdbPath" }
    if ($Serial -match '^\d{1,3}(\.\d{1,3}){3}:\d+$') {
        & $AdbPath connect $Serial | Out-Host
        if ($LASTEXITCODE -ne 0) { throw "ADB connect failed: $Serial" }
    }
    $state = (Invoke-DiagnosticAdb @('get-state') | Out-String).Trim()
    $model = (Invoke-DiagnosticAdb @('shell','getprop ro.product.model') | Out-String).Trim()
    $api = (Invoke-DiagnosticAdb @('shell','getprop ro.build.version.sdk') | Out-String).Trim()
    $abi = (Invoke-DiagnosticAdb @('shell','getprop ro.product.cpu.abi') | Out-String).Trim()
    if ($state -ne 'device' -or $model -ne 'INBOX310' -or $api -ne '17' -or $abi -ne 'armeabi-v7a') {
        throw "Unexpected device: state=$state model=$model API=$api ABI=$abi"
    }
    Write-Host "Verified $model API $api $abi at $Serial"
}

function Get-DiagnosticPid {
    $rows = Invoke-DiagnosticAdb @('shell','ps')
    $pattern = '^\s*\S+\s+(\d+)\s+.*\s' + [regex]::Escape($DiagnosticPackage) + '\s*$'
    foreach ($row in $rows) {
        if ($row -match $pattern) { return [int]$Matches[1] }
    }
    throw 'Diagnostic process is not running.'
}
