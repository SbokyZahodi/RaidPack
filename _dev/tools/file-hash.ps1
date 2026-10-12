function Get-ProjectYFileHash {
    param(
        [Parameter(Mandatory = $true)][string]$LiteralPath,
        [ValidateSet('SHA256', 'SHA512')][string]$Algorithm = 'SHA256'
    )
    # Use .NET directly: PSModulePath inherited from PowerShell 7 can prevent
    # Windows PowerShell 5.1 from auto-importing the Get-FileHash function.
    $hasher = if ($Algorithm -eq 'SHA512') {
        [Security.Cryptography.SHA512]::Create()
    } else {
        [Security.Cryptography.SHA256]::Create()
    }
    try {
        $stream = [IO.File]::OpenRead($LiteralPath)
        try { return [BitConverter]::ToString($hasher.ComputeHash($stream)).Replace('-', '').ToLowerInvariant() }
        finally { $stream.Dispose() }
    } finally { $hasher.Dispose() }
}
