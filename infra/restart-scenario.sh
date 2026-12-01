#!/usr/bin/env bash
# Reproducible restart scenario for ticket-service and checkin-service, on a REAL Kafka broker.
#
#   1. issue tickets, scan one, revoke another;
#   2. Kafka goes down: ticket-service keeps a TicketIssued message pending in its outbox, and
#      checkin-service closes the entrance (503) once the cancellations can no longer be confirmed fresh;
#   3. both services are stopped and restarted with the SAME databases and the SAME Kafka consumer groups;
#   4. Kafka comes back: the ticket is still readable, its QR still gets 409 on a second scan, the revoked
#      ticket is still refused, the entrance reopens, and the pending message is published with its eventId.
#
# Needs: docker, curl, JDK 21+ (JAVA_HOME or java on PATH). Runs from Git Bash on Windows or any Linux/macOS
# shell. Starts its own throw-away broker (port KAFKA_PORT) and removes it at the
# end; services run as plain jars (local profile, no Config Server/Eureka) on TICKET_PORT/CHECKIN_PORT.
#   SKIP_BUILD=1 infra/restart-scenario.sh    # reuse the jars already in services/*/target
set -euo pipefail
export MSYS_NO_PATHCONV=1

ROOT=$(cd "$(dirname "$0")/.." && pwd)
KAFKA_PORT=${KAFKA_PORT:-19092}
TICKET_PORT=${TICKET_PORT:-18086}
CHECKIN_PORT=${CHECKIN_PORT:-18087}
KBIN=/opt/kafka/bin
JAVA=${JAVA_HOME:+$JAVA_HOME/bin/}java
JAR_TOOL=${JAVA_HOME:+$JAVA_HOME/bin/}jar
# Throw-away signing key for this scenario only (not a deployment secret).
export TICKET_HMAC_SECRET=restart-scenario-only-key-0123456789abcdef
# Fixed instance id: the restarted checkin-service joins the same revocation consumer group.
export TICKETFLOW_INSTANCE_ID=scenario

TEMP_ROOT=$(cd "${TMPDIR:-/tmp}" && pwd -P)
WORK=$(mktemp -d "$TEMP_ROOT/ticketflow-restart.XXXXXXXX")
BROKER=tf-restart-kafka-${WORK##*/}
JWORK=$WORK
JROOT=$ROOT # paths given to Java: Windows form under Git Bash
command -v cygpath >/dev/null && JWORK=$(cygpath -m "$WORK") && JROOT=$(cygpath -m "$ROOT")
export TICKETFLOW_DATA_DIR=$JWORK/data
FAILED=0

say() { printf '\n== %s\n' "$*"; }
check() { # check <label> <expected> <actual>
  if [ "$2" = "$3" ]; then printf '  OK    %s: %s\n' "$1" "$3"; else printf '  FAIL  %s: expected %s, got %s\n' "$1" "$2" "$3"; FAILED=1; fi
}

cleanup() {
  stop_services || true
  docker unpause "$BROKER" >/dev/null 2>&1 || true
  docker rm -f "$BROKER" >/dev/null 2>&1 || true
  case "$WORK" in
    "$TEMP_ROOT"/ticketflow-restart.*)
      if [ "$FAILED" = 0 ]; then rm -rf -- "$WORK"; else echo "Logs and databases kept in $WORK"; fi
      ;;
  esac
}
trap cleanup EXIT

# ---------------------------------------------------------------- Kafka
kafka() { docker exec -i "$BROKER" "$@"; }
produce() { # produce <topic> <key> <json>
  printf '%s|%s\n' "$2" "$3" | kafka $KBIN/kafka-console-producer.sh --bootstrap-server localhost:29092 \
    --topic "$1" --property parse.key=true --property key.separator='|'
}
confirm() {
  produce ticketflow.booking.confirmed "$1" "{\"eventId\":\"11111111-0000-0000-0000-$(printf %012d "$1")\",\"eventType\":\"BookingConfirmed\",\"eventVersion\":1,\"occurredAt\":\"2026-12-01T10:00:00Z\",\"bookingId\":$1,\"payload\":{\"eventId\":7,\"customerId\":42}}"
}
cancel() {
  produce ticketflow.booking.cancelled "$1" "{\"eventId\":\"cccccccc-0000-0000-0000-$(printf %012d "$1")\",\"eventType\":\"BookingCancelled\",\"eventVersion\":1,\"occurredAt\":\"2026-12-01T11:00:00Z\",\"bookingId\":$1,\"payload\":{\"reason\":\"scenario\"}}"
}

