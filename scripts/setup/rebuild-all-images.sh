#!/usr/bin/env bash
set -Eeuo pipefail

SETUP_ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
TCC_ROOT="$(cd -- "$SETUP_ROOT/../../.." && pwd)"
BUILD_SCRIPT="$SETUP_ROOT/doc/build-images.sh"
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

if [[ ! -x "$BUILD_SCRIPT" ]]; then
  echo "Image build script not found or not executable: $BUILD_SCRIPT" >&2
  exit 1
fi

for service in "${SERVICES[@]}"; do
  case "$service" in
    crapi|no-roles-api|no-roles-no-validation-api|no-validation-api)
      service_dir="$TCC_ROOT/no-secure-api/$service"
      ;;
    *)
      service_dir="$TCC_ROOT/$service"
      ;;
  esac

  if [[ ! -f "$service_dir/Dockerfile" ]]; then
    echo "Dockerfile not found for service: $service" >&2
    exit 1
  fi
done

docker info >/dev/null

for service in "${SERVICES[@]}"; do
  image="tcc/${service}:${IMAGE_TAG}"
  if docker image inspect "$image" >/dev/null 2>&1; then
    printf 'Removing %s\n' "$image"
    docker image rm --force "$image"
  else
    printf 'Image not found, skipping: %s\n' "$image"
  fi
done

IMAGE_TAG="$IMAGE_TAG" "$BUILD_SCRIPT"
