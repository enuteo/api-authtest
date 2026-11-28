#!/usr/bin/env bash
set -Eeuo pipefail

KEYCLOAK_SERVER="${KEYCLOAK_SERVER:-http://keycloak:8080}"
KEYCLOAK_REALM="${KEYCLOAK_REALM:-authtest}"
KEYCLOAK_ADMIN_USERNAME="${KEYCLOAK_ADMIN_USERNAME:-master}"
KEYCLOAK_ADMIN_PASSWORD="${KEYCLOAK_ADMIN_PASSWORD:?Set KEYCLOAK_ADMIN_PASSWORD}"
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

authenticated=false
for ((attempt = 0; attempt < 60; attempt++)); do
  if /opt/keycloak/bin/kcadm.sh config credentials \
    --server "$KEYCLOAK_SERVER" \
    --realm master \
    --user "$KEYCLOAK_ADMIN_USERNAME" \
    --password "$KEYCLOAK_ADMIN_PASSWORD" >/dev/null 2>&1; then
    authenticated=true
    break
  fi
  sleep 2
done

if [[ "$authenticated" != "true" ]]; then
  echo "Could not authenticate to Keycloak to provision test-user passwords." >&2
  exit 1
fi

set_test_user_password() {
  local username="$1"
  local password="$2"
  local email="$3"
  local first_name="$4"
  local last_name="$5"
  local user_id

  user_id=$(/opt/keycloak/bin/kcadm.sh get users \
    -r "$KEYCLOAK_REALM" \
    -q "username=$username" \
    -q exact=true \
    --fields id \
    --format csv \
    --noquotes)
  if [[ -z "$user_id" ]]; then
    /opt/keycloak/bin/kcadm.sh create users \
      -r "$KEYCLOAK_REALM" \
      -s "username=$username" \
      -s enabled=true >/dev/null
    user_id=$(/opt/keycloak/bin/kcadm.sh get users \
      -r "$KEYCLOAK_REALM" \
      -q "username=$username" \
      -q exact=true \
      --fields id \
      --format csv \
      --noquotes)
  fi
  if [[ -z "$user_id" ]]; then
    echo "Could not create or find Keycloak test user '$username'." >&2
    exit 1
  fi

  /opt/keycloak/bin/kcadm.sh update "users/$user_id" \
    -r "$KEYCLOAK_REALM" \
    -s "email=$email" \
    -s "firstName=$first_name" \
    -s "lastName=$last_name" \
    -s emailVerified=true \
    -s enabled=true >/dev/null

  /opt/keycloak/bin/kcadm.sh set-password \
    -r "$KEYCLOAK_REALM" \
    --username "$username" \
    --new-password "$password" >/dev/null

  /opt/keycloak/bin/kcadm.sh add-roles \
    -r "$KEYCLOAK_REALM" \
    --uusername "$username" \
    --rolename veiculo.get >/dev/null
}

set_test_user_password "$AUTHTEST_ANA_USERNAME" "$AUTHTEST_ANA_PASSWORD" \
  ana@example.test Ana User
set_test_user_password "$AUTHTEST_BERNARDO_USERNAME" "$AUTHTEST_BERNARDO_PASSWORD" \
  bernardo@example.test Bernardo User
set_test_user_password "$AUTHTEST_CLARICE_USERNAME" "$AUTHTEST_CLARICE_PASSWORD" \
  clarice@example.test Clarice User
set_test_user_password "$AUTHTEST_DAVI_USERNAME" "$AUTHTEST_DAVI_PASSWORD" \
  davi@example.test Davi User
set_test_user_password "$AUTHTEST_ESTER_USERNAME" "$AUTHTEST_ESTER_PASSWORD" \
  ester@example.test Ester User
set_test_user_password "$AUTHTEST_GABRIEL_USERNAME" "$AUTHTEST_GABRIEL_PASSWORD" \
  gabriel@example.test Gabriel User

echo "Keycloak credentials provisioned for the six vehicle-test users."