start_broker() {
  # Two listeners: one advertised to the services on the host, one for the CLI tools inside the container.
  docker run -d --name "$BROKER" -p "$KAFKA_PORT:9092" \
    -e KAFKA_NODE_ID=1 -e KAFKA_PROCESS_ROLES=broker,controller \
    -e KAFKA_LISTENERS=PLAINTEXT://:9092,INTERNAL://:29092,CONTROLLER://:9093 \
    -e KAFKA_ADVERTISED_LISTENERS=PLAINTEXT://localhost:$KAFKA_PORT,INTERNAL://localhost:29092 \
    -e KAFKA_LISTENER_SECURITY_PROTOCOL_MAP=CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT,INTERNAL:PLAINTEXT \
    -e KAFKA_INTER_BROKER_LISTENER_NAME=INTERNAL -e KAFKA_CONTROLLER_LISTENER_NAMES=CONTROLLER \
    -e KAFKA_CONTROLLER_QUORUM_VOTERS=1@localhost:9093 \
    -e KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR=1 -e KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR=1 \
    -e KAFKA_TRANSACTION_STATE_LOG_MIN_ISR=1 -e KAFKA_GROUP_INITIAL_REBALANCE_DELAY_MS=0 \
    apache/kafka:4.0.0 >/dev/null
  for _ in $(seq 1 30); do
    kafka $KBIN/kafka-topics.sh --bootstrap-server localhost:29092 --list >/dev/null 2>&1 && break
    sleep 2
  done
  for t in ticketflow.booking.confirmed ticketflow.booking.cancelled ticketflow.ticket.issued ticketflow.ticket.checked-in; do
    kafka $KBIN/kafka-topics.sh --bootstrap-server localhost:29092 --create --if-not-exists --topic "$t" \
      --partitions 3 --replication-factor 1 >/dev/null
  done
}

# ---------------------------------------------------------------- services
config_for() { # the service's own application.properties, without the Config Server import, + overrides
  local svc=$1 port=$2 out="$WORK/$1.properties"
  { echo "server.port=$port"; echo "spring.cloud.config.enabled=false"; echo "eureka.client.enabled=false"
    grep -v -e '^spring.config.import' -e '^spring.cloud.config' -e '^server.port' \
      "$ROOT/services/$svc/src/main/resources/application.properties"
    echo "spring.kafka.bootstrap-servers=localhost:$KAFKA_PORT"; } > "$out"
  echo "$out"
}

start_service() { # start_service <svc> <port>
  local svc=$1 port=$2 cfg
  cfg=$(config_for "$svc" "$port")
  command -v cygpath >/dev/null && cfg=$(cygpath -m "$cfg")
  "$JAVA" -jar "$JROOT/services/$svc/target/$svc-0.0.1-SNAPSHOT.jar" --spring.config.location="file:$cfg" \
    --spring.profiles.active=local >>"$WORK/$svc.log" 2>&1 &
  echo $! >"$WORK/$svc.pid"
}

wait_up() { # wait_up <port>
  for _ in $(seq 1 60); do
    curl -sf "http://localhost:$1/actuator/health" >/dev/null 2>&1 && return 0
    sleep 2
  done
  echo "service on port $1 did not start (see $WORK/*.log)"; FAILED=1; exit 1
}

start_services() {
  start_service ticket-service "$TICKET_PORT"; start_service checkin-service "$CHECKIN_PORT"
  wait_up "$TICKET_PORT"; wait_up "$CHECKIN_PORT"
}

stop_services() {
  for svc in ticket-service checkin-service; do
    [ -f "$WORK/$svc.pid" ] || continue
    kill "$(cat "$WORK/$svc.pid")" 2>/dev/null || true
    rm -f "$WORK/$svc.pid"
  done
  sleep 4
}

