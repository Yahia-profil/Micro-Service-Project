param([string]$Gateway = 'http://localhost:8080', [int]$ExpirySeconds = 0)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http
$client = [System.Net.Http.HttpClient]::new()
$client.Timeout = [TimeSpan]::FromSeconds(15)

function Assert-Equal($actual, $expected, $scenario) {
    if ($actual -ne $expected) { throw "$scenario — attendu $expected, reçu $actual" }
}

function Start-Post($path, $data) {
    $body = [System.Net.Http.StringContent]::new(
        ($data | ConvertTo-Json -Compress), [Text.Encoding]::UTF8, 'application/json')
    $client.PostAsync("$Gateway/api/$path", $body)
}

function Read-Post($task) {
    $response = $task.GetAwaiter().GetResult()
    try {
        $text = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
        $body = if ($text) { $text | ConvertFrom-Json }
        [pscustomobject]@{ Status = [int]$response.StatusCode; Body = $body }
    } finally {
        $response.Dispose()
    }
}

function Read-Api($path) {
    $response = Invoke-RestMethod "$Gateway/api/$path" -TimeoutSec 10
    $response
}

function Wait-For($scenario, [scriptblock]$condition, [int]$seconds = 30) {
    $deadline = [DateTimeOffset]::UtcNow.AddSeconds($seconds)
    do {
        if (& $condition) { return }
        Start-Sleep -Milliseconds 500
    } while ([DateTimeOffset]::UtcNow -lt $deadline)
    throw "Délai dépassé — $scenario"
}

function New-BookingCommand($eventId) {
    @{
        eventId = $eventId; customerId = 99; quantity = 1; unitPrice = 100
        idempotencyKey = [Guid]::NewGuid().ToString()
    }
}

try {
    $event = Read-Post (Start-Post events @{
        title = 'Smoke test ' + [Guid]::NewGuid().ToString('N')
        category = 'Music'; venue = 'Test Hall'; city = 'Rabat'
        startsAt = [DateTimeOffset]::UtcNow.AddDays(1).ToString('o')
        endsAt = [DateTimeOffset]::UtcNow.AddDays(1).AddHours(2).ToString('o')
        totalCapacity = 1; ticketPrice = 100
    })
    Assert-Equal $event.Status 201 'Création événement'
    $eventId = $event.Body.id
    Assert-Equal (Read-Post (Start-Post "events/$eventId/publish" @{})).Status 200 'Publication événement'

    $commandA = New-BookingCommand $eventId
    $commandB = New-BookingCommand $eventId
    $taskA = Start-Post bookings $commandA
    $taskB = Start-Post bookings $commandB
    $a = Read-Post $taskA
    $b = Read-Post $taskB
    Assert-Equal ((@($a.Status, $b.Status) | Sort-Object) -join ',') '201,409' 'Deux demandes pour la dernière place'
    $winner = if ($a.Status -eq 201) { $a.Body } else { $b.Body }
    $winnerCommand = if ($a.Status -eq 201) { $commandA } else { $commandB }
    Assert-Equal (Read-Post (Start-Post bookings $winnerCommand)).Status 200 'Rejeu réservation'
    Assert-Equal (Read-Api "events/$eventId/availability").availableCapacity 0 'Place retenue une seule fois'

    $declined = Read-Post (Start-Post "bookings/$($winner.id)/payment" @{ outcome = 'DECLINED' })
    Assert-Equal $declined.Body.status 'PAYMENT_FAILED' 'Paiement refusé'
    Wait-For 'Place rendue après refus' { (Read-Api "events/$eventId/availability").availableCapacity -eq 1 }

    if ($ExpirySeconds -gt 0) {
        $expiring = Read-Post (Start-Post bookings (New-BookingCommand $eventId))
        Assert-Equal $expiring.Status 201 'Nouvelle retenue à expirer'
        Wait-For 'Réservation expirée' {
            (Read-Api "bookings/$($expiring.Body.id)").status -eq 'EXPIRED'
        } $ExpirySeconds
        Wait-For 'Place rendue après expiration' { (Read-Api "events/$eventId/availability").availableCapacity -eq 1 }
    }

    $booking = Read-Post (Start-Post bookings (New-BookingCommand $eventId))
    Assert-Equal $booking.Status 201 'Nouvelle réservation'
    $bookingId = $booking.Body.id
    $unavailable = Read-Post (Start-Post "bookings/$bookingId/payment" @{ outcome = 'UNAVAILABLE' })
    Assert-Equal $unavailable.Body.status 'PENDING_PAYMENT' 'Paiement indisponible'
    $payment = @{ outcome = 'APPROVED' }
    Assert-Equal (Read-Post (Start-Post "bookings/$bookingId/payment" $payment)).Body.status 'CONFIRMED' 'Paiement approuvé'
    Assert-Equal (Read-Post (Start-Post "bookings/$bookingId/payment" $payment)).Body.status 'CONFIRMED' 'Rejeu paiement'
    $approved = @(Read-Api "payments?bookingId=$bookingId" | Where-Object { $_.status -eq 'APPROVED' })
    Assert-Equal $approved.Count 1 'Un seul paiement approuvé'

    $paymentId = $approved[0].id
    Wait-For 'Trace Kafka du paiement' {
        @(Read-Api "audit?entityType=payment&entityId=$paymentId" | Where-Object type -eq 'PaymentSucceeded').Count -eq 1
    }
    Wait-For 'Trace Kafka de la réservation' {
        @(Read-Api "audit?entityType=booking&entityId=$bookingId" | Where-Object type -eq 'BookingConfirmed').Count -eq 1
    }
    Assert-Equal (Read-Api "events/$eventId/availability").availableCapacity 0 'Place conservée après confirmation'
    Assert-Equal (Read-Post (Start-Post "bookings/$bookingId/cancel" @{})).Body.status 'CANCELLED' 'Annulation'
    Wait-For 'Place rendue après annulation' { (Read-Api "events/$eventId/availability").availableCapacity -eq 1 }
    Write-Output "Parcours Docker/Kafka validé pour l’événement $eventId et la réservation $bookingId."
} finally {
    $client.Dispose()
}
