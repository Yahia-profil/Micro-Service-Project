#!/bin/sh
set -eu

BS="${BS:-kafka:9092}"
K=/opt/kafka/bin/kafka-topics.sh

create() {
  "$K" --bootstrap-server "$BS" --create --if-not-exists \
    --topic "$1" --partitions "$2" --replication-factor 1
}

create ticketflow.booking.confirmed 3
create ticketflow.booking.cancelled 3
create ticketflow.booking.expired 3
create ticketflow.booking.status 1
create ticketflow.payment.succeeded 3
create ticketflow.payment.failed 3
create ticketflow.ticket.issued 3
create ticketflow.ticket.checked-in 3
create ticketflow.waitlist.offer 3
create ticketflow.event.sold-out 3
create ticketflow.seat.released 3
create ticketflow.promo.redeemed 3

/opt/kafka/bin/kafka-configs.sh --bootstrap-server "$BS" \
  --entity-type topics --entity-name ticketflow.booking.status \
  --alter --add-config cleanup.policy=compact

echo "--- topics ---"
"$K" --bootstrap-server "$BS" --list
