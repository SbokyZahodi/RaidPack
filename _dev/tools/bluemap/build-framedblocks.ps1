[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$runtimeDirectory = Join-Path $PSScriptRoot '.local'
$distribution = Get-Content (Join-Path $PSScriptRoot 'distribution.json') -Raw | ConvertFrom-Json
$javaExecutable = Join-Path $runtimeDirectory ('java/' + $distribution.java.directory + '/bin/java.exe')
$blueMapJar = Join-Path $runtimeDirectory $distribution.bluemap.file
$compilerJar = Join-Path $runtimeDirectory 'ecj-3.46.0.jar'
$compilerHash = 'd0d43f8e2d7003e5efed612e2cbb5f01870043397d8f1bbe536fd9128f4fcbf7'
if (-not (Test-Path -LiteralPath $compilerJar)) {
    Invoke-WebRequest 'https://repo.maven.apache.org/maven2/org/eclipse/jdt/ecj/3.46.0/ecj-3.46.0.jar' -OutFile $compilerJar -UseBasicParsing
}
if ((Get-FileHash -LiteralPath $compilerJar -Algorithm SHA256).Hash.ToLowerInvariant() -ne $compilerHash) {
    throw 'Eclipse compiler checksum mismatch.'
}
if ((Get-FileHash -LiteralPath $blueMapJar -Algorithm SHA256).Hash.ToLowerInvariant() -ne $distribution.bluemap.sha256) {
    throw 'BlueMap checksum mismatch.'
}
$sourceDirectory = Join-Path $PSScriptRoot 'compat/framedblocks'
$buildDirectory = Join-Path $runtimeDirectory ('framedblocks-build-' + [guid]::NewGuid().ToString('N'))
$classesDirectory = Join-Path $buildDirectory 'classes'
$testsDirectory = Join-Path $buildDirectory 'tests'
New-Item -ItemType Directory -Path $classesDirectory, $testsDirectory -Force | Out-Null
try {
    $sourceFiles = @(Get-ChildItem (Join-Path $sourceDirectory 'src') -Recurse -Filter '*.java' | ForEach-Object FullName)
    & $javaExecutable -jar $compilerJar -25 -encoding UTF-8 -proc:none -warn:none -classpath $blueMapJar -d $classesDirectory @sourceFiles
    if ($LASTEXITCODE -ne 0) { throw 'FramedBlocks addon compilation failed.' }
    $testFiles = @(Get-ChildItem (Join-Path $sourceDirectory 'test') -Recurse -Filter '*.java' | ForEach-Object FullName)
    & $javaExecutable -jar $compilerJar -25 -encoding UTF-8 -proc:none -warn:none -classpath "$blueMapJar;$classesDirectory" -d $testsDirectory @testFiles
    if ($LASTEXITCODE -ne 0) { throw 'FramedBlocks addon test compilation failed.' }
    & $javaExecutable -ea -classpath "$blueMapJar;$classesDirectory;$testsDirectory" com.projecty.bluemap.FrameAddonTest
    if ($LASTEXITCODE -ne 0) { throw 'FramedBlocks addon tests failed.' }
    Copy-Item -Path (Join-Path $sourceDirectory 'resources/*') -Destination $classesDirectory -Recurse
    $packDirectory = Join-Path $runtimeDirectory 'config/packs'
    New-Item -ItemType Directory -Path $packDirectory -Force | Out-Null
    $outputJar = Join-Path $packDirectory '90-project-y-framedblocks.jar'
    $stagedJar = Join-Path $buildDirectory 'addon.jar'
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    [IO.Compression.ZipFile]::CreateFromDirectory($classesDirectory, $stagedJar)
    Copy-Item -LiteralPath $stagedJar -Destination $outputJar -Force
    Write-Host "Built and installed FramedBlocks BlueMap addon: $outputJar"
} finally {
    $resolvedBuild = [IO.Path]::GetFullPath($buildDirectory)
    $resolvedRoot = [IO.Path]::GetFullPath($runtimeDirectory) + [IO.Path]::DirectorySeparatorChar
    if (-not $resolvedBuild.StartsWith($resolvedRoot, [StringComparison]::OrdinalIgnoreCase)) { throw 'Unsafe build cleanup path.' }
    Remove-Item -LiteralPath $resolvedBuild -Recurse -Force
}
