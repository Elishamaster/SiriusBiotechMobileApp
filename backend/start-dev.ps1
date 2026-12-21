param([switch]$ConnectContentPanel)

$ErrorActionPreference = 'Stop'
if (($ConnectContentPanel -or $env:SIRIUS_CONTENT_ADMIN_CODE) -and
    [string]::IsNullOrWhiteSpace($env:SIRIUS_CONTENT_BASE_URL)) {
    throw 'Set SIRIUS_CONTENT_BASE_URL to the HTTPS address of the organizer panel before connecting.'
}
$env:NODE_ENV = 'development'
if (-not $env:HOST) { $env:HOST = '0.0.0.0' }
if (-not $env:PORT) { $env:PORT = '8080' }
$env:ALLOW_ANY_EMAIL = 'true'
$env:EXPOSE_DEV_CODES = 'true'

$nodeCommand = Get-Command node -CommandType Application -ErrorAction SilentlyContinue
if ($nodeCommand) {
    $nodeExecutable = $nodeCommand.Source
} else {
    $codexNode = Join-Path $env:USERPROFILE '.cache\codex-runtimes\codex-primary-runtime\dependencies\node\bin\node.exe'
    if (Test-Path -LiteralPath $codexNode) {
        $nodeExecutable = $codexNode
    } else {
        throw 'Node.js 24 or newer was not found. Install it from https://nodejs.org/ and reopen PowerShell.'
    }
}

$enteredCode = $ConnectContentPanel -and -not $env:SIRIUS_CONTENT_ADMIN_CODE
if ($enteredCode) {
    $code = Read-Host 'Read-only organizer code' -AsSecureString
    if ($code.Length -eq 0) { throw 'Enter a read-only organizer code or start without -ConnectContentPanel.' }
    $env:SIRIUS_CONTENT_ADMIN_CODE = [System.Net.NetworkCredential]::new('', $code).Password
    $code.Dispose()
}

try {
    & $nodeExecutable --watch "$PSScriptRoot\server.mjs"
} finally {
    if ($enteredCode) { Remove-Item Env:\SIRIUS_CONTENT_ADMIN_CODE }
}
if ($LASTEXITCODE -ne 0) {
    exit $LASTEXITCODE
}
