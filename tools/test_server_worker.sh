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
  output="$(docker logs --tail 500 "$container" 2>&1 || true)"
  trace_output=""
  if docker cp "$container:/tmp/nmpf-shutdown.log" "$workdir/nmpf-shutdown.log" >/dev/null 2>&1; then
    trace_output="$(cat "$workdir/nmpf-shutdown.log" 2>/dev/null || true)"
  fi
  output="$(printf '%s\n%s' "$output" "$trace_output")"

  # Host-side Spigot BuildTools runs before the server container is launched.
  if [[ -s "$workdir/spigot-build.log" ]]; then
    echo "::group::Spigot BuildTools log ($SERVER_NAME)"
    tail -n 120 "$workdir/spigot-build.log"
    echo "::endgroup::"
  fi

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
proxy_jar="$workdir/$SERVER_DIRECTORY/$(basename "${jars[0]}")"
cp "${jars[0]}" "$proxy_jar"

if [[ "$SERVER_TYPE" == "FORGE" && "$SERVER_VERSION" == "1.7.2" ]]; then
  : "${LEGACY_FORGE_DIR:?LEGACY_FORGE_DIR is required for Forge 1.7.2}"
  legacy_forge_jars=("$LEGACY_FORGE_DIR"/*.jar)
  if (( ${#legacy_forge_jars[@]} != 1 )); then
    echo "::error title=$SERVER_NAME::Expected exactly one Forge 1.7.2 compatibility JAR; found ${#legacy_forge_jars[@]}."
    exit 1
  fi
  cp "${legacy_forge_jars[0]}" "$proxy_jar"
  echo "::notice title=$SERVER_NAME::Using the minimized Java 7-bytecode Forge 1.7.2 artifact."
fi

if [[ "$SERVER_TYPE" == "FORGE" && "$SERVER_VERSION" == "1.7.2" ]]; then
  # Forge 1.7.2 predates the Java 8u20 Collections.sort behavior change.
  # Its FMLInjectionAndSortingTweaker can throw ConcurrentModificationException
  # before normal mods are loaded. Use Forge's official LegacyJavaFixer coremod
  # for this test so the run reaches NMPF's own mod initialization.
  fixer_jar="$workdir/mods/LegacyJavaFixer-2.0.1.jar"
  fixer_url="https://maven.minecraftforge.net/net/minecraftforge/legacyjavafixer/2.0.1/legacyjavafixer-2.0.1.jar"
  if ! curl --fail --location --retry 3 --retry-all-errors --silent --show-error \
    --output "$fixer_jar" "$fixer_url"; then
    echo "::error title=$SERVER_NAME::Could not download the pinned LegacyJavaFixer 2.0.1 compatibility coremod."
    exit 1
  fi
  if [[ ! -s "$fixer_jar" ]] || ! unzip -tq "$fixer_jar" >/dev/null ||
     ! unzip -p "$fixer_jar" META-INF/MANIFEST.MF | grep -Fq 'TweakClass: net.minecraftforge.legacyjavafixer.Tweaker'; then
    echo "::error title=$SERVER_NAME::LegacyJavaFixer 2.0.1 is missing its expected coremod manifest or is invalid."
    exit 1
  fi
  echo "::notice title=$SERVER_NAME::Using LegacyJavaFixer for Forge 1.7.2's upstream Java 8 sorting bug."
fi
if [[ "$SERVER_TYPE" == "BUNGEECORD" && "$SERVER_VERSION" =~ ^[0-9]+$ ]] &&
   (( SERVER_VERSION < 821 )); then
  # BungeeCord #219 reads plugin.yml (not bungee.yml) and maps it to its
  # legacy PluginDescription type. Replace only the Bukkit descriptor in this
  # temporary test copy with the Bungee descriptor; leave the published JAR
  # untouched and retain bungee.yml for newer proxy generations.
  legacy_descriptor_dir="$workdir/legacy-bungee-descriptor"
  mkdir -p "$legacy_descriptor_dir"
  legacy_main="$(unzip -p "$proxy_jar" bungee.yml | sed -n 's/^main: *//p' | head -n 1)"
  if [[ -z "$legacy_main" ]] ||
     ! unzip -p "$proxy_jar" bungee.yml > "$legacy_descriptor_dir/plugin.yml" ||
     [[ ! -s "$legacy_descriptor_dir/plugin.yml" ]]; then
    echo "::error title=$SERVER_NAME::Could not extract a valid Bungee descriptor for the legacy plugin.yml test copy."
    exit 1
  fi
  zip -qd "$proxy_jar" plugin.yml
  (cd "$legacy_descriptor_dir" && zip -q "$proxy_jar" plugin.yml)
  if ! unzip -p "$proxy_jar" plugin.yml | grep -Fxq "main: $legacy_main"; then
    echo "::error title=$SERVER_NAME::The legacy plugin.yml does not preserve the mapped BungeeCord entrypoint."
    exit 1
  fi
  echo "::notice title=$SERVER_NAME::Using the legacy Bungee plugin.yml test copy."
fi

if [[ "$SERVER_TYPE" == "PAPER" && "$SERVER_VERSION" =~ ^1\.12\.[01]$ ]]; then
  # Paperclip 1.12.0/1.12.1 still points at Mojang's retired S3 URL for the
  # vanilla server JAR. Seed its documented cache/original.jar location from
  # Mojang's version manifest, verifying the official SHA-1 before startup.
  manifest_file="$workdir/minecraft-version-manifest.json"
  version_file="$workdir/minecraft-version.json"
  if ! curl --fail --location --retry 3 --retry-all-errors --silent --show-error \
    --output "$manifest_file" \
    "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"; then
    echo "::error title=$SERVER_NAME::Could not download Mojang's version manifest for the Paperclip compatibility cache."
    exit 1
  fi
  version_metadata_url="$(jq -er --arg version "$SERVER_VERSION" '[.versions[] | select(.id == $version)][0].url // empty' "$manifest_file")"
  if [[ -z "$version_metadata_url" ]]; then
    echo "::error title=$SERVER_NAME::Mojang's version manifest has no metadata URL for Minecraft $SERVER_VERSION."
    exit 1
  fi
  if ! curl --fail --location --retry 3 --retry-all-errors --silent --show-error \
    --output "$version_file" "$version_metadata_url"; then
    echo "::error title=$SERVER_NAME::Could not download Mojang's metadata for Minecraft $SERVER_VERSION."
    exit 1
  fi
  vanilla_url="$(jq -er '.downloads.server.url // empty' "$version_file")"
  vanilla_sha1="$(jq -er '.downloads.server.sha1 // empty' "$version_file")"
  if [[ -z "$vanilla_url" || ! "$vanilla_sha1" =~ ^[0-9a-fA-F]{40}$ ]]; then
    echo "::error title=$SERVER_NAME::Mojang's metadata did not provide a valid vanilla server URL and SHA-1."
    exit 1
  fi
  mkdir -p "$workdir/data/cache"
  vanilla_cache="$workdir/data/cache/original.jar"
  if ! curl --fail --location --retry 3 --retry-all-errors --silent --show-error \
    --output "$vanilla_cache" "$vanilla_url"; then
    echo "::error title=$SERVER_NAME::Could not download Minecraft $SERVER_VERSION's vanilla server JAR."
    exit 1
  fi
  if ! printf '%s  %s\\n' "$vanilla_sha1" "$vanilla_cache" | sha1sum --check --status; then
    echo "::error title=$SERVER_NAME::Minecraft $SERVER_VERSION's vanilla server JAR failed Mojang's SHA-1 check."
    exit 1
  fi
  echo "::notice title=$SERVER_NAME::Seeded Paperclip's cache with the verified Mojang vanilla JAR."
fi

if ! docker image inspect "$SERVER_IMAGE" >/dev/null 2>&1; then
  image_pulled=false
  for attempt in 1 2 3 4; do
    echo "::notice title=$SERVER_NAME::Pulling $SERVER_IMAGE (attempt $attempt/4)."
    if docker pull "$SERVER_IMAGE"; then
      image_pulled=true
      break
    fi
    if (( attempt < 4 )); then
      sleep $((attempt * 5))
    fi
  done
  if [[ "$image_pulled" != "true" ]]; then
    echo "::error title=$SERVER_NAME::Could not pull $SERVER_IMAGE after four attempts; see Docker's error output above."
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

view_distance=3
if [[ "$SERVER_TYPE" == "FORGE" && "$SERVER_VERSION" == "1.7.2" ]]; then
  # Forge 1.7.2 rejects the smaller view distance used by newer test servers.
  view_distance=6
fi

server_type="$SERVER_TYPE"
custom_server_args=()
version_args=(-e "VERSION=$SERVER_VERSION")
server_mount_args=(-v "$workdir/plugins:/plugins:ro" -v "$workdir/mods:/mods:ro")

if [[ "$SERVER_TYPE" == "PAPER" || "$SERVER_TYPE" == "PURPUR" ]]; then
  : "${PAPER_SERVER_URL:?PAPER_SERVER_URL is required for Paper integration tests}"
  # Use the exact PaperMC Fill API artifact selected by the matrix. Going
  # through generic TYPE=PAPER version resolution makes old releases depend
  # on retired Mojang server download URLs (for example Minecraft 1.12).
  server_type=CUSTOM
  custom_server_args=(-e "CUSTOM_SERVER=$PAPER_SERVER_URL" -e FAMILY=SPIGOT)
  version_args=()
  server_mount_args=(-v "$workdir/plugins:/plugins:ro")
elif [[ "$SERVER_TYPE" == "SPIGOT" ]]; then
  # BuildTools needs a full JDK. The itzg runtime image is intentionally a JRE,
  # so build the selected Spigot revision on the GitHub runner and mount the
  # resulting server JAR into a custom-family container.
  spigot_build_dir="$workdir/spigot-build"
  spigot_jar="$workdir/server/spigot-${SERVER_VERSION}.jar"
  mkdir -p "$spigot_build_dir"
  if ! java -version >/dev/null 2>&1 || ! javac -version >/dev/null 2>&1; then
    echo "::error title=$SERVER_NAME::Spigot BuildTools requires the matrix-selected JDK, but java/javac are unavailable."
    exit 1
  fi
  if ! curl --fail --location --retry 3 --retry-all-errors --silent --show-error \
    --output "$spigot_build_dir/BuildTools.jar" \
    "https://hub.spigotmc.org/jenkins/job/BuildTools/lastSuccessfulBuild/artifact/target/BuildTools.jar"; then
    echo "::error title=$SERVER_NAME::Could not download the official Spigot BuildTools JAR."
    exit 1
  fi

  spigot_built=false
  if (
    cd "$spigot_build_dir"
    java -jar BuildTools.jar --rev "$SERVER_VERSION" >"$workdir/spigot-build.log" 2>&1
  ); then
    built_jar="$(find "$spigot_build_dir" -maxdepth 1 -type f -name 'spigot-*.jar' -print -quit)"
    if [[ -n "$built_jar" && -s "$built_jar" ]]; then
      cp "$built_jar" "$spigot_jar"
      spigot_built=true
    fi
  fi

  if [[ "$spigot_built" != "true" ]]; then
    # Older BuildTools revisions can reference snapshot dependencies that
    # upstream has since removed. Resolve the exact prebuilt artifact through
    # GetBukkit's version API instead of guessing a filename or build suffix.
    spigot_metadata="$workdir/spigot-metadata.json"
    echo "::warning title=$SERVER_NAME::BuildTools could not produce this revision; resolving its published Spigot artifact and checksum."
    if ! curl --fail --location --retry 3 --retry-all-errors --silent --show-error \
      --output "$spigot_metadata" \
      "https://getbukkit.org/api/jars/spigot/$SERVER_VERSION"; then
      echo "::error title=$SERVER_NAME::GetBukkit has no published Spigot artifact for this exact version."
      if [[ -s "$workdir/spigot-build.log" ]]; then
        tail -n 100 "$workdir/spigot-build.log"
      fi
      exit 1
    fi

    if ! spigot_metadata_values="$(python3 - "$spigot_metadata" "$SERVER_VERSION" <<'PY'
import json
import re
import sys
from urllib.parse import urljoin, urlparse

with open(sys.argv[1], encoding="utf-8") as source:
    metadata = json.load(source)

expected_version = sys.argv[2]
if not isinstance(metadata, dict) or str(metadata.get("version", "")) != expected_version:
    raise SystemExit("GetBukkit returned metadata for a different Spigot version.")

download_path = str(metadata.get("downloadUrl", "")).strip()
checksum = str(metadata.get("sha256", "")).strip().lower()
download_url = urljoin("https://getbukkit.org", download_path)
parsed = urlparse(download_url)
if parsed.scheme != "https" or not parsed.hostname or not (
    parsed.hostname == "getbukkit.org" or parsed.hostname.endswith(".getbukkit.org")
):
    raise SystemExit("GetBukkit returned an unexpected download URL.")
if not re.fullmatch(r"[0-9a-f]{64}", checksum):
    raise SystemExit("GetBukkit did not provide a valid SHA-256 checksum.")

print(download_url)
print(checksum)
PY
    )"; then
      echo "::error title=$SERVER_NAME::GetBukkit returned invalid exact-version metadata."
      exit 1
    fi
    mapfile -t spigot_metadata_values <<<"$spigot_metadata_values"
    spigot_url="${spigot_metadata_values[0]:-}"
    expected_sha256="${spigot_metadata_values[1]:-}"
    if [[ -z "$spigot_url" || -z "$expected_sha256" ]]; then
      echo "::error title=$SERVER_NAME::GetBukkit metadata did not include a download URL and SHA-256 checksum."
      exit 1
    fi

    if ! curl --fail --location --retry 3 --retry-all-errors --silent --show-error \
      --output "$spigot_jar" "$spigot_url"; then
      echo "::error title=$SERVER_NAME::Could not download the published Spigot artifact."
      exit 1
    fi
    if ! printf '%s  %s\n' "$expected_sha256" "$spigot_jar" | sha256sum --check --status; then
      echo "::error title=$SERVER_NAME::The published Spigot artifact failed its GetBukkit SHA-256 check."
      exit 1
    fi
  fi

  if [[ ! -s "$spigot_jar" ]] || ! unzip -tq "$spigot_jar" >/dev/null; then
    echo "::error title=$SERVER_NAME::The selected Spigot server artifact is empty or invalid."
    exit 1
  fi
  server_type=CUSTOM
  custom_server_args=(-e "CUSTOM_SERVER=/server/$(basename "$spigot_jar")" -e FAMILY=SPIGOT)
  version_args=()
  server_mount_args=(-v "$workdir/server:/server" -v "$workdir/plugins:/plugins:ro")
