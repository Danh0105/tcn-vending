param([switch]$Admin, [switch]$OfflineAdmin, [string]$Adb = 'C:\platform-tools\adb.exe')
$ErrorActionPreference = 'Stop'
$serial = '192.168.1.94:5555'
& $Adb connect $serial
if ($LASTEXITCODE -ne 0) { throw 'ADB connection failed' }
if ($OfflineAdmin) {
    if ($Admin) { throw 'Select only one admin mode.' }
    if ((& $Adb -s $serial shell getprop ro.product.model).Trim() -ne 'INBOX310') { throw 'Unexpected device' }
    if (!(& $Adb -s $serial shell dumpsys package vn.tcn.vending.pricesync | Select-String 'versionCode=(9|[1-9][0-9]+)\b')) {
        throw 'Offline admin requires TCN Universal 1.8 or newer.'
    }
    if (& $Adb -s $serial shell ps | Select-String 'vn.tcn.vending.pricesync') {
        if (& $Adb -s $serial shell dumpsys activity services vn.tcn.vending.pricesync | Select-String 'ReadProbe') {
            throw 'Close the live PriceSync session first.'
        }
    }
    & $Adb -s $serial shell am start -W -n vn.tcn.vending.pricesync/vn.tcn.vending.uartread.Shop --ez offlineAdmin true
    if ($LASTEXITCODE -ne 0) { throw 'Could not start offline admin.' }
    return
}
$session = @'
getprop ro.product.model | grep -q '^INBOX310$' || exit 1
pm path vn.tcn.vending.pricesync | grep '^package:' || exit 2
dumpsys activity activities | grep mResumedActivity | grep 'com.tcn.vending/com.tcn.background.LoginMenu' || { echo 'Open the stock admin login screen first.'; exit 3; }
restore() {
    trap - EXIT HUP INT TERM
    am force-stop vn.tcn.vending.pricesync
    am start -W -n com.tcn.vending/.MainAct
}
trap restore EXIT HUP INT TERM
am force-stop com.tcn.vending
sleep 1
if ps | grep com.tcn.vending; then exit 4; fi
if ls -l /proc/[0-9]*/fd/* 2>/dev/null | grep '/dev/ttymxc1$'; then exit 5; fi
am start -W -n vn.tcn.vending.pricesync/vn.tcn.vending.uartread.Shop --ez admin ADMIN_MODE
sleep 2
while dumpsys activity activities | grep mResumedActivity | grep -q vn.tcn.vending.pricesync; do
    sleep 2
done
'@
$mode = if ($Admin) { 'true' } else { 'false' }
& $Adb -s $serial shell ($session.Replace('ADMIN_MODE',$mode).Replace("`r",''))
if ($LASTEXITCODE -ne 0) { throw 'Price session unavailable. Check stock app and UART ownership.' }
