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
    $services = @('frontend','config-server','discovery-server','kafka','api-gateway','customer-service',
        'event-service','booking-service','payment-service','audit-service','pricing-service',
        'ai-assistant-service','ticket-service','checkin-service','waitlist-service','notification-service')
    docker compose --env-file $envFile -f infra/docker-compose.yml -f infra/web-compose.yml --profile full --profile admission up -d --build @services
    if ($LASTEXITCODE) { throw 'Docker Compose failed.' }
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
    if (!$NoSeed -and !$events.content) {
        $start = [DateTimeOffset]::UtcNow.AddDays(5)
        $body = @{
            title='Rabat Sessions'; description='Une soirée de musique live à Rabat.'
            city='Rabat'; venue='Salle de concert'; category='Music'
            startsAt=$start.ToString('o'); endsAt=$start.AddHours(2).ToString('o')
            totalCapacity=30; ticketPrice=120
        } | ConvertTo-Json
        $event = Invoke-RestMethod "$base/api/events" -Method Post -ContentType 'application/json' -Body $body -TimeoutSec 10
        Invoke-RestMethod "$base/api/events/$($event.id)/publish" -Method Post -ContentType 'application/json' -Body '{}' -TimeoutSec 10 | Out-Null
    }
    Write-Output "TicketFlow est disponible sur $base"
} finally {
    Pop-Location
}