elif [[ "$SERVER_TYPE" == "SPONGECUSTOM" ]]; then
  : "${SPONGE_SERVER_URL:?SPONGE_SERVER_URL is required for SpongeVanilla custom-server tests}"
  server_type=CUSTOM
  custom_server_args=(-e "CUSTOM_SERVER=$SPONGE_SERVER_URL")
  version_args=()
  server_mount_args=(-v "$workdir/mods:/mods:ro")
fi

jvm_args=()
if [[ "$SERVER_TYPE" == "FORGE" ]] &&
   [[ "$SERVER_VERSION" =~ ^1\.(13|14|15|16)(\.|$) ]] &&
   [[ "$SERVER_IMAGE" != *":java8" ]]; then
  # Apply module access only on modular JDKs. The Java 8 runtime used by
  # legacy Forge already exposes these packages and includes Nashorn; it
  # does not recognize --add-exports or --add-opens.
  jvm_args=(-e "JAVA_TOOL_OPTIONS=--add-exports=java.base/sun.security.util=ALL-UNNAMED --add-opens=java.base/java.util.jar=ALL-UNNAMED")
elif [[ "$SERVER_TYPE" == "FOLIA" || "$SERVER_TYPE" == "PAPER" || "$SERVER_TYPE" == "PURPUR" ]]; then
  # NMPF ships an already-obfuscated universal JAR and does not reference
  # server internals; Paper's plugin remapper cannot process its short names.
  jvm_args=(-e JAVA_TOOL_OPTIONS=-Dpaper.disablePluginRemapping=true)
