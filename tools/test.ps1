[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
& "$PSScriptRoot/build.ps1"
Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    $testSources = @(Get-ChildItem 'tests/src/main/java' -Filter '*.java' -Recurse |
        ForEach-Object FullName)
    New-Item -ItemType Directory -Force 'build/tests' | Out-Null
    # Informational stderr (e.g. javac's "uses a deprecated API" note) must not abort the build:
    # PowerShell otherwise promotes any native stderr line to a terminating error under 'Stop'.
    $ErrorActionPreference = 'Continue'
    & javac --release 7 -Xlint:all,-options -Werror -encoding UTF-8 -cp 'build/tcn-protocol.jar;build/tcn-simulator.jar' -sourcepath 'apps/android-diagnostic/src/main/java' -d build/tests @testSources
    if ($LASTEXITCODE -ne 0) { throw 'Test compilation failed.' }
    $ErrorActionPreference = 'Stop'
    & java -cp 'build/tcn-protocol.jar;build/tcn-simulator.jar;build/tests' tcn.tests.ProtocolTests
    if ($LASTEXITCODE -ne 0) { throw 'Protocol tests failed.' }
    & java -cp 'build/tcn-protocol.jar;build/tcn-simulator.jar;build/tests' tcn.tests.CashAdapterTests
    if ($LASTEXITCODE -ne 0) { throw 'Cash observation tests failed.' }
    & java -cp 'build/tcn-protocol.jar;build/tcn-simulator.jar;build/tests' tcn.tests.KeypadSalesTests
    if ($LASTEXITCODE -ne 0) { throw 'Keypad sales tests failed.' }
    & java -cp 'build/tcn-protocol.jar;build/tcn-simulator.jar;build/tests' tcn.tests.BoardPricesTests
    if ($LASTEXITCODE -ne 0) { throw 'Board price tests failed.' }
    & java -cp 'build/tcn-protocol.jar;build/tcn-simulator.jar;build/tests' tcn.tests.BoardObservationsTests
    if ($LASTEXITCODE -ne 0) { throw 'Board observation tests failed.' }
    & java -cp 'build/tcn-protocol.jar;build/tcn-simulator.jar;build/tests' tcn.tests.CheckoutTests
    if ($LASTEXITCODE -ne 0) { throw 'Checkout tests failed.' }
    & java -cp 'build/tcn-protocol.jar;build/tcn-simulator.jar;build/tests' tcn.tests.CashAcceptanceTests
    if ($LASTEXITCODE -ne 0) { throw 'Cash acceptance tests failed.' }
    & java -cp 'build/tcn-protocol.jar;build/tcn-simulator.jar;build/tests' tcn.tests.BillInfoDiagnosticsTests
    if ($LASTEXITCODE -ne 0) { throw 'Bill diagnostics tests failed.' }
    & java -cp 'build/tcn-protocol.jar;build/tcn-simulator.jar;build/tests' tcn.tests.MdbBridgeTests
    if ($LASTEXITCODE -ne 0) { throw 'TCN MDB Bridge tests failed.' }
}
finally {
    Pop-Location
}
