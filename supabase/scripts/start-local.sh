#!/usr/bin/env bash
set -euo pipefail

NETWORK_NAME="${UNISPLIT_DOCKER_NETWORK:-unisplit_loopback}"
OS_NAME="$(uname -s)"

fail_closed() {
  echo "SECURITY GATE FAILED (Supabase will NOT be started): $1" >&2
  exit 1
}

if [[ "$OS_NAME" == "Linux" ]]; then
  DOCKER_OS="$(docker info --format '{{.OperatingSystem}}' 2>/dev/null || true)"
  if [[ -z "$DOCKER_OS" ]]; then
    fail_closed "Docker daemon is not reachable."
  fi
  if [[ "$DOCKER_OS" == *"Docker Desktop"* ]]; then
    fail_closed "Docker Desktop on Linux VM port-forwarding cannot be verified as loopback-only via bridge options alone. Configure and verify host firewall blocking before starting."
  fi

  if ! docker network inspect "$NETWORK_NAME" >/dev/null 2>&1; then
    docker network create \
      --driver bridge \
      -o "com.docker.network.bridge.host_binding_ipv4=127.0.0.1" \
      -o "com.docker.network.enable_ipv6=false" \
      "$NETWORK_NAME" >/dev/null
  fi

  HOST_BIND="$(docker network inspect "$NETWORK_NAME" --format '{{index .Options "com.docker.network.bridge.host_binding_ipv4"}}')"
  IPV6_ENABLED="$(docker network inspect "$NETWORK_NAME" --format '{{index .Options "com.docker.network.enable_ipv6"}}')"

  if [[ "$HOST_BIND" != "127.0.0.1" ]]; then
    fail_closed "Docker network '$NETWORK_NAME' does not enforce host_binding_ipv4=127.0.0.1 (actual: '${HOST_BIND:-empty}')."
  fi
  if [[ "$IPV6_ENABLED" == "true" ]]; then
    fail_closed "Docker network '$NETWORK_NAME' has IPv6 enabled; disable IPv6 or enforce host firewall rules."
  fi

  echo "SECURITY GATE PASSED (Linux native Docker Engine): Starting Supabase on loopback network '$NETWORK_NAME'."
  exec supabase start --network-id "$NETWORK_NAME" "$@"
elif [[ "$OS_NAME" == "Darwin" ]]; then
  fail_closed "macOS Docker Desktop publishes ports via host VM forwarder; automatic pre-start loopback verification is unsupported. Configure and verify macOS pf firewall rules blocking inbound TCP 55320-55324,55327,55329 before running manually."
else
  fail_closed "Unsupported OS '$OS_NAME'. Use supabase/scripts/start-local.ps1 on Windows."
fi
