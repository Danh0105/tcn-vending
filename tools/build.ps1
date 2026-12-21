[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
Push-Location $repoRoot
try {
    $protocolSources = @(Get-ChildItem 'packages/tcn-protocol/src/main/java' -Filter '*.java' -Recurse |
        ForEach-Object FullName)
    $simulatorSources = @(Get-ChildItem 'packages/tcn-mock/src/main/java','apps/tcn-simulator/src/main/java' -Filter '*.java' -Recurse |
        ForEach-Object FullName)
    New-Item -ItemType Directory -Force 'build/protocol','build/simulator' | Out-Null
    # Informational stderr (e.g. javac's "uses a deprecated API" note) must not abort the build:
    # PowerShell otherwise promotes any native stderr line to a terminating error under 'Stop'.
    $ErrorActionPreference = 'Continue'
    & javac --release 7 -Xlint:all,-options -Werror -encoding UTF-8 -d build/protocol @protocolSources
    if ($LASTEXITCODE -ne 0) { throw 'Protocol SDK compilation failed.' }
    & javac --release 7 -Xlint:all,-options -Werror -encoding UTF-8 -cp build/protocol -d build/simulator @simulatorSources
    if ($LASTEXITCODE -ne 0) { throw 'Simulator compilation failed.' }
    & jar cf build/tcn-protocol.jar -C build/protocol .
    if ($LASTEXITCODE -ne 0) { throw 'SDK packaging failed.' }
    & jar cfe build/tcn-simulator.jar tcn.simulator.Main -C build/protocol . -C build/simulator .
    if ($LASTEXITCODE -ne 0) { throw 'Simulator packaging failed.' }
    Write-Output 'Built build/tcn-protocol.jar and build/tcn-simulator.jar'
}
finally {
    Pop-Location
}
