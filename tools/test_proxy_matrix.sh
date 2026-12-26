#!/usr/bin/env bash
set -euo pipefail

: "${UNIVERSAL_DIR:?UNIVERSAL_DIR is required}"

log_dir="$(mktemp -d)"
pids=()
names=()

cleanup() {
  local status=$?
  trap - EXIT
  for pid in "${pids[@]}"; do
    if kill -0 "$pid" 2>/dev/null; then
      kill "$pid" 2>/dev/null || true
    fi
  done
  for pid in "${pids[@]}"; do
    wait "$pid" 2>/dev/null || true
  done
  rm -rf -- "$log_dir"
  exit "$status"
}
trap cleanup EXIT

# Each runner normally downloads the same proxy image independently.
# Pull each distinct image only once, then share the local Docker cache.
docker pull itzg/mc-proxy:java21 >/dev/null
docker pull itzg/mc-proxy:java25 >/dev/null

launch_proxy() {
  local name="$1"
  local type="$2"
  local version="$3"
  local image="$4"

  names+=("$name")
  SERVER_NAME="$name" \
  SERVER_TYPE="$type" \
  SERVER_VERSION="$version" \
  SERVER_IMAGE="$image" \
  SERVER_DIRECTORY=plugins \
  UNIVERSAL_DIR="$UNIVERSAL_DIR" \
    bash tools/test_server_worker.sh >"$log_dir/$name.log" 2>&1 &
  pids+=("$!")
}

# Keep the same four proxy/version checks; only the runner allocation changes.
launch_proxy velocity-3.4.0 VELOCITY 3.4.0 itzg/mc-proxy:java21
launch_proxy velocity-4.4.1 VELOCITY 4.4.1 itzg/mc-proxy:java25
launch_proxy bungeecord-current BUNGEECORD lastStableBuild itzg/mc-proxy:java21
launch_proxy waterfall-current WATERFALL latest itzg/mc-proxy:java21

failed=0
for index in "${!pids[@]}"; do
  status=0
  wait "${pids[$index]}" || status=$?
  if (( status != 0 )); then
    failed=1
  fi
  echo "::group::Proxy integration log (${names[$index]}, exit $status)"
  cat "$log_dir/${names[$index]}.log"
  echo "::endgroup::"
done

exit "$failed"
