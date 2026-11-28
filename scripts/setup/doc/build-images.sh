#!/usr/bin/env bash
set -Eeuo pipefail

ROOT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../../../.." && pwd)"
IMAGE_TAG="${IMAGE_TAG:-local}"
SERVICES=(
  api-authtest
  auth-api
  crapi
  no-roles-api
  no-roles-no-validation-api
  no-validation-api
  secure-api
)

if ! command -v docker >/dev/null 2>&1; then
  echo "Required command not found: docker" >&2
  exit 1
fi

docker info >/dev/null

for service in "${SERVICES[@]}"; do
  case "$service" in
    crapi|no-roles-api|no-roles-no-validation-api|no-validation-api)
      service_dir="$ROOT_DIR/no-secure-api/$service"
      ;;
    *)
      service_dir="$ROOT_DIR/$service"
      ;;
  esac

  if [[ ! -f "$service_dir/Dockerfile" ]]; then
    echo "Dockerfile not found for service: $service" >&2
    exit 1
  fi

  image="tcc/${service}:${IMAGE_TAG}"
  printf '\nBuilding %s\n' "$image"
  docker build --tag "$image" "$service_dir"
done

echo
echo "All service images built with tag '$IMAGE_TAG'."
