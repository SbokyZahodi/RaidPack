$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$moduleRoot = Join-Path $projectRoot 'mods/09-project-y-anomalies/src'
$javaRoot = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'C:\Program Files\Java\jdk-17' }
$tempRoot = [System.IO.Path]::GetTempPath()
$testOutput = Join-Path $tempRoot ('projecty-anomaly-test-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $testOutput | Out-Null
try {
    & (Join-Path $javaRoot 'bin/javac.exe') -encoding UTF-8 -d $testOutput `
        (Join-Path $moduleRoot 'main/java/com/example/examplemod/anomalies/AnomalyType.java') `
        (Join-Path $moduleRoot 'main/java/com/example/examplemod/client/AnomalyMotion.java') `
        (Join-Path $moduleRoot 'test/java/com/example/examplemod/client/AnomalyMotionTest.java')
    if ($LASTEXITCODE -ne 0) { throw 'Anomaly geometry test compilation failed' }
    & (Join-Path $javaRoot 'bin/java.exe') -cp $testOutput com.example.examplemod.client.AnomalyMotionTest
    if ($LASTEXITCODE -ne 0) { throw 'Anomaly geometry test failed' }
} finally {
    $resolvedOutput = (Resolve-Path -LiteralPath $testOutput).Path
    if ([System.IO.Path]::GetDirectoryName($resolvedOutput) -ne $tempRoot.TrimEnd('\')) {
        throw 'Unexpected test output directory; refusing cleanup'
    }
    Remove-Item -LiteralPath $resolvedOutput -Recurse -Force
}
