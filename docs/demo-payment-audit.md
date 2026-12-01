# Démonstration du paiement et de l’audit

Avec Docker Desktop démarré, exécuter depuis la racine du dépôt.

```powershell
$env:PAYMENT_MODE = 'remote'
$env:BOOKING_EVENTS_ENABLED = 'true'
$env:GATEWAY_DEMO_ROUTES_ENABLED = 'true'
docker compose -f infra/docker-compose.yml --profile full up -d --build
```

Attendre l’enregistrement des services dans Eureka. Utiliser uniquement des données fictives.

```powershell
$api = 'http://localhost:8080/api'
function Post-TicketFlow($path, $data) {
    Invoke-RestMethod -Method Post -Uri "$api/$path" -ContentType 'application/json' -Body ($data | ConvertTo-Json)
}

$event = Post-TicketFlow events @{
    title = 'Concert de démonstration'; category = 'Music'; venue = 'Salle A'; city = 'Rabat'
    startsAt = [DateTimeOffset]::UtcNow.AddDays(1).ToString('o')
    endsAt = [DateTimeOffset]::UtcNow.AddDays(1).AddHours(2).ToString('o')
    totalCapacity = 100; ticketPrice = 150
}
Post-TicketFlow "events/$($event.id)/publish" @{}

$booking = Post-TicketFlow bookings @{
    eventId = $event.id; customerId = 99; quantity = 2; unitPrice = 150
    idempotencyKey = [Guid]::NewGuid().ToString()
}
Post-TicketFlow "bookings/$($booking.id)/payment" @{ outcome = 'APPROVED' }
Post-TicketFlow "bookings/$($booking.id)/payment" @{ outcome = 'APPROVED' }
Invoke-RestMethod "$api/payments?bookingId=$($booking.id)"
Invoke-RestMethod "$api/audit?entityType=booking&entityId=$($booking.id)"
```

La réservation passe à `CONFIRMED`. Le rejeu conserve le même paiement. Après
publication Kafka, l’audit contient un `BookingConfirmed`. Sur une autre réservation,
`DECLINED` donne `PAYMENT_FAILED` et `UNAVAILABLE` laisse `PENDING_PAYMENT`.
Si le circuit de paiement distant échoue, l’appel renvoie 503 et laisse la réservation
en attente. Le mode `local` se sélectionne explicitement pour retrouver la simulation du TP.

Le résultat Feign pilote l’état de réservation. Les événements de paiement servent aux
traitements en aval. Kafka peut livrer plusieurs fois le même UUID, que l’audit déduplique.
Sous Compose, les bases H2 du catalogue, des réservations, du paiement et de l’audit
sont dans des volumes nommés. Booking retient les places dans le catalogue avec un
identifiant propre à la retenue. Le refus, l’annulation et l’expiration déclenchent une
restitution rejouable. Le catalogue récupère également les retenues orphelines à échéance.

Pour vérifier le scénario de la dernière place depuis PowerShell, lancer
`./infra/verify-payment-audit.ps1` une fois les services enregistrés dans Eureka.
Pour inclure l’expiration, démarrer Compose avec `BOOKING_HOLD_DURATION=PT20S` et
`BOOKING_SWEEP_INTERVAL=1000`, puis passer `-ExpirySeconds 40` au script.

En mode distant, l’expiration ferme la tentative auprès du service de paiement.
Si un débit simulé est déjà approuvé, la réservation est confirmée. Si le service
est injoignable, la réservation reste en attente de réconciliation. Le catalogue
et la réservation exigent un tarif d’au moins 0,01, avec deux décimales au maximum.