fi

rcon_args=()
if [[ "$SERVER_TYPE" == "FOLIA" || "$SERVER_TYPE" == "PURPUR" || "$SERVER_TYPE" == "SPONGECUSTOM" ]] ||
   { [[ "$SERVER_TYPE" == "FORGE" || "$SERVER_TYPE" == "SPIGOT" || "$SERVER_TYPE" == "PAPER" || "$SERVER_TYPE" == "FABRIC" || "$SERVER_TYPE" == "QUILT" ]] && [[ "$SERVER_IMAGE" == *":java8" ]]; }; then
  # Older server runtimes, Folia, and legacy SpongeVanilla use the image's
  # named console pipe for a predictable graceful stop instead of RCON.
  rcon_args=(-e ENABLE_RCON=false -e CREATE_CONSOLE_IN_PIPE=true)
fi

if [[ "$SERVER_TYPE" == "VELOCITY" || "$SERVER_TYPE" == "BUNGEECORD" || "$SERVER_TYPE" == "WATERFALL" ]]; then
  proxy_type="$SERVER_TYPE"
  proxy_args=()
  proxy_jvm_args=()
  if { [[ "$SERVER_TYPE" == "BUNGEECORD" || "$SERVER_TYPE" == "WATERFALL" ]]; } &&
     [[ "$SERVER_IMAGE" != *":java8" ]]; then
    # Legacy Bungee/Waterfall SnakeYAML uses reflective JavaBean inspection
    # on modular JDKs. Java 8 does not recognize --add-opens.
    proxy_jvm_args=(-e "JAVA_TOOL_OPTIONS=--add-opens=java.desktop/java.beans=ALL-UNNAMED")
  fi
  case "$SERVER_TYPE" in
    VELOCITY)
      proxy_args=(-e "VELOCITY_VERSION=$SERVER_VERSION")
      ;;
    BUNGEECORD)
      if [[ "$SERVER_VERSION" == "821" || "$SERVER_VERSION" == "219" ]]; then
        : "${BUNGEE_COMMIT:?BUNGEE_COMMIT is required for this historical BungeeCord build}"
        # Archived Jenkins binaries are unavailable/unreliable. Rebuild the
        # exact upstream source revision pinned by the version selector.
        bungee_source="$workdir/bungeecord-$SERVER_VERSION-source"
        if ! git clone --quiet https://github.com/SpigotMC/BungeeCord.git "$bungee_source"; then
          echo "::error title=$SERVER_NAME::Could not clone the BungeeCord source repository."
          exit 1
        fi
        if ! git -C "$bungee_source" checkout --quiet --detach "$BUNGEE_COMMIT"; then
          echo "::error title=$SERVER_NAME::Could not check out the pinned BungeeCord #821 source commit."
          exit 1
        fi
        actual_commit="$(git -C "$bungee_source" rev-parse HEAD)"
        if [[ "$actual_commit" != "$BUNGEE_COMMIT" ]]; then
          echo "::error title=$SERVER_NAME::BungeeCord source commit mismatch: expected $BUNGEE_COMMIT, got $actual_commit."
          exit 1
        fi
        if ! command -v mvn >/dev/null 2>&1; then
          echo "::error title=$SERVER_NAME::Maven is required to reproduce BungeeCord build #821."
          exit 1
        fi
        # This BungeeCord revision is a multi-module Maven build. The
        # bootstrap module shades the proxy/API dependencies into the runnable
        # BungeeCord.jar and keeps its historical Main-Class manifest.
        if [[ "$SERVER_VERSION" == "821" ]]; then
          if ! grep -Fq '<version>1.12.2</version>' "$bungee_source/pom.xml" ||
             ! grep -Fq '<version>1.12.2.0</version>' "$bungee_source/pom.xml"; then
            echo "::error title=$SERVER_NAME::The pinned BungeeCord #821 POM no longer has the expected Lombok baseline."
            exit 1
          fi
          sed -i 's#<version>1.12.2</version>#<version>1.18.36</version>#g' "$bungee_source/pom.xml"
          sed -i 's#<version>1.12.2.0</version>#<version>1.18.20.0</version>#g' "$bungee_source/pom.xml"
          if ! (cd "$bungee_source" && mvn --batch-mode --no-transfer-progress \
            -DskipTests -Dmaven.javadoc.skip=true -Dbuild.number=821 \
            -pl bootstrap -am package); then
            echo "::error title=$SERVER_NAME::Could not rebuild BungeeCord #821 from its pinned source commit."
            exit 1
          fi
          bungee_jar="$bungee_source/bootstrap/target/BungeeCord.jar"
        else
          # Build #219 predates the bootstrap module; its runnable shaded jar
          # is produced by the proxy module. Replace its 2012-era Lombok
          # annotation processor, which cannot generate the API members with
          # current Java 8 toolchains, while keeping the source unchanged.
          if ! grep -Fq '<version>0.11.6</version>' "$bungee_source/pom.xml"; then
            echo "::error title=$SERVER_NAME::The pinned BungeeCord #219 POM no longer has the expected Lombok 0.11.6 baseline."
            exit 1
          fi
          sed -i 's#<version>0.11.6</version>#<version>1.18.36</version>#g' "$bungee_source/pom.xml"
          if ! (cd "$bungee_source" && mvn --batch-mode --no-transfer-progress \
            -DskipTests -Dmaven.javadoc.skip=true -Dbuild.number=219 \
            -pl proxy -am package); then
            echo "::error title=$SERVER_NAME::Could not rebuild BungeeCord #219 from its pinned source commit."
            exit 1
          fi
          bungee_jar="$bungee_source/proxy/target/BungeeCord-shaded.jar"
        fi
        if [[ ! -s "$bungee_jar" ]] || ! unzip -tq "$bungee_jar" >/dev/null; then
          echo "::error title=$SERVER_NAME::The rebuilt BungeeCord #$SERVER_VERSION artifact is missing or invalid."
          echo "::group::BungeeCord #$SERVER_VERSION build output"
          find "$bungee_source" -path '*/target/*.jar' -printf '%p %s bytes\\n' 2>/dev/null | tail -n 20 || true
          echo "::endgroup::"
          exit 1
        fi
        if ! unzip -p "$bungee_jar" META-INF/MANIFEST.MF | grep -Fq 'Main-Class: net.md_5.bungee.BungeeCord'; then
          echo "::error title=$SERVER_NAME::The rebuilt BungeeCord #$SERVER_VERSION JAR has no expected Main-Class manifest."
          exit 1
        fi
        cp "$bungee_jar" "$workdir/server/BungeeCord-$SERVER_VERSION.jar"
        proxy_type=CUSTOM
        proxy_args=(-e "BUNGEE_JAR_FILE=/server/BungeeCord-$SERVER_VERSION.jar" -e CUSTOM_FAMILY=bungeecord)
      else
        : "${BUNGEE_SERVER_URL:?BUNGEE_SERVER_URL is required}"
        proxy_type=CUSTOM
        proxy_args=(-e "BUNGEE_JAR_URL=$BUNGEE_SERVER_URL" -e CUSTOM_FAMILY=bungeecord)
      fi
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
    "${proxy_jvm_args[@]}" \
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
    -e "VIEW_DISTANCE=$view_distance" \
    -e SIMULATION_DISTANCE=2 \
    "${modrinth_args[@]}" \
    "${forge_args[@]}" \
    "${neoforge_args[@]}" \
    "${fabric_args[@]}" \
    "${quilt_args[@]}" \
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

  if grep -Eq 'Done \(|Listening on ' <<<"$output"; then
    # Some legacy server-list health probes are incompatible with old protocol
    # revisions. The server's own "Done" banner is authoritative readiness.
    server_ready=true
  elif [[ "$health" == "healthy" ]]; then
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
