param([string]$Base = 'http://127.0.0.1:4200', [string]$KafkaContainer = 'kafka')
$ErrorActionPreference = 'Stop'

function Post($path, $data) {
    Invoke-RestMethod "$Base/api/$path" -Method Post -ContentType 'application/json' -Body ($data | ConvertTo-Json -Compress) -TimeoutSec 10
}

function Wait-For($name, [scriptblock]$check) {
    $end = [DateTimeOffset]::UtcNow.AddSeconds(100)
    do {
        try { if (& $check) { Write-Output "OK $name"; return } } catch {}
        Start-Sleep -Seconds 2
    } while ([DateTimeOffset]::UtcNow -lt $end)
    throw "Délai dépassé pour $name"
}

function Entry($id) {
    (Invoke-RestMethod "$Base/api/waitlist?eventId=$eventId" -TimeoutSec 8) |
        Where-Object id -eq $id | Select-Object -First 1
}

function OfferCount($customer) {
    @((Invoke-RestMethod "$Base/api/notifications?recipient=$customer" -TimeoutSec 8) |
        Where-Object subject -eq 'Waitlist offer').Count
}

Wait-For 'Gateway et catalogue accessibles via le frontend' {
    $null = Invoke-RestMethod "$Base/api/events" -TimeoutSec 8
    $null = Invoke-RestMethod "$Base/api/bookings" -TimeoutSec 8
    $null = Invoke-RestMethod "$Base/api/payments?bookingId=1" -TimeoutSec 8
    $null = Invoke-RestMethod "$Base/api/waitlist?eventId=1" -TimeoutSec 8
    $null = Invoke-RestMethod "$Base/api/notifications?recipient=1" -TimeoutSec 8
    return $true
}
$start = [DateTimeOffset]::UtcNow.AddDays(1)
$customerA = Get-Random -Minimum 100000 -Maximum 2000000000
$customerB = $customerA + 1
$event = Post events @{
    title = "Test file $customerA"; category = 'Music'; venue = 'Salle de test'; city = 'Rabat'
    startsAt = $start.ToString('o'); endsAt = $start.AddHours(2).ToString('o')
    totalCapacity = 1; ticketPrice = 100
}
$eventId = $event.id
Post "events/$eventId/publish" @{} | Out-Null
$first = Post waitlist @{eventId=$eventId; customerId=$customerA}
$second = Post waitlist @{eventId=$eventId; customerId=$customerB}
$booking = Post bookings @{eventId=$eventId; customerId=1; quantity=1; unitPrice=100; idempotencyKey=[guid]::NewGuid().ToString()}
Wait-For 'le paiement confirme la réservation' {
    (Post "bookings/$($booking.id)/payment" @{outcome='APPROVED'}).status -eq 'CONFIRMED'
}
Post "bookings/$($booking.id)/cancel" @{} | Out-Null

Wait-For 'la libération réelle offre une place au premier client et le notifie' {
    (Entry $first.id).status -eq 'OFFERED' -and (Entry $second.id).status -eq 'WAITING' -and
        (OfferCount $customerA) -eq 1
}
$messages = docker exec $KafkaContainer /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 --topic ticketflow.seat.released --from-beginning --timeout-ms 5000 2>$null
$release = $messages | Where-Object {
    try { ($_ | ConvertFrom-Json).payload.eventId -eq $eventId } catch { $false }
} | Select-Object -Last 1
if (!$release) { throw 'Aucun événement SeatReleased correspondant.' }
("$eventId|" + $release) | docker exec -i $KafkaContainer /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server localhost:9092 --topic ticketflow.seat.released --property parse.key=true --property 'key.separator=|'
if ($LASTEXITCODE) { throw 'Le rejeu Kafka a échoué.' }
Start-Sleep -Seconds 4
if ((Entry $second.id).status -ne 'WAITING' -or (OfferCount $customerA) -ne 1 -or (OfferCount $customerB) -ne 0) {
    throw 'Le rejeu a modifié la file ou dupliqué la notification.'
}
Write-Output 'OK aucun doublon après rejeu'
Invoke-RestMethod "$Base/api/waitlist/$($first.id)" -Method Delete -TimeoutSec 10 | Out-Null
Wait-For 'le retrait transmet une seule offre au deuxième client' {
    (Entry $second.id).status -eq 'OFFERED' -and (OfferCount $customerB) -eq 1
}
$bookingB = Post bookings @{eventId=$eventId; customerId=$customerB; quantity=1; unitPrice=100; idempotencyKey=[guid]::NewGuid().ToString()}
$result = Post "bookings/$($bookingB.id)/payment" @{outcome='APPROVED'}
if ($result.status -ne 'CONFIRMED') { throw 'Le deuxième paiement devait confirmer la réservation.' }
Wait-For 'la réservation du deuxième client convertit son offre' { (Entry $second.id).status -eq 'CONVERTED' }
