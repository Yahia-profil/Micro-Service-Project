[CmdletBinding()]
param([string]$Base = 'http://127.0.0.1:4200', [string]$EnvFile = "$PSScriptRoot/.env.ticketflow-demo")

$ErrorActionPreference = 'Stop'
$fixtures = @(
    @{ title='Nuits électroniques'; city='Casablanca'; venue='Studio des Docks'; category='Musique'; days=7; price=180; capacity=80; description='Un DJ set en ouverture, suivi de deux lives entre house et électro.' }
    @{ title='Studio Comédie'; city='Rabat'; venue='Scène du Jardin'; category='Humour'; days=9; price=95; capacity=45; description='Quatre humoristes se succèdent pour une soirée de stand-up en français et en darija.' }
    @{ title='Regards sur la médina'; city='Fès'; venue='Galerie du Patio'; category='Exposition'; days=13; price=55; capacity=32; description='Une visite guidée de l''exposition photo consacrée aux artisans et aux ruelles de la médina.' }
    @{ title='Coupe des quartiers'; city='Tanger'; venue='Terrain de la Baie'; category='Sport'; days=16; price=70; capacity=120; description='Deux demi-finales et une finale de futsal avec les équipes locales.' }
    @{ title='Cordes sous les étoiles'; city='Marrakech'; venue='Cour des Orangers'; category='Musique'; days=20; price=150; capacity=64; description='Un quatuor à cordes et un joueur de oud partagent une scène en plein air.' }
    @{ title='Atelier photo de rue'; city='Essaouira'; venue='Maison de l''Image'; category='Atelier'; days=22; price=110; capacity=16; description='Une promenade guidée pour apprendre à cadrer, composer et photographier la ville.' }
)

$publishedTitles = (Invoke-RestMethod "$Base/api/events?size=100" -TimeoutSec 10).content.title
$pending = $fixtures | Where-Object { $_.title -notin $publishedTitles }
$line = Get-Content -LiteralPath $EnvFile | Where-Object { $_ -match '^DEMO_ADMIN_PASSWORD=' } | Select-Object -First 1
$login = @{ email = 'admin@ticketflow.test'; password = ($line -split '=', 2)[1] } | ConvertTo-Json
Invoke-RestMethod "$Base/api/session" -Method Post -ContentType 'application/json' -Body $login -SessionVariable session -TimeoutSec 10 | Out-Null
foreach ($fixture in $pending) {
    $start = [DateTimeOffset]::UtcNow.Date.AddDays($fixture.days).AddHours(18)
    $body = @{
        title = $fixture.title
        description = "$($fixture.description) Événement fictif de démonstration."
        city = $fixture.city
        venue = $fixture.venue
        category = $fixture.category
        startsAt = $start.ToString('yyyy-MM-ddTHH:mm:ssZ')
        endsAt = $start.AddHours(2).ToString('yyyy-MM-ddTHH:mm:ssZ')
        totalCapacity = $fixture.capacity
        ticketPrice = $fixture.price
    } | ConvertTo-Json
    $event = Invoke-RestMethod "$Base/api/events" -Method Post -ContentType 'application/json; charset=utf-8' -Body $body -WebSession $session -TimeoutSec 10
    Invoke-RestMethod "$Base/api/events/$($event.id)/publish" -Method Post -ContentType 'application/json' -Body '{}' -WebSession $session -TimeoutSec 10 | Out-Null
    Write-Output "Publié $($event.title)"
}

$deadline = [DateTimeOffset]::UtcNow.AddMinutes(2)
while ($true) {
    try {
        $promos = Invoke-RestMethod "$Base/api/pricing/promos" -WebSession $session -TimeoutSec 10
        break
    } catch {
        if ([DateTimeOffset]::UtcNow -ge $deadline -or $_.Exception.Response.StatusCode -in 401, 403) { throw }
        Start-Sleep -Seconds 3
    }
}
if ('DEMO10' -notin $promos.code) {
    $now = [DateTimeOffset]::UtcNow
    $promo = @{code='DEMO10'; percentage=10; validFrom=$now.AddMinutes(-1).ToString('o');
        validTo=$now.AddYears(1).ToString('o'); maxUses=100} | ConvertTo-Json
    Invoke-RestMethod "$Base/api/pricing/promos" -Method Post -ContentType 'application/json' -Body $promo -WebSession $session -TimeoutSec 10 | Out-Null
    Write-Output 'Code de démonstration créé : DEMO10'
}
