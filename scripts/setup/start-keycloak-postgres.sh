#!/usr/bin/env bash
set -Eeuo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
NETWORK_NAME="${NETWORK_NAME:-keycloak-network}"
POSTGRES_CONTAINER_NAME="${POSTGRES_CONTAINER_NAME:-keycloak-postgres}"
KEYCLOAK_CONTAINER_NAME="${KEYCLOAK_CONTAINER_NAME:-keycloak}"
POSTGRES_IMAGE="${POSTGRES_IMAGE:-postgres:16-alpine}"
KEYCLOAK_IMAGE="${KEYCLOAK_IMAGE:-quay.io/keycloak/keycloak:26.4.5}"
POSTGRES_DB="${POSTGRES_DB:-keycloak}"
POSTGRES_USER="${POSTGRES_USER:-keycloak}"
POSTGRES_PASSWORD="${POSTGRES_PASSWORD:-admin}"
KEYCLOAK_ADMIN_USERNAME="${KEYCLOAK_ADMIN_USERNAME:-master}"
KEYCLOAK_ADMIN_PASSWORD="${KEYCLOAK_ADMIN_PASSWORD:-admin}"
AUTHTEST_ANA_USERNAME="${AUTHTEST_ANA_USERNAME:-ana}"
AUTHTEST_ANA_PASSWORD="${AUTHTEST_ANA_PASSWORD:-anapass}"
AUTHTEST_BERNARDO_USERNAME="${AUTHTEST_BERNARDO_USERNAME:-bernardo}"
AUTHTEST_BERNARDO_PASSWORD="${AUTHTEST_BERNARDO_PASSWORD:-bernardopass}"
AUTHTEST_CLARICE_USERNAME="${AUTHTEST_CLARICE_USERNAME:-clarice}"
AUTHTEST_CLARICE_PASSWORD="${AUTHTEST_CLARICE_PASSWORD:-claricepass}"
AUTHTEST_DAVI_USERNAME="${AUTHTEST_DAVI_USERNAME:-davi}"
AUTHTEST_DAVI_PASSWORD="${AUTHTEST_DAVI_PASSWORD:-davipass}"
AUTHTEST_ESTER_USERNAME="${AUTHTEST_ESTER_USERNAME:-ester}"
AUTHTEST_ESTER_PASSWORD="${AUTHTEST_ESTER_PASSWORD:-esterpass}"
AUTHTEST_GABRIEL_USERNAME="${AUTHTEST_GABRIEL_USERNAME:-gabriel}"
AUTHTEST_GABRIEL_PASSWORD="${AUTHTEST_GABRIEL_PASSWORD:-gabrielpass}"
KEYCLOAK_REALM="${KEYCLOAK_REALM:-authtest}"
KEYCLOAK_PORT="${KEYCLOAK_PORT:-8080}"
KEYCLOAK_MANAGEMENT_PORT="${KEYCLOAK_MANAGEMENT_PORT:-9000}"

