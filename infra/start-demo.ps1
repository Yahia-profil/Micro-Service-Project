[CmdletBinding()]
param([switch]$NoSeed)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Push-Location $root
try {
    $envFile = 'infra/.env.ticketflow-demo'
    if (!(Test-Path $envFile)) {
        @('TICKET_HMAC_SECRET', 'PRICING_REDEMPTION_TOKEN', 'PRICING_ADMIN_TOKEN') | ForEach-Object {
            "$_=$([guid]::NewGuid().ToString('N'))$([guid]::NewGuid().ToString('N'))"
        } | Set-Content -LiteralPath $envFile
    }
    foreach ($key in @('DEMO_CLIENT_PASSWORD', 'DEMO_ADMIN_PASSWORD', 'TICKETFLOW_EVENT_ADMIN_TOKEN')) {
        if (!(Select-String -Path $envFile -Pattern "^$key=" -Quiet)) {
            "$key=$([guid]::NewGuid().ToString('N'))" | Add-Content -LiteralPath $envFile
        }
    }
    $services = @('frontend','config-server','discovery-server','kafka','api-gateway','customer-service',
        'event-service','booking-service','payment-service','audit-service','pricing-service',
        'ai-assistant-service','ticket-service','checkin-service','waitlist-service','notification-service',
        'invoice-service','reporting-service')
    $compose = @('--env-file', $envFile, '-f', 'infra/docker-compose.yml', '-f', 'infra/web-compose.yml',
        '--profile', 'full', '--profile', 'admission')
    docker compose --parallel 1 @compose build @services
    if ($LASTEXITCODE) { throw 'La construction des images TicketFlow a échoué.' }
    docker compose @compose up -d --no-build @services
    if ($LASTEXITCODE) { throw 'Le démarrage des conteneurs TicketFlow a échoué.' }
    $base = 'http://127.0.0.1:4200'
    $deadline = [DateTimeOffset]::UtcNow.AddMinutes(5)
    do {
        try {
            $events = Invoke-RestMethod "$base/api/events" -TimeoutSec 5
            $ready = $true
            break
        } catch {
            Start-Sleep -Seconds 3
        }
    } while ([DateTimeOffset]::UtcNow -lt $deadline)
    if (!$ready) { throw 'Le catalogue est indisponible.' }
    if (!$NoSeed) {
        & "$PSScriptRoot/seed-catalogue.ps1" -Base $base -EnvFile (Resolve-Path $envFile).Path
    }
    Write-Output "TicketFlow est disponible sur $base"
} finally {
    Pop-Location
}
