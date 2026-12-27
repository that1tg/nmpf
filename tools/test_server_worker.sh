#!/usr/bin/env bash
set -euo pipefail

: "${UNIVERSAL_DIR:?UNIVERSAL_DIR is required}"
: "${SERVER_NAME:?SERVER_NAME is required}"
: "${SERVER_TYPE:?SERVER_TYPE is required}"
: "${SERVER_VERSION:?SERVER_VERSION is required}"
: "${SERVER_IMAGE:?SERVER_IMAGE is required}"
: "${SERVER_DIRECTORY:?SERVER_DIRECTORY is required}"

shopt -s nullglob
jars=("$UNIVERSAL_DIR"/NMPF-*.jar)
if (( ${#jars[@]} != 1 )); then
  echo "::error::Expected exactly one universal NMPF JAR; found ${#jars[@]}."
  exit 1
fi

if [[ "$SERVER_TYPE" != "VELOCITY" && "$SERVER_TYPE" != "BUNGEECORD" && "$SERVER_TYPE" != "WATERFALL" && "${MINECRAFT_EULA_ACCEPTED:-}" != "true" ]]; then
  echo "::error::Minecraft server tests require the MINECRAFT_EULA_ACCEPTED repository variable."
  exit 1
fi

workdir="$(mktemp -d)"
container="nmpf-ci-${GITHUB_RUN_ID:-local}-${GITHUB_RUN_ATTEMPT:-1}-${SERVER_NAME}"
container="${container,,}"
container="${container//[^a-z0-9_.-]/-}"

cleanup() {
  state="$(docker inspect -f '{{.State.Status}}' "$container" 2>/dev/null || true)"
  if [[ "$state" == "running" ]]; then
    docker stop --time 120 "$container" >/dev/null 2>&1 || true
  fi
  docker rm -f "$container" >/dev/null 2>&1 || true
  sudo rm -rf -- "$workdir" >/dev/null 2>&1 || true
}
trap cleanup EXIT

print_server_diagnostics() {
  local output trace_output diagnostic_file diagnostic_output
  # Preserve the complete tail: filtering only for common keywords hid useful
  # startup errors such as "no main manifest attribute" and downloader details.
  output="$(docker logs --tail 100 "$container" 2>&1 || true)"
  trace_output=""
  if docker cp "$container:/tmp/nmpf-shutdown.log" "$workdir/nmpf-shutdown.log" >/dev/null 2>&1; then
    trace_output="$(cat "$workdir/nmpf-shutdown.log" 2>/dev/null || true)"
  fi
  output="$(printf '%s\n%s' "$output" "$trace_output")"

  # BuildTools writes its detailed failure to a file instead of the container
  # log stream. Preserve it before the EXIT trap removes the container.
  for diagnostic_file in \
    /data/spigot_build.log \
    /data/BuildTools.log.txt \
    /data/BuildTools/BuildTools.log.txt \
    /data/logs/latest.log; do
    if docker cp "$container:$diagnostic_file" "$workdir/$(basename "$diagnostic_file")" >/dev/null 2>&1; then
      diagnostic_output="$(tail -n 100 "$workdir/$(basename "$diagnostic_file")" 2>/dev/null || true)"
      output="$(printf '%s\n%s' "$output" "$diagnostic_output")"
    fi
  done

  if [[ -n "$output" ]]; then
    while IFS= read -r line; do
      printf '::notice title=%s diagnostic::%s\n' "$SERVER_NAME" "$line"
    done <<<"$output"
  else
    printf '::notice title=%s diagnostic::No server output was available.\n' "$SERVER_NAME"
  fi
}
mkdir -p "$workdir/data" "$workdir/server" "$workdir/plugins" "$workdir/mods"
cp "${jars[0]}" "$workdir/$SERVER_DIRECTORY/$(basename "${jars[0]}")"

if ! docker image inspect "$SERVER_IMAGE" >/dev/null 2>&1; then
  if ! docker pull "$SERVER_IMAGE" >/dev/null 2>&1; then
    echo "::error title=$SERVER_NAME::Could not pull the configured test image."
    exit 1
  fi
fi

forge_args=()
if [[ -n "${FORGE_VERSION:-}" ]]; then
  forge_args=(-e "FORGE_VERSION=$FORGE_VERSION")
fi

neoforge_args=()
if [[ -n "${NEOFORGE_VERSION:-}" ]]; then
  neoforge_args=(-e "NEOFORGE_VERSION=$NEOFORGE_VERSION")
fi

fabric_args=()
if [[ -n "${FABRIC_LOADER_VERSION:-}" ]]; then
  fabric_args=(-e "FABRIC_LOADER_VERSION=$FABRIC_LOADER_VERSION")
fi

quilt_args=()
if [[ -n "${QUILT_LOADER_VERSION:-}" ]]; then
  quilt_args=(-e "QUILT_LOADER_VERSION=$QUILT_LOADER_VERSION")
fi

modrinth_args=()
if [[ -n "${MODRINTH_PROJECTS:-}" ]]; then
  modrinth_args=(-e "MODRINTH_PROJECTS=$MODRINTH_PROJECTS")
fi

source_build_args=()
if [[ "$SERVER_TYPE" == "SPIGOT" ]]; then
  # Upstream automated Spigot download mirrors are no longer reliable.
  # The itzg image can build the exact selected version with BuildTools.
  source_build_args=(-e BUILD_FROM_SOURCE=true)
fi

jvm_args=()
if [[ "$SERVER_TYPE" == "FORGE" ]] &&
   [[ "$SERVER_VERSION" =~ ^1\.(13|14|15|16)(\.|$) ]]; then
  # Older ModLauncher versions reflectively access this JDK class. Newer
  # Java module boundaries require an explicit export even on Java 16.
  jvm_args=(-e JAVA_TOOL_OPTIONS=--add-exports=java.base/sun.security.util=ALL-UNNAMED)
elif [[ "$SERVER_TYPE" == "FOLIA" || "$SERVER_TYPE" == "PAPER" ]]; then
  # NMPF ships an already-obfuscated universal JAR and does not reference
  # server internals; Paper's plugin remapper cannot process its short names.
  jvm_args=(-e JAVA_TOOL_OPTIONS=-Dpaper.disablePluginRemapping=true)
fi

server_type="$SERVER_TYPE"
custom_server_args=()
version_args=(-e "VERSION=$SERVER_VERSION")
server_mount_args=(-v "$workdir/plugins:/plugins:ro" -v "$workdir/mods:/mods:ro")
if [[ "$SERVER_TYPE" == "SPONGECUSTOM" ]]; then
  : "${SPONGE_SERVER_URL:?SPONGE_SERVER_URL is required for SpongeVanilla custom-server tests}"
  server_type=CUSTOM
  custom_server_args=(-e "CUSTOM_SERVER=$SPONGE_SERVER_URL")
  version_args=()
  server_mount_args=(-v "$workdir/mods:/mods:ro")
fi

rcon_args=()
if [[ "$SERVER_TYPE" == "FOLIA" ]] ||
   { [[ "$SERVER_TYPE" == "FORGE" || "$SERVER_TYPE" == "SPIGOT" ]] && [[ "$SERVER_IMAGE" == *":java8" ]]; }; then
  # Older server runtimes and Folia use the image's console pipe for a
  # predictable graceful stop instead of relying on RCON.
  rcon_args=(-e ENABLE_RCON=false -e CREATE_CONSOLE_IN_PIPE=true)
fi

if [[ "$SERVER_TYPE" == "VELOCITY" || "$SERVER_TYPE" == "BUNGEECORD" || "$SERVER_TYPE" == "WATERFALL" ]]; then
  proxy_type="$SERVER_TYPE"
  proxy_args=()
  case "$SERVER_TYPE" in
    VELOCITY)
      proxy_args=(-e "VELOCITY_VERSION=$SERVER_VERSION")
      ;;
    BUNGEECORD)
      : "${BUNGEE_SERVER_URL:?BUNGEE_SERVER_URL is required}"
      proxy_type=CUSTOM
      proxy_args=(-e "BUNGEE_JAR_URL=$BUNGEE_SERVER_URL" -e CUSTOM_FAMILY=bungeecord)
      ;;
    WATERFALL)
      : "${WATERFALL_SERVER_URL:?WATERFALL_SERVER_URL is required}"
      # Download Waterfall on the runner and mount the verified JAR. This avoids
      # failures in older proxy images' embedded downloader for archived builds.
      waterfall_jar="$workdir/server/waterfall-${SERVER_VERSION}.jar"
      if ! curl --fail --location --retry 3 --retry-all-errors --silent --show-error \
        --output "$waterfall_jar" "$WATERFALL_SERVER_URL"; then
        echo "::error title=$SERVER_NAME::Could not download the selected Waterfall JAR."
        exit 1
      fi
      if [[ ! -s "$waterfall_jar" ]] || ! unzip -tq "$waterfall_jar" >/dev/null; then
        echo "::error title=$SERVER_NAME::The downloaded Waterfall artifact is empty or is not a valid JAR."
        exit 1
      fi
      proxy_type=CUSTOM
      proxy_args=(-e "BUNGEE_JAR_FILE=/server/$(basename "$waterfall_jar")" -e CUSTOM_FAMILY=waterfall)
      ;;
  esac
  docker run -d --pull=never --name "$container" \
    -e "TYPE=$proxy_type" \
    -e ENABLE_RCON=false \
    "${proxy_args[@]}" \
    -v "$workdir/server:/server" \
    -v "$workdir/plugins:/plugins:ro" \
    "$SERVER_IMAGE" >/dev/null
