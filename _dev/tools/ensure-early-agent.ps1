param(
    [Parameter(Mandatory = $true)]
    [string]$InstancePath,
    [Parameter(Mandatory = $true)]
    [string]$AgentJar
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

# Wires the Project Y early-loading agent into the Prism instance:
# copies the agent jar next to the instance and merges a -javaagent entry
# into instance.cfg JvmArgs (other JVM args are preserved). Idempotent.
# Run Prism closed: the launcher rewrites instance.cfg while it is open.
#
# Keep the argument relative to Minecraft's working directory. Absolute paths
# contain the instance name's spaces, whose quotes Prism drops when rewriting
# instance.cfg, making the JVM interpret the first path fragment as a class.

if (-not (Test-Path -LiteralPath $AgentJar -PathType Leaf)) {
    throw "Agent jar not found: $AgentJar"
}

$launcher = Get-Process -Name 'prismlauncher' -ErrorAction SilentlyContinue
if ($null -ne $launcher) {
    throw 'Prism Launcher is running. Close Minecraft and Prism before installing the early agent.'
}

$agentDir = Join-Path $InstancePath 'minecraft\project-y-agent'
if (-not (Test-Path -LiteralPath $agentDir -PathType Container)) {
    New-Item -ItemType Directory -Path $agentDir | Out-Null
}
$agentDest = Join-Path $agentDir 'project-y-early-agent.jar'
Copy-Item -LiteralPath $AgentJar -Destination $agentDest -Force
Write-Output "Agent copied to $agentDest"

$cfgPath = Join-Path $InstancePath 'instance.cfg'
if (-not (Test-Path -LiteralPath $cfgPath -PathType Leaf)) {
    throw "instance.cfg not found: $cfgPath"
}

$raw = [System.IO.File]::ReadAllBytes($cfgPath)
$hasBom = $raw.Length -ge 3 -and $raw[0] -eq 0xEF -and $raw[1] -eq 0xBB -and $raw[2] -eq 0xBF
$encoding = New-Object System.Text.UTF8Encoding($false)
$lines = [System.IO.File]::ReadAllLines($cfgPath, [System.Text.Encoding]::UTF8)

$agentArg = '-javaagent:project-y-agent/project-y-early-agent.jar'

function Remove-AgentArgs([string]$value) {
    # Strips our -javaagent entries, including debris from the old broken
    # writer (unquoted path with spaces, split into several tokens).
    $out = $value
    $prev = $null
    while ($out -ne $prev) {
        $prev = $out
        $out = [Regex]::Replace($out, '(^|\s)-javaagent:.*?project-y-early-agent\.jar', '$1')
        $out = [Regex]::Replace($out, '^Y\s+-\s+\S*early-agent\.jar\s*', '')
        $out = [Regex]::Replace($out, '^Y\s+-\s+\S+\s+\S*project-y-early-agent\.jar\s*', '')
        $out = [Regex]::Replace($out, '^Y\s+-\s+\S*project-y-agent\S*\s+\S*project-y-early-agent\.jar\s*', '')
        $out = [Regex]::Replace($out, '(^|\s)-javaagent:"[^"]*"', '$1')
        $out = [Regex]::Replace($out, '(^|\s)-javaagent:\S+(\s+Y\s+-\s+\S*project-y-early-agent\S*)?', '$1')
        $out = [Regex]::Replace($out, '(^|\s)\S*project-y-early-agent\S*', '$1')
        $out = [Regex]::Replace($out, '\s{2,}', ' ').Trim()
    }
    return $out
}

$newLines = New-Object System.Collections.Generic.List[string]
$inGeneral = $false
$generalSeen = $false
$generalHeaderIndex = -1
$jvmArgsSeen = $false
$overrideSeen = $false
foreach ($line in $lines) {
    $trimmed = $line.Trim()
    if ($trimmed.StartsWith('[') -and $trimmed.EndsWith(']')) {
        $inGeneral = $trimmed -eq '[General]'
        if ($inGeneral) {
            $generalSeen = $true
            $generalHeaderIndex = $newLines.Count
        }
        $newLines.Add($line)
        continue
    }
    if (-not $inGeneral) {
        # A stray JvmArgs outside [General] (e.g. under [UI] from the old
        # writer) is ignored by Prism: drop it, the [General] entry below
        # is the single source of truth.
        if ($line -match '^\s*JvmArgs\s*=') {
            continue
        }
        $newLines.Add($line)
        continue
    }
    if ($line -match '^\s*JvmArgs\s*=') {
        if (-not $jvmArgsSeen) {
            $current = $line.Substring($line.IndexOf('=') + 1)
            $cleaned = Remove-AgentArgs $current
            if ($cleaned -eq '') {
                $newLines.Add('JvmArgs=' + $agentArg)
            } else {
                $newLines.Add('JvmArgs=' + $cleaned + ' ' + $agentArg)
            }
            $jvmArgsSeen = $true
        }
        # Drop duplicate JvmArgs lines inside [General].
        continue
    } elseif ($line -match '^\s*OverrideJavaArgs\s*=') {
        if (-not $overrideSeen) {
            $newLines.Add('OverrideJavaArgs=true')
            $overrideSeen = $true
            continue
        }
    }
    $newLines.Add($line)
}

if (-not $generalSeen) {
    $newLines.Add('[General]')
    $generalHeaderIndex = $newLines.Count - 1
}
if (-not $overrideSeen) {
    $newLines.Insert($generalHeaderIndex + 1, 'OverrideJavaArgs=true')
    $generalHeaderIndex += 1
}
if (-not $jvmArgsSeen) {
    $newLines.Insert($generalHeaderIndex + 1, 'JvmArgs=' + $agentArg)
}

if ($hasBom) {
    $encoding = New-Object System.Text.UTF8Encoding($true)
}
[System.IO.File]::WriteAllLines($cfgPath, $newLines, $encoding)
Write-Output "instance.cfg updated with $agentArg"
