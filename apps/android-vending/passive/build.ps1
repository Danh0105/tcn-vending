param([string]$SdkRoot = "$env:LOCALAPPDATA/Android/Sdk", [switch]$UartReadOnly, [switch]$Price03,
      [switch]$PriceSync, [switch]$CancelProbe, [switch]$Kiosk, [switch]$ReaderTest,
      [string]$BuildToolsVersion = '36.0.0')
if ($Kiosk) { $PriceSync = $true }
if ($ReaderTest -and ($PriceSync -or $CancelProbe -or $Price03 -or $UartReadOnly)) { throw 'Choose one APK' }
if ($CancelProbe -and ($PriceSync -or $Price03 -or $UartReadOnly)) { throw 'Choose one APK' }
if ($PriceSync -and ($Price03 -or $UartReadOnly)) { throw 'Choose one APK' }
if ($PriceSync) { $UartReadOnly = $true }
if ($UartReadOnly -and $Price03) { throw 'Choose one APK' }
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot/../../..").Path
$tools = "$SdkRoot/build-tools/$BuildToolsVersion"
$android = "$SdkRoot/platforms/android-36/android.jar"
$out = "$root/build/passive-$([guid]::NewGuid().ToString('N'))"
New-Item -ItemType Directory "$out/classes" | Out-Null
function Invoke-ProbeTool([string]$tool, [string[]]$arguments) {
    & $tool @arguments
    if ($LASTEXITCODE) { throw "$tool failed" }
}
Push-Location $out
try {
    $module = $PSScriptRoot
    $source = 'BalanceProbe.java'
    $apk = "$root/build/tcn-passive.apk"
    if ($UartReadOnly) {
        $module = "$PSScriptRoot/../uart-readonly"
        $source = 'ReadProbe.java'
        $apk = "$root/build/tcn-uart-readonly.apk"
        $bin = "$root/build/ndk/android-ndk-r23c/toolchains/llvm/prebuilt/windows-x86_64/bin"
        New-Item -ItemType Directory 'lib/armeabi-v7a' | Out-Null
        $lib = 'lib/armeabi-v7a/libinputonly.so'
        $sync = if ($PriceSync) { 1 } else { 0 }
        if ($Kiosk) { $apk = "$root/build/tcn-universal-kiosk.apk" }
        elseif ($PriceSync) { $apk = "$root/build/tcn-universal.apk" }
        $configurePort = if ($Kiosk) { 1 } else { 0 }
        Invoke-ProbeTool "$bin/clang.exe" @("-DPRICE_SYNC=$sync","-DKIOSK=$configurePort",'--target=armv7a-linux-androideabi17','-std=c11','-O2','-Wall',
            '-Wextra','-Werror','-fPIC','-shared','-Wl,--no-undefined','-o',$lib,"$module/read.c")
        $symbols = & "$bin/llvm-nm.exe" -D --undefined-only $lib
        if ($LASTEXITCODE -or !$symbols -or (!$PriceSync -and ($symbols -match '\b(write|writev|send|tcsetattr|tcflush)\b'))) {
            throw 'Unexpected UART probe imports'
        }
        $symbols
    }
    if ($Price03) {
        $module = "$PSScriptRoot/../price03"
        $source = 'Price03.java'
        $apk = "$root/build/tcn-price03.apk"
        $bin = "$root/build/ndk/android-ndk-r23c/toolchains/llvm/prebuilt/windows-x86_64/bin"
        New-Item -ItemType Directory 'lib/armeabi-v7a' | Out-Null
        $lib = 'lib/armeabi-v7a/libprice03.so'
        Invoke-ProbeTool "$bin/clang.exe" @('--target=armv7a-linux-androideabi17','-std=c11','-O2','-Wall',
            '-Wextra','-Werror','-fPIC','-shared','-Wl,--no-undefined','-o',$lib,"$module/price.c")
    }
    if ($CancelProbe) {
        $module = "$PSScriptRoot/../cancel-probe"
        $source = 'CancelProbe.java'
        $apk = "$root/build/tcn-cancel-probe.apk"
        $bin = "$root/build/ndk/android-ndk-r23c/toolchains/llvm/prebuilt/windows-x86_64/bin"
        New-Item -ItemType Directory 'lib/armeabi-v7a' | Out-Null
        $lib = 'lib/armeabi-v7a/libcancelprobe.so'
        Invoke-ProbeTool "$bin/clang.exe" @('-DPRICE_SYNC=1','-DCANCEL_PROBE=1','--target=armv7a-linux-androideabi17',
            '-std=c11','-O2','-Wall','-Wextra','-Werror','-fPIC','-shared','-Wl,--no-undefined','-o',$lib,
            "$PSScriptRoot/../uart-readonly/read.c")
    }
    $sources = @("$module/$source")
    if ($ReaderTest) {
        $module = "$PSScriptRoot/../reader-test"
        $sources = @("$module/ReaderTest.java","$PSScriptRoot/../uart-readonly/CardReader.java")
        $apk = "$root/build/kido-reader-test.apk"
    }
    if ($Kiosk) { $sources += "$module/KioskEntry.java" }
    if ($UartReadOnly) { $sources += @("$module/SlotCatalog.java","$module/BoardSync.java","$module/Advertising.java","$module/KioskDisplay.java","$module/CardReader.java") }
    if ($UartReadOnly) { $sources += @("$module/Shop.java","$module/Journal.java","$module/AdminPanel.java","$module/DoorLog.java","$module/CheckoutFlow.java","$module/CanteenPanel.java","$module/CheckoutApi.java","$module/PaymentLedger.java","$module/PaymentSettings.java","$PSScriptRoot/../src/main/java/vn/tcn/vending/AdminSession.java") }
    if ($UartReadOnly) {
        $kioskMode = if ($Kiosk) { 'true' } else { 'false' }
        "package vn.tcn.vending.uartread; final class Mode { static final boolean SYNC = ($sync == 1); static final boolean KIOSK = $kioskMode; }" | Set-Content Mode.java -Encoding ascii
        $sources += 'Mode.java'
    }
    Invoke-ProbeTool javac (@('--release','7','-Xlint:-options','-encoding','UTF-8','-cp',$android,
        '-sourcepath',"$root/packages/tcn-protocol/src/main/java",'-d','classes') + $sources)
    Invoke-ProbeTool jar @('cf','probe.jar','-C','classes','.')
    Invoke-ProbeTool "$tools/d8.bat" @('--min-api','17','--lib',$android,'--output','.','probe.jar')
    $manifest = "$module/AndroidManifest.xml"
    if ($Kiosk) {
        $manifest = "$module/AndroidManifest.kiosk.xml"
        $icon = (Resolve-Path "$PSScriptRoot/../src/main/res/drawable-nodpi/logo_tcn.png").Path
        Invoke-ProbeTool "$tools/aapt2.exe" @('compile',$icon,'-o','icon.zip')
    } elseif ($PriceSync) {
        $xml = (Get-Content -Raw -Encoding UTF8 $manifest).Replace('android:versionCode="5"','android:versionCode="10"').Replace('android:versionName="1.4"','android:versionName="1.9"').Replace('android:targetSdkVersion="17"','android:targetSdkVersion="25"')
        $xml = $xml -replace '<application android:label="[^"]+"','<application android:testOnly="false" android:label="TCN Universal"'
        $manifest = "$out/AndroidManifest.xml"
        [System.IO.File]::WriteAllText($manifest,$xml)
    }
    $link = @('link','-I',$android,'--manifest',$manifest,'-o','base.apk')
    if ($UartReadOnly) {
        New-Item -ItemType Directory 'assets' | Out-Null
        Copy-Item -LiteralPath "$module/assets/catalog.txt" -Destination 'assets/catalog.txt'
        Copy-Item -LiteralPath "$module/assets/kiosk" -Destination 'assets/kiosk' -Recurse
        Copy-Item -LiteralPath "$PSScriptRoot/../src/main/res/raw/tcn_pay_tls.pem" -Destination 'assets/tcn_pay_tls.pem'
        $link += @('-A',"$out/assets")
    }
    if ($Kiosk) { $link += 'icon.zip' }
    elseif ($PriceSync) { $link += @('--rename-manifest-package','vn.tcn.vending.pricesync') }
    Invoke-ProbeTool "$tools/aapt2.exe" $link
    # Older Windows aapt2 emits backslashes for nested assets; AssetManager needs APK slash paths.
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    Add-Type -AssemblyName System.IO.Compression
    $archive = [System.IO.Compression.ZipFile]::Open((Join-Path $out 'base.apk'), [System.IO.Compression.ZipArchiveMode]::Update)
    try {
        foreach ($entry in @($archive.Entries)) {
            if ($entry.FullName.Contains('\')) {
                $normalized = $archive.CreateEntry($entry.FullName.Replace('\','/'))
                $inputStream = $entry.Open()
                $outputStream = $normalized.Open()
                try { $inputStream.CopyTo($outputStream) } finally { $inputStream.Dispose(); $outputStream.Dispose() }
                $entry.Delete()
            }
        }
    } finally { $archive.Dispose() }
    Invoke-ProbeTool jar @('uf','base.apk','classes.dex')
    if ($UartReadOnly -or $Price03 -or $CancelProbe) { Invoke-ProbeTool jar @('uf','base.apk',$lib) }
    Invoke-ProbeTool "$tools/zipalign.exe" @('-f','4','base.apk','aligned.apk')
    Invoke-ProbeTool "$tools/apksigner.bat" @('sign','--ks',"$PSScriptRoot/../vending-debug.jks",
        '--ks-key-alias','tcn-vending-debug','--ks-pass','pass:android','--key-pass','pass:android',
        '--v1-signing-enabled','true','--v4-signing-enabled','false','--out',$apk,'aligned.apk')
    Invoke-ProbeTool "$tools/apksigner.bat" @('verify','--min-sdk-version','17','--max-sdk-version','17',$apk)
    if ($PriceSync) { Invoke-ProbeTool "$tools/apksigner.bat" @('verify','--min-sdk-version','25','--max-sdk-version','25',$apk) }
    Invoke-ProbeTool "$tools/aapt2.exe" @('dump','permissions',$apk)
    Invoke-ProbeTool jar @('tf',$apk)
} finally { Pop-Location }