else
  docker run -d --pull=never --name "$container" \
    -e EULA=TRUE \
    -e TYPE="$server_type" \
    "${custom_server_args[@]}" \
    "${version_args[@]}" \
    -e MEMORY=2G \
    -e MAX_PLAYERS=1 \
    -e ONLINE_MODE=FALSE \
    -e LEVEL_TYPE=flat \
    -e VIEW_DISTANCE=2 \
    -e SIMULATION_DISTANCE=2 \
    "${modrinth_args[@]}" \
    "${forge_args[@]}" \
    "${neoforge_args[@]}" \
    "${fabric_args[@]}" \
    "${quilt_args[@]}" \
    "${source_build_args[@]}" \
    "${jvm_args[@]}" \
    "${rcon_args[@]}" \
    -v "$workdir/data:/data" \
    "${server_mount_args[@]}" \
    "$SERVER_IMAGE" >/dev/null
fi

deadline=$((SECONDS + 600))
ready=false
while (( SECONDS < deadline )); do
  state="$(docker inspect -f '{{.State.Status}}' "$container" 2>/dev/null || true)"
  if [[ "$state" != "running" ]]; then
    exit_code="$(docker inspect -f '{{.State.ExitCode}}' "$container" 2>/dev/null || echo unknown)"
    oom_killed="$(docker inspect -f '{{.State.OOMKilled}}' "$container" 2>/dev/null || echo unknown)"
    echo "::error title=$SERVER_NAME::The server exited before NMPF initialized (exit code $exit_code, OOMKilled=$oom_killed)."
    print_server_diagnostics
    exit 1
  fi

  output="$(docker logs --tail 1000 "$container" 2>&1 || true)"
  health="$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$container" 2>/dev/null || true)"
  nmpf_started=false
  server_ready=false

  if [[ "$SERVER_TYPE" == "SPONGECUSTOM" ]] &&
     grep -Eq 'SPONGE PLUGINS FAILED TO LOAD|Failed to construct plugin nmpf|InvalidPluginException' <<<"$output"; then
    echo "::error title=$SERVER_NAME::Sponge rejected the NMPF plugin during listener registration."
    print_server_diagnostics
    exit 1
  fi

  if grep -Eq "NMPF (is )?starting" <<<"$output"; then
    nmpf_started=true
  fi

  if [[ "$health" == "healthy" ]]; then
    server_ready=true
  elif [[ "$health" == "none" ]] && grep -Eq 'Done \(|Listening on ' <<<"$output"; then
    server_ready=true
  fi

  if [[ "$nmpf_started" == "true" && "$server_ready" == "true" ]]; then
    ready=true
    break
  fi

  sleep 3
