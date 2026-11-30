$ErrorActionPreference = "Stop"

$root = Split-Path -Parent $MyInvocation.MyCommand.Path

if (-not (docker ps --filter "name=^kafka$" --format "{{.Names}}")) {
    throw "Le conteneur kafka n'est pas demarre. Lancer : docker compose -f infra/docker-compose.yml up -d kafka"
}

docker cp "$root\kafka-init.sh" kafka:/tmp/kafka-init.sh
docker exec kafka sh /tmp/kafka-init.sh