: "${POSTGRES_PASSWORD:?Set POSTGRES_PASSWORD before running this script}"
: "${KEYCLOAK_ADMIN_PASSWORD:?Set KEYCLOAK_ADMIN_PASSWORD before running this script}"
test_usernames=(
  "$AUTHTEST_ANA_USERNAME"
  "$AUTHTEST_BERNARDO_USERNAME"
  "$AUTHTEST_CLARICE_USERNAME"
  "$AUTHTEST_DAVI_USERNAME"
  "$AUTHTEST_ESTER_USERNAME"
  "$AUTHTEST_GABRIEL_USERNAME"
)
for ((index = 0; index < ${#test_usernames[@]}; index++)); do
  for ((other = index + 1; other < ${#test_usernames[@]}; other++)); do
    if [[ "${test_usernames[index]}" == "${test_usernames[other]}" ]]; then
      echo "The Keycloak test users must have different usernames." >&2
      exit 1
    fi
  done
done

for command in docker curl; do
  if ! command -v "$command" >/dev/null 2>&1; then
    echo "Required command not found: $command" >&2
    exit 1
  fi
done

docker info >/dev/null

for container_name in "$POSTGRES_CONTAINER_NAME" "$KEYCLOAK_CONTAINER_NAME"; do
  if docker container inspect "$container_name" >/dev/null 2>&1; then
    echo "Container '$container_name' already exists; remove or rename it before running setup." >&2
    exit 1
  fi
done

if ! docker network inspect "$NETWORK_NAME" >/dev/null 2>&1; then
  docker network create "$NETWORK_NAME" >/dev/null
fi

docker run --detach \
  --name "$POSTGRES_CONTAINER_NAME" \
  --network "$NETWORK_NAME" \
  --restart unless-stopped \
  --health-cmd 'pg_isready -U "$POSTGRES_USER" -d "$POSTGRES_DB"' \
  --health-interval 5s \
  --health-timeout 5s \
  --health-retries 20 \
  --health-start-period 10s \
  --volume "${POSTGRES_CONTAINER_NAME}_data:/var/lib/postgresql/data" \
  --env POSTGRES_DB="$POSTGRES_DB" \
  --env POSTGRES_USER="$POSTGRES_USER" \
  --env POSTGRES_PASSWORD="$POSTGRES_PASSWORD" \
  "$POSTGRES_IMAGE" >/dev/null

echo "Waiting for PostgreSQL..."
for ((attempt = 0; attempt < 60; attempt++)); do
  health_status="$(docker inspect --format '{{.State.Health.Status}}' "$POSTGRES_CONTAINER_NAME")"
  if [[ "$health_status" == "healthy" ]]; then
    break
  fi
  if [[ "$health_status" == "unhealthy" ]]; then
    docker logs "$POSTGRES_CONTAINER_NAME" >&2
    echo "PostgreSQL did not become healthy." >&2
    exit 1
  fi
  sleep 2
done

if [[ "$health_status" != "healthy" ]]; then
  docker logs "$POSTGRES_CONTAINER_NAME" >&2
  echo "Timed out waiting for PostgreSQL." >&2
  exit 1
fi

docker exec -i "$POSTGRES_CONTAINER_NAME" \
  psql --set ON_ERROR_STOP=1 \
  --set="ana_username=$AUTHTEST_ANA_USERNAME" \
  --set="bernardo_username=$AUTHTEST_BERNARDO_USERNAME" \
  --set="clarice_username=$AUTHTEST_CLARICE_USERNAME" \
  --set="davi_username=$AUTHTEST_DAVI_USERNAME" \
  --set="ester_username=$AUTHTEST_ESTER_USERNAME" \
  --set="gabriel_username=$AUTHTEST_GABRIEL_USERNAME" \
  --username="$POSTGRES_USER" --dbname="$POSTGRES_DB" \
  --file="$SCRIPT_DIR/database/base-objects.sql"

docker run --detach \
  --name "$KEYCLOAK_CONTAINER_NAME" \
  --network "$NETWORK_NAME" \
  --restart unless-stopped \
  --publish "${KEYCLOAK_PORT}:8080" \
  --publish "${KEYCLOAK_MANAGEMENT_PORT}:9000" \
  --volume "${KEYCLOAK_CONTAINER_NAME}_data:/opt/keycloak/data" \
  --env KC_DB=postgres \
  --env KC_DB_URL="jdbc:postgresql://${POSTGRES_CONTAINER_NAME}:5432/${POSTGRES_DB}" \
  --env KC_DB_USERNAME="$POSTGRES_USER" \
  --env KC_DB_PASSWORD="$POSTGRES_PASSWORD" \
  --env KC_HEALTH_ENABLED=true \
  --env KC_BOOTSTRAP_ADMIN_USERNAME="$KEYCLOAK_ADMIN_USERNAME" \
  --env KC_BOOTSTRAP_ADMIN_PASSWORD="$KEYCLOAK_ADMIN_PASSWORD" \
  "$KEYCLOAK_IMAGE" \
  start-dev --http-port=8080 >/dev/null

echo "Waiting for Keycloak..."
for ((attempt = 0; attempt < 90; attempt++)); do
  if curl --fail --silent \
    "http://127.0.0.1:${KEYCLOAK_MANAGEMENT_PORT}/health/ready" >/dev/null; then
    break
  fi
  if [[ "$(docker inspect --format '{{.State.Running}}' "$KEYCLOAK_CONTAINER_NAME")" != "true" ]]; then
    docker logs "$KEYCLOAK_CONTAINER_NAME" >&2
    echo "Keycloak stopped before becoming ready." >&2
    exit 1
  fi
  sleep 2
done

if ! curl --fail --silent \
  "http://127.0.0.1:${KEYCLOAK_MANAGEMENT_PORT}/health/ready" >/dev/null; then
  docker logs "$KEYCLOAK_CONTAINER_NAME" >&2
  echo "Timed out waiting for Keycloak." >&2
  exit 1
fi

docker exec "$KEYCLOAK_CONTAINER_NAME" \
  /opt/keycloak/bin/kcadm.sh config credentials \
  --server http://localhost:8080 \
  --realm master \
  --user "$KEYCLOAK_ADMIN_USERNAME" \
  --password "$KEYCLOAK_ADMIN_PASSWORD" >/dev/null

docker exec "$KEYCLOAK_CONTAINER_NAME" \
  /opt/keycloak/bin/kcadm.sh create realms \
  -s "realm=${KEYCLOAK_REALM}" \
  -s enabled=true >/dev/null

for role in veiculo.get; do
  docker exec "$KEYCLOAK_CONTAINER_NAME" \
    /opt/keycloak/bin/kcadm.sh create roles \
    -r "$KEYCLOAK_REALM" \
    -s "name=${role}" >/dev/null
done

create_test_user() {
  local username="$1"
  local password="$2"
  local email="$3"
  local first_name="$4"
  local last_name="$5"
  shift 5
  local roles=("$@")

  docker exec "$KEYCLOAK_CONTAINER_NAME" \
    /opt/keycloak/bin/kcadm.sh create users \
    -r "$KEYCLOAK_REALM" \
    -s "username=${username}" \
    -s "email=${email}" \
    -s "firstName=${first_name}" \
    -s "lastName=${last_name}" \
    -s emailVerified=true \
    -s enabled=true >/dev/null

  docker exec "$KEYCLOAK_CONTAINER_NAME" \
    /opt/keycloak/bin/kcadm.sh set-password \
    -r "$KEYCLOAK_REALM" \
    --username "$username" \
    --new-password "$password" >/dev/null

  for role in "${roles[@]}"; do
    docker exec "$KEYCLOAK_CONTAINER_NAME" \
      /opt/keycloak/bin/kcadm.sh add-roles \
      -r "$KEYCLOAK_REALM" \
      --uusername "$username" \
      --rolename "$role" >/dev/null
  done
}

create_test_user "$AUTHTEST_ANA_USERNAME" "$AUTHTEST_ANA_PASSWORD" \
  ana@example.test Ana User veiculo.get
create_test_user "$AUTHTEST_BERNARDO_USERNAME" "$AUTHTEST_BERNARDO_PASSWORD" \
  bernardo@example.test Bernardo User veiculo.get
create_test_user "$AUTHTEST_CLARICE_USERNAME" "$AUTHTEST_CLARICE_PASSWORD" \
  clarice@example.test Clarice User veiculo.get
create_test_user "$AUTHTEST_DAVI_USERNAME" "$AUTHTEST_DAVI_PASSWORD" \
  davi@example.test Davi User veiculo.get
create_test_user "$AUTHTEST_ESTER_USERNAME" "$AUTHTEST_ESTER_PASSWORD" \
  ester@example.test Ester User veiculo.get
create_test_user "$AUTHTEST_GABRIEL_USERNAME" "$AUTHTEST_GABRIEL_PASSWORD" \
  gabriel@example.test Gabriel User veiculo.get

printf 'Keycloak is ready at http://localhost:%s\n' "$KEYCLOAK_PORT"
printf 'Admin user: %s (realm: master)\n' "$KEYCLOAK_ADMIN_USERNAME"
printf 'Test users: %s, %s, %s, %s, %s, %s (role: veiculo.get; realm: %s)\n' \
  "${test_usernames[0]}" "${test_usernames[1]}" "${test_usernames[2]}" \
  "${test_usernames[3]}" "${test_usernames[4]}" "${test_usernames[5]}" "$KEYCLOAK_REALM"
printf 'PostgreSQL container: %s (database: %s, user: %s)\n' \
  "$POSTGRES_CONTAINER_NAME" "$POSTGRES_DB" "$POSTGRES_USER"