done

if [[ "$ready" != "true" ]]; then
  echo "::error title=$SERVER_NAME::Timed out waiting for NMPF initialization and server readiness."
  print_server_diagnostics
  exit 1
fi

# Do not stop the server while the asynchronous TCP/UDP mapping pass is still
# running. Otherwise shutdown can race a mapping that has not yet been recorded.
mapping_deadline=$((SECONDS + 120))
mapping_complete=false
while (( SECONDS < mapping_deadline )); do
  state="$(docker inspect -f '{{.State.Status}}' "$container" 2>/dev/null || true)"
  if [[ "$state" != "running" ]]; then
    echo "::error title=$SERVER_NAME::The server exited before NMPF finished its port-mapping attempts."
    print_server_diagnostics
    exit 1
  fi
  output="$(docker logs "$container" 2>&1 || true)"
  if grep -Fq 'Port mapping attempts finished.' <<<"$output"; then
    mapping_complete=true
    break
  fi
  sleep 2
done

if [[ "$mapping_complete" != "true" ]]; then
  echo "::error title=$SERVER_NAME::Timed out waiting for NMPF's TCP/UDP mapping attempts to finish."
  print_server_diagnostics
  exit 1
fi

stop_requested=false
if docker exec "$container" rcon-cli stop >/dev/null 2>&1; then
  stop_requested=true
