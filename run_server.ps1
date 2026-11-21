Set-Location -LiteralPath $PSScriptRoot
Write-Host "Starting Phone Robot AI Server in $PSScriptRoot..." -ForegroundColor Cyan
python -m server