# ---------------------------------------------------------------- HTTP helpers
ticket_field() { # ticket_field <bookingId> <field>
  curl -s "http://localhost:$TICKET_PORT/api/tickets/$1" | sed -n "s/.*\"$2\":\"\([^\"]*\)\".*/\1/p"
}
scan() { # scan <qr>: prints "<http code> <reason>", retrying while the entrance answers 503 (max ~60 s)
  local code reason
  for _ in $(seq 1 30); do
    code=$(curl -s -o "$JWORK/scan.json" -w '%{http_code}' -H 'Content-Type: application/json' \
      -d "{\"qrPayload\":\"$1\"}" "http://localhost:$CHECKIN_PORT/api/checkins")
    [ "$code" = 503 ] || break
    sleep 2
  done
  reason=$(sed -n 's/.*"reason":"\([^"]*\)".*/\1/p' "$WORK/scan.json")
  echo "$code ${reason:--}"
}
scan_once() { # scan_once <qr>: no retry
  local code
  code=$(curl -s -o "$JWORK/scan.json" -w '%{http_code}' -H 'Content-Type: application/json' \
    -d "{\"qrPayload\":\"$1\"}" "http://localhost:$CHECKIN_PORT/api/checkins")
  echo "$code $(sed -n 's/.*"reason":"\([^"]*\)".*/\1/p' "$WORK/scan.json")"
}
wait_ticket() { # wait_ticket <bookingId> <status>
  for _ in $(seq 1 30); do [ "$(ticket_field "$1" status)" = "$2" ] && return 0; sleep 1; done
}

# ================================================================ scenario
docker info >/dev/null 2>&1 || { echo "Docker is not running: start it and retry."; exit 1; }
if [ "${SKIP_BUILD:-0}" != 1 ]; then
  say "Build"
  MVNW=./mvnw; [ -n "${WINDIR:-}" ] && MVNW=./mvnw.cmd # Git Bash: the shell wrapper does not run there
  (cd "$ROOT" && $MVNW -B -ntp -q -pl services/ticket-service,services/checkin-service -am package -DskipTests)
fi

say "Broker up, services started (data: $TICKETFLOW_DATA_DIR)"
start_broker
start_services

say "1. Issue tickets 1, 2, 4; cancel booking 2; scan ticket 1"
confirm 1; confirm 2; confirm 4
wait_ticket 1 VALID; wait_ticket 2 VALID; wait_ticket 4 VALID
QR1=$(ticket_field 1 qrPayload); QR2=$(ticket_field 2 qrPayload); QR4=$(ticket_field 4 qrPayload)
CODE1=$(ticket_field 1 code)
cancel 2
wait_ticket 2 REVOKED
sleep 3 # checkin-service consumes the same cancellation
check "ticket 2 status (ticket-service)" REVOKED "$(ticket_field 2 status)"
check "scan ticket 1" "201 -" "$(scan "$QR1")"
check "scan ticket 1 again" "409 ALREADY_CHECKED_IN" "$(scan "$QR1")"
check "scan revoked ticket 2" "409 TICKET_REVOKED" "$(scan "$QR2")"

say "2. Kafka down"
docker pause "$BROKER" >/dev/null
code=$(curl -s -o "$JWORK/issue3.json" -w '%{http_code}' -H 'Content-Type: application/json' \
  -d '{"eventId":"11111111-0000-0000-0000-000000000003","eventType":"BookingConfirmed","eventVersion":1,"occurredAt":"2026-12-01T10:00:00Z","bookingId":3,"payload":{"eventId":7,"customerId":42}}' \
  "http://localhost:$TICKET_PORT/dev/booking-confirmed")
check "ticket 3 issued while Kafka is down" 201 "$code"
echo "  (waiting 25 s: max-staleness 15 s + broker timeouts)"; sleep 25
check "scan ticket 4 while Kafka is down" "503 REVOCATIONS_NOT_READY" "$(scan_once "$QR4")"

say "3. Stop both services"
stop_services
H2_JAR=$(cd "$WORK" && "$JAR_TOOL" tf "$JROOT/services/ticket-service/target/ticket-service-0.0.1-SNAPSHOT.jar" | grep 'BOOT-INF/lib/h2-.*\.jar$')
(cd "$WORK" && "$JAR_TOOL" xf "$JROOT/services/ticket-service/target/ticket-service-0.0.1-SNAPSHOT.jar" "$H2_JAR")
H2_CP=$JWORK/$H2_JAR
PENDING=$("$JAVA" -cp "$H2_CP" org.h2.tools.Shell -url "jdbc:h2:file:$TICKETFLOW_DATA_DIR/ticket-service" \
  -user sa -password "" -sql "select event_id from outbox_events where published_at is null and message_key = '3'" \
  | grep -oE '[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}' | head -1)
check "TicketIssued of ticket 3 still pending in the database" yes "$([ -n "$PENDING" ] && echo yes || echo no)"
echo "  pending eventId: ${PENDING:-none}"

say "4. Kafka back, both services restarted on the same databases and consumer groups"
docker unpause "$BROKER" >/dev/null
start_services
check "ticket 1 still readable, same code" "$CODE1" "$(ticket_field 1 code)"
check "ticket 2 still revoked" REVOKED "$(ticket_field 2 status)"
check "second scan of ticket 1 after restart" "409 ALREADY_CHECKED_IN" "$(scan "$QR1")"
check "revoked ticket 2 after restart" "409 TICKET_REVOKED" "$(scan "$QR2")"
check "entrance reopened: scan ticket 4" "201 -" "$(scan "$QR4")"
sleep 3
ISSUED=$(kafka $KBIN/kafka-console-consumer.sh --bootstrap-server localhost:29092 --topic ticketflow.ticket.issued \
  --from-beginning --timeout-ms 5000 2>/dev/null || true)
check "TicketIssued of ticket 3 published with the pending eventId" yes \
  "$([ -n "$PENDING" ] && grep -q "\"eventId\":\"$PENDING\"" <<<"$ISSUED" && echo yes || echo no)"
echo "  consumer groups:"; kafka $KBIN/kafka-consumer-groups.sh --bootstrap-server localhost:29092 --list | sed 's/^/    /'

say "Result"
if [ "$FAILED" = 0 ]; then echo "  ALL CHECKS PASSED"; else echo "  SOME CHECKS FAILED"; exit 1; fi