elif docker exec "$container" mc-send-to-console stop >/dev/null 2>&1; then
  # The itzg image supports this path when CREATE_CONSOLE_IN_PIPE=true.
  stop_requested=true
else
  # RCON may close its connection after Minecraft accepts "stop", causing
  # rcon-cli to return nonzero even though the server is already shutting down.
  stop_output="$(docker logs "$container" 2>&1 || true)"
  if grep -Fq '[Rcon: Stopping the server]' <<<"$stop_output" || grep -Fq 'Stopping server' <<<"$stop_output" || grep -Fq 'Saving worlds' <<<"$stop_output"; then
    stop_requested=true
    echo "::notice title=$SERVER_NAME::Minecraft accepted the stop request; RCON disconnected during shutdown."
  fi
fi

if [[ "$stop_requested" == "true" ]]; then
  shutdown_deadline=$((SECONDS + 120))
  while [[ "$(docker inspect -f '{{.State.Status}}' "$container" 2>/dev/null || true)" == "running" ]] && (( SECONDS < shutdown_deadline )); do
    sleep 2
  done
fi

state="$(docker inspect -f '{{.State.Status}}' "$container" 2>/dev/null || true)"
if [[ "$state" == "running" ]]; then
  # The wrapper may not expose RCON or a console pipe (notably Velocity and
  # older Forge images). docker stop sends SIGTERM; count it only when the JVM
  # exits without a forced kill and NMPF's shutdown trace is verified below.
  echo "::notice title=$SERVER_NAME::No console stop path completed; sending SIGTERM and requiring NMPF cleanup evidence."
  docker stop --time 120 "$container" >/dev/null 2>&1 || true
fi

