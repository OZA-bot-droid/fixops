$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    docker compose -f compose.yml -f compose.observability.yml config --quiet
    if ($LASTEXITCODE -ne 0) { throw 'Compose configuration invalid' }
    docker compose -f compose.yml -f compose.observability.yml up -d --build @args
    if ($LASTEXITCODE -ne 0) { throw 'Compose startup failed' }
} finally { Pop-Location }
