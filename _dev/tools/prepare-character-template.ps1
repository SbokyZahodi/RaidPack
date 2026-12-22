param(
    [string]$InstancePath,
    [string]$SourceWorldPath,
    [switch]$SkipPdaMap,
    [switch]$SkipModBuild,
    [string]$PdaSectors = 'changed'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if (-not $InstancePath) {
    $InstancePath = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'read-instance-path.ps1')
    if ($LASTEXITCODE -ne 0) { throw 'Cannot resolve the Prism instance.' }
}
$gamePath = Join-Path ([IO.Path]::GetFullPath($InstancePath)) 'minecraft'
if (-not $SourceWorldPath) { $SourceWorldPath = Join-Path $gamePath 'saves\projecty-world' }
$templatePath = Join-Path $gamePath 'projecty\projecty-world'
$workspacePath = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$templateSource = Join-Path $workspacePath 'mods\01-raidpack-core\src\main\java\com\raidpack\world\ProjectYCharacterTemplate.java'
$javaPath = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\java.exe' } else { Join-Path $env:ProgramFiles 'Java\jdk-17\bin\java.exe' }
if (-not (Test-Path -LiteralPath $javaPath -PathType Leaf)) { throw 'Java 17 or newer is required.' }

# The Java tool locks the source, verifies SHA-256 and publishes by directory rename.
# Existing templates are never replaced and the editable source is never deleted.
& $javaPath $templateSource ([IO.Path]::GetFullPath($SourceWorldPath)) $templatePath
if ($LASTEXITCODE -ne 0) { throw 'Character template preparation failed; the previous template and source are preserved.' }
Write-Host "Character creation now uses $templatePath independently of minecraft\saves."

if (-not $SkipPdaMap) {
    $pdaScript = Join-Path $PSScriptRoot 'build_pda_map.py'
    if (-not (Test-Path -LiteralPath $pdaScript -PathType Leaf)) {
        throw "PDA map generator not found: $pdaScript (template $templatePath was already published)."
    }
    $pyCmd = Get-Command py -ErrorAction SilentlyContinue
    $pdaArgs = @($pdaScript, '--sectors', $PdaSectors, '--world', $templatePath, '--export')
    if (-not $SkipModBuild) {
        $pdaArgs += '--build-mod'
    }
    Write-Host "Checking/updating PDA map atlas from $templatePath (--sectors $PdaSectors)..."
    if ($pyCmd) {
        & py -3 @pdaArgs
    } else {
        & python @pdaArgs
    }
    if ($LASTEXITCODE -ne 0) {
        throw "PDA map refresh or mod rebuild failed (exit code $LASTEXITCODE). Template $templatePath was already published; rerun build_pda_map.py --sectors $PdaSectors --world `"$templatePath`" --export --build-mod."
    }
}
