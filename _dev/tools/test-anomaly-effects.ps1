$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$moduleRoot = Join-Path $projectRoot 'mods/09-project-y-anomalies/src'
$javaRoot = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'C:\Program Files\Java\jdk-17' }
$tempRoot = [System.IO.Path]::GetTempPath()
$testOutput = Join-Path $tempRoot ('projecty-anomaly-test-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $testOutput | Out-Null
try {
    & (Join-Path $javaRoot 'bin/javac.exe') -encoding UTF-8 -d $testOutput `
        (Join-Path $projectRoot 'mods/01-project-y-core/src/main/java/com/raidpack/infection/InfectionType.java') `
        (Join-Path $moduleRoot 'main/java/com/raidpack/anomalies/AnomalyType.java') `
        (Join-Path $moduleRoot 'main/java/com/raidpack/client/AnomalyMotion.java') `
        (Join-Path $moduleRoot 'main/java/com/raidpack/client/AnomalyPresentation.java') `
        (Join-Path $moduleRoot 'main/java/com/raidpack/client/AnomalyRenderBudget.java') `
        (Join-Path $moduleRoot 'main/java/com/raidpack/client/AnomalyLiquidSurface.java') `
        (Join-Path $moduleRoot 'test/java/com/raidpack/client/AnomalyLiquidSurfaceTest.java') `
        (Join-Path $moduleRoot 'test/java/com/raidpack/client/AnomalyMotionTest.java') `
        (Join-Path $moduleRoot 'test/java/com/raidpack/client/AnomalyPresentationTest.java')
    if ($LASTEXITCODE -ne 0) { throw 'Anomaly geometry test compilation failed' }
    & (Join-Path $javaRoot 'bin/java.exe') -cp $testOutput com.raidpack.client.AnomalyMotionTest
    if ($LASTEXITCODE -ne 0) { throw 'Anomaly geometry test failed' }
    & (Join-Path $javaRoot 'bin/java.exe') -cp $testOutput com.raidpack.client.AnomalyPresentationTest
    if ($LASTEXITCODE -ne 0) { throw 'Anomaly presentation test failed' }
    & (Join-Path $javaRoot 'bin/java.exe') -cp $testOutput com.raidpack.client.AnomalyLiquidSurfaceTest
    if ($LASTEXITCODE -ne 0) { throw 'Kissel surface test failed' }
} finally {
    $resolvedOutput = (Resolve-Path -LiteralPath $testOutput).Path
    if ([System.IO.Path]::GetDirectoryName($resolvedOutput) -ne $tempRoot.TrimEnd('\')) {
        throw 'Unexpected test output directory; refusing cleanup'
    }
    Remove-Item -LiteralPath $resolvedOutput -Recurse -Force
}
