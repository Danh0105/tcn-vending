[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Serial,
    [Parameter(Mandatory)][string]$ServerUrl,
    [string]$DeviceId = 'inbox310-1',
    [string]$Adb = (Join-Path $env:LOCALAPPDATA 'Android/Sdk/platform-tools/adb.exe')
)
$ErrorActionPreference = 'Stop'
$url = [uri]$ServerUrl
if (-not $url.IsAbsoluteUri -or $url.Scheme -notin @('http','https') -or $url.UserInfo -or
        $url.Query -or $url.Fragment -or $DeviceId -notmatch '^[A-Za-z0-9][A-Za-z0-9_-]{0,79}$') {
    throw 'Invalid monitoring URL or device ID.'
}
$model = ((& $Adb -s $Serial shell getprop ro.product.model) -join '').Trim()
if ($LASTEXITCODE -ne 0 -or $model -ne 'INBOX310') { throw 'INBOX310 is not connected.' }
$monitorDir = Join-Path $env:LOCALAPPDATA 'TCN-Vending/cash-monitor'
$apps = @(
    @{ package = 'vn.tcn.admin'; token = 'cash-admin.token' },
    @{ package = 'vn.tcn.vending'; token = 'watch.token' }
)

foreach ($app in $apps) {
    $package = $app.package
    $identity = & $Adb -s $Serial shell dumpsys package $package | Select-String '\buserId=(\d+)' | Select-Object -First 1
    if (-not $identity) { throw "Package not installed: $package" }
    $uid = $identity.Matches[0].Groups[1].Value
    $token = [IO.File]::ReadAllText((Join-Path $monitorDir $app.token)).Trim()
    if ($token -notmatch '^[a-f0-9]{64}$') { throw 'Monitoring token file is not valid.' }
    $suffix = [Guid]::NewGuid().ToString('N')
    $scratch = Join-Path $monitorDir "$suffix.xml"
    $remote = "/data/local/tmp/tcn-monitor-$suffix"
    $prefs = "/data/data/$package/shared_prefs"
    $xml = '<map><string name="server">' + [Security.SecurityElement]::Escape($ServerUrl) +
        '</string><string name="device">' + $DeviceId + '</string><string name="token">' + $token + '</string></map>'
    try {
        [IO.File]::WriteAllText($scratch, $xml, (New-Object System.Text.UTF8Encoding($false)))
        $created = & $Adb -s $Serial shell "umask 077; mkdir $remote && echo TCN_READY"
        if (($created -join '').Trim() -ne 'TCN_READY') { throw 'Could not create device staging directory.' }
        & $Adb -s $Serial push $scratch "$remote/settings.xml" | Out-Null
        if ($LASTEXITCODE -ne 0) { throw 'Could not copy monitoring settings.' }
        $install = "umask 077; if [ ! -d $prefs ]; then mkdir $prefs && chown ${uid}:${uid} $prefs || exit 1; fi; " +
            "cat $remote/settings.xml > $prefs/cash-monitor.xml.new && " +
            "chown ${uid}:${uid} $prefs/cash-monitor.xml.new && chmod 600 $prefs/cash-monitor.xml.new && " +
            "mv $prefs/cash-monitor.xml.new $prefs/cash-monitor.xml && echo TCN_CONFIGURED"
        $result = & $Adb -s $Serial shell $install
        if (($result -join '').Trim() -ne 'TCN_CONFIGURED') { throw "Could not save $package settings." }
        Write-Output "Prefilled monitoring settings for $package"
    } finally {
        & $Adb -s $Serial shell "rm -f $remote/settings.xml; rmdir $remote" 2>$null | Out-Null
        if (Test-Path -LiteralPath $scratch) { Remove-Item -LiteralPath $scratch }
    }
}