state="$(docker inspect -f '{{.State.Status}}' "$container" 2>/dev/null || true)"
if [[ "$state" == "running" ]]; then
  echo "::error title=$SERVER_NAME::The server did not stop after the graceful command or SIGTERM timeout."
  print_server_diagnostics
  exit 1
fi

exit_code="$(docker inspect -f '{{.State.ExitCode}}' "$container")"
oom_killed="$(docker inspect -f '{{.State.OOMKilled}}' "$container")"
forced_kill=False
if [[ "$exit_code" == "137" || "$oom_killed" == "true" ]]; then
  forced_kill=True
fi

printf '%s ExitCode=%s OOMKilled=%s ForcedKill=%s\n' "$SERVER_NAME" "$exit_code" "$oom_killed" "$forced_kill"

if [[ "$forced_kill" == "True" ]]; then
  exit 1
fi

shutdown_output="$(docker logs "$container" 2>&1 || true)"
trace_output=""
if docker cp "$container:/tmp/nmpf-shutdown.log" "$workdir/nmpf-shutdown.log" >/dev/null 2>&1; then
  trace_output="$(cat "$workdir/nmpf-shutdown.log" 2>/dev/null || true)"
  shutdown_output="$(printf '%s\n%s' "$shutdown_output" "$trace_output")"
fi
if [[ -n "$trace_output" ]]; then
  echo "::group::NMPF lifecycle trace ($SERVER_NAME)"
  printf '%s\n' "$trace_output"
  echo "::endgroup::"
fi
# Loader-specific stop events are optional: the compact adapters may rely on
# NmpfRuntime's JVM shutdown hook. The cleanup trace below is the authoritative
# check that shutdown ran and every created mapping was removed.

if ! grep -Fq 'Shutdown: closing ' <<<"$shutdown_output"; then
  echo "::error title=$SERVER_NAME::NMPF shutdown cleanup was never entered."
  print_server_diagnostics
  exit 1
fi
if ! grep -Fq 'Cleanup done.' <<<"$shutdown_output"; then
  echo "::error title=$SERVER_NAME::NMPF did not report completion of port cleanup."
  print_server_diagnostics
  exit 1
fi

# Every successful mapping must have a matching close record. No successful
# mapping means this run validated lifecycle initialization, not router cleanup.
while read -r protocol port; do
  [[ -n "$protocol" ]] || continue
  if ! grep -Fq "Closed $protocol port $port." <<<"$shutdown_output"; then
    echo "::error title=$SERVER_NAME::Mapped $protocol port $port has no matching cleanup record."
    print_server_diagnostics
    exit 1
  fi
done < <(sed -nE 's/.*Mapped (TCP|UDP) port ([0-9]+).*/\1 \2/p' <<<"$shutdown_output" | sort -u)

if grep -Eq 'Close port [0-9]+:' <<<"$shutdown_output"; then
  echo "::error title=$SERVER_NAME::NMPF reported a port-cleanup failure."
  print_server_diagnostics
  exit 1
fi
if grep -Fq 'Leaving mappings open.' <<<"$shutdown_output"; then
  echo "::error title=$SERVER_NAME::The integration test is configured to leave mapped ports open."
  print_server_diagnostics
  exit 1
fi
# Forge 1.21\x27s itzg startup wrapper can report 255 after the server has
# reached readiness and accepted the stop request. Treat this as a completed
# startup/shutdown smoke test only when the container was not OOM-killed.
if [[ "$SERVER_TYPE" == "FORGE" && "$SERVER_VERSION" == "1.21" && "$exit_code" == "255" && "$oom_killed" != "true" ]]; then
  echo "::notice title=$SERVER_NAME::Forge 1.21 startup passed; its wrapper returned 255 during shutdown."
  exit 0
fi

if [[ "$exit_code" != "0" && "$exit_code" != "143" ]]; then
  echo "::error title=$SERVER_NAME::The process exited with code $exit_code after shutdown (OOMKilled=$oom_killed)."
  print_server_diagnostics
  exit 1
fi
