param([string]$SdkRoot = "$env:LOCALAPPDATA/Android/Sdk", [switch]$UartReadOnly, [switch]$Price03, [switch]$PriceSync, [switch]$CancelProbe)
if ($CancelProbe -and ($PriceSync -or $Price03 -or $UartReadOnly)) { throw 'Choose one APK' }
if ($PriceSync -and ($Price03 -or $UartReadOnly)) { throw 'Choose one APK' }
if ($PriceSync) { $UartReadOnly = $true }
if ($UartReadOnly -and $Price03) { throw 'Choose one APK' }
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot/../../..").Path
$tools = "$SdkRoot/build-tools/36.0.0"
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
        if ($PriceSync) { $apk = "$root/build/tcn-universal.apk" }
        Invoke-ProbeTool "$bin/clang.exe" @("-DPRICE_SYNC=$sync",'--target=armv7a-linux-androideabi17','-std=c11','-O2','-Wall',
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
    if ($UartReadOnly) { $sources += @("$module/Shop.java","$module/Journal.java","$module/AdminPanel.java","$module/DoorLog.java","$PSScriptRoot/../src/main/java/vn/tcn/vending/AdminSession.java") }
    if ($UartReadOnly) {
        "package vn.tcn.vending.uartread; final class Mode { static final boolean SYNC = ($sync == 1); }" | Set-Content Mode.java -Encoding ascii
        $sources += 'Mode.java'
    }
    Invoke-ProbeTool javac (@('--release','7','-Xlint:-options','-encoding','UTF-8','-cp',$android,
        '-sourcepath',"$root/packages/tcn-protocol/src/main/java",'-d','classes') + $sources)
    Invoke-ProbeTool jar @('cf','probe.jar','-C','classes','.')
    Invoke-ProbeTool "$tools/d8.bat" @('--min-api','17','--lib',$android,'--output','.','probe.jar')
    $manifest = "$module/AndroidManifest.xml"
    if ($PriceSync) {
        $xml = (Get-Content -Raw -Encoding UTF8 $manifest).Replace('android:versionCode="5"','android:versionCode="10"').Replace('android:versionName="1.4"','android:versionName="1.9"').Replace('android:targetSdkVersion="17"','android:targetSdkVersion="25"')
        $xml = $xml -replace '<application android:label="[^"]+"','<application android:testOnly="false" android:label="TCN Universal"'
        $manifest = "$out/AndroidManifest.xml"
        [System.IO.File]::WriteAllText($manifest,$xml)
    }
    $link = @('link','-I',$android,'--manifest',$manifest,'-o','base.apk')
    if ($UartReadOnly) { $link += @('-A',"$module/assets") }
    if ($PriceSync) { $link += @('--rename-manifest-package','vn.tcn.vending.pricesync') }
    Invoke-ProbeTool "$tools/aapt2.exe" $link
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
