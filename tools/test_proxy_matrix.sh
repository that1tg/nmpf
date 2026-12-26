#!/usr/bin/env bash
set -euo pipefail

: "${UNIVERSAL_DIR:?UNIVERSAL_DIR is required}"
: "${PROXY_GROUP:?PROXY_GROUP is required}"

log_dir="$(mktemp -d)"
pids=()
names=()
pull_pids=()
pull_names=()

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

pull_image() {
  local image="$1"
  local label="$2"
  pull_names+=("$label")
  docker pull "$image" >"$log_dir/pull-$label.log" 2>&1 &
  pull_pids+=("$!")
}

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

case "$PROXY_GROUP" in
  same-image)
    # Test the current Waterfall line and its oldest available 1.8 protocol line.
    pull_image itzg/mc-proxy:java21 java21
    pull_image itzg/mc-proxy:java8 java8
    launch_specs=(
      "velocity-3.4.0|VELOCITY|3.4.0|itzg/mc-proxy:java21"
      "waterfall-current|WATERFALL|latest|itzg/mc-proxy:java21"
      "waterfall-legacy-1.8|WATERFALL|1.8|itzg/mc-proxy:java8"
    )
    ;;
  mixed-images)
    # Pair the remaining two proxies; pull their distinct images concurrently.
    pull_image itzg/mc-proxy:java21 java21
    pull_image itzg/mc-proxy:java25 java25
    launch_specs=(
      "velocity-4.4.1|VELOCITY|4.4.1|itzg/mc-proxy:java25"
      "bungeecord-current|BUNGEECORD|lastStableBuild|itzg/mc-proxy:java21"
    )
    ;;
  *)
    echo "::error::Unknown PROXY_GROUP '$PROXY_GROUP'."
    exit 2
    ;;
esac

pull_failed=0
for index in "${!pull_pids[@]}"; do
  status=0
  wait "${pull_pids[$index]}" || status=$?
  if (( status != 0 )); then
    pull_failed=1
    echo "::group::Docker image pull log (${pull_names[$index]})"
    cat "$log_dir/pull-${pull_names[$index]}.log"
    echo "::endgroup::"
  fi
done
if (( pull_failed != 0 )); then
  echo "::error::One or more proxy test images could not be pulled."
  exit 1
fi

for spec in "${launch_specs[@]}"; do
  IFS='|' read -r name type version image <<<"$spec"
  launch_proxy "$name" "$type" "$version" "$image"
done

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
