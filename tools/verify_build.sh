#!/usr/bin/env bash
set -euo pipefail
version="${1:?Usage: verify_build.sh VERSION [MAX_SIZE_BYTES]}"
max_size="${2:-50000}"
[[ "$max_size" =~ ^[0-9]+$ ]] || { echo "MAX_SIZE_BYTES must be an integer"; exit 2; }
jar="build/libs/NMPF-$version.jar"
test -f "$jar"
mapfile -t jars < <(find . -type f -path '*/build/libs/*.jar' -print)
test "${#jars[@]}" -eq 1
test "${jars[0]#./}" = "$jar"

entries="$(jar tf "$jar")"
python3 - "$jar" <<'PY'
import struct
import sys
import zipfile

jar_path = sys.argv[1]
checked = 0
with zipfile.ZipFile(jar_path) as archive:
    for item in archive.infolist():
        name = item.filename
        if not name.endswith(".class"):
            continue
        data = archive.read(name)
        if len(data) < 10 or data[:4] != bytes((0xCA, 0xFE, 0xBA, 0xBE)):
            raise SystemExit(f"Invalid class-file header: {name}")
        major = struct.unpack_from(">H", data, 6)[0]
        if major > 51:
            raise SystemExit(f"{name} uses class-file version {major}; Forge 1.7.2 requires Java 7 bytecode or older.")
        count = struct.unpack_from(">H", data, 8)[0]
        offset = 10
        index = 1
        while index < count:
            tag = data[offset]
            offset += 1
            if tag == 1:
                size = struct.unpack_from(">H", data, offset)[0]
                offset += 2 + size
            elif tag in (3, 4):
                offset += 4
            elif tag in (5, 6):
                offset += 8
                index += 1
            elif tag in (7, 8, 16, 19, 20):
                offset += 2
            elif tag in (9, 10, 11, 12):
                offset += 4
            elif tag == 15:
                offset += 3
            elif tag in (17, 18):
                label = "CONSTANT_Dynamic" if tag == 17 else "CONSTANT_InvokeDynamic"
                raise SystemExit(f"{name} retains {label}; Forge 1.7.2's ASM 4.1 cannot scan it.")
            else:
                raise SystemExit(f"{name} has unsupported constant-pool tag {tag}.")
            if offset > len(data):
                raise SystemExit(f"Truncated constant pool: {name}")
            index += 1
        checked += 1

if checked == 0:
    raise SystemExit("The universal JAR contains no class files.")
print(f"Verified {checked} classes use Forge 1.7.2-compatible Java 7 bytecode.")
PY"
mapping="build/reports/proguard/universal.map"
mapped_class() {
  awk -v source="$1" '$1 == source && $2 == "->" { sub(/:$/, "", $3); print $3; exit }' "$mapping"
}
class_path() { printf '%s.class' "${1//.//}"; }
adapters=(
  io.github.that1tg.nmpf.platform.bukkit.NmpfPlugin
  io.github.that1tg.nmpf.platform.fabric.FabricNmpf
  io.github.that1tg.nmpf.platform.fabric.FabricModMenu
  io.github.that1tg.nmpf.platform.forge.ForgeNmpf
  io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeNmpf
  io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpf
  io.github.that1tg.nmpf.platform.velocity.VelocityNmpf
  io.github.that1tg.nmpf.platform.bungeecord.BungeeNmpf
  io.github.that1tg.nmpf.platform.sponge.SpongeNmpf
  io.github.that1tg.nmpf.platform.spongelegacy.SpongeLegacyNmpf
)
declare -A mapped
for source in "${adapters[@]}"; do
  target="$(mapped_class "$source")"
  test -n "$target" || { echo "Missing ProGuard mapping for $source"; exit 1; }
  path="$(class_path "$target")"
  grep -Fxq "$path" <<< "$entries" || { echo "Missing packaged adapter $target ($path)"; exit 1; }
  mapped["$source"]="$target"
  major="$(javap -verbose -classpath "$jar" "$target" | sed -n 's/.*major version: //p' | head -n 1)"
  test "$major" = 51 || { echo "Wrong bytecode version for $source: $major"; exit 1; }
  if [[ "$source" == *ForgeNmpf || "$source" == *LegacyForgeNmpf || "$source" == *NeoForgeNmpf ]]; then
    constructors="$(javap -p -classpath "$jar" "$target" | awk -v prefix="public ${target}(" 'index($0, prefix) { count++ } END { print count+0 }')"
    test "$constructors" -eq 1 || {
      echo "Loader entrypoint $source has $constructors public constructors; expected exactly one."
      exit 1
    }
  fi
done

bukkit="${mapped[io.github.that1tg.nmpf.platform.bukkit.NmpfPlugin]}"
fabric="${mapped[io.github.that1tg.nmpf.platform.fabric.FabricNmpf]}"
fabric_menu="${mapped[io.github.that1tg.nmpf.platform.fabric.FabricModMenu]}"
config_screen="$(mapped_class io.github.that1tg.nmpf.core.NmpfConfigScreen)"
client_options="$(mapped_class io.github.that1tg.nmpf.core.NmpfClientOptions)"
for source in io.github.that1tg.nmpf.core.NmpfConfigScreen io.github.that1tg.nmpf.core.NmpfClientOptions; do
  target="$(mapped_class "$source")"
  test -n "$target" || { echo "Missing ProGuard mapping for $source"; exit 1; }
  path="$(class_path "$target")"
  grep -Fxq "$path" <<< "$entries" || { echo "Missing packaged client settings class $target ($path)"; exit 1; }
done
forge="${mapped[io.github.that1tg.nmpf.platform.forge.ForgeNmpf]}"
legacy="${mapped[io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeNmpf]}"
neo="${mapped[io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpf]}"
velocity="${mapped[io.github.that1tg.nmpf.platform.velocity.VelocityNmpf]}"
bungee="${mapped[io.github.that1tg.nmpf.platform.bungeecord.BungeeNmpf]}"
sponge="${mapped[io.github.that1tg.nmpf.platform.sponge.SpongeNmpf]}"
sponge_legacy="${mapped[io.github.that1tg.nmpf.platform.spongelegacy.SpongeLegacyNmpf]}"

grep -Fq "main: $bukkit" <(unzip -p "$jar" plugin.yml)
grep -Fq "version: $version" <(unzip -p "$jar" plugin.yml)
grep -Fq "$fabric" <(unzip -p "$jar" fabric.mod.json)
grep -Fq "$fabric_menu" <(unzip -p "$jar" fabric.mod.json)
grep -Fq "$velocity" <(unzip -p "$jar" velocity-plugin.json)
grep -Fq "main: $bungee" <(unzip -p "$jar" bungee.yml)
grep -Fq "version: $version" <(unzip -p "$jar" bungee.yml)
if ! grep -Fq "\"entrypoint\"" <(unzip -p "$jar" META-INF/sponge_plugins.json) || ! grep -Fq "$sponge" <(unzip -p "$jar" META-INF/sponge_plugins.json); then
  echo "Sponge metadata does not point to the packaged SpongeNmpf entrypoint ($sponge)."
  exit 1
fi
grep -Fxq 'folia-supported: true' <(unzip -p "$jar" plugin.yml)
for descriptor in fabric.mod.json META-INF/mods.toml META-INF/neoforge.mods.toml velocity-plugin.json bungee.yml META-INF/sponge_plugins.json; do
  content="$(unzip -p "$jar" "$descriptor")"
  grep -Fq "$version" <<< "$content"
  if grep -Fq '${version}' <<< "$content"; then
    echo "Unexpanded version placeholder in $descriptor"
    exit 1
  fi
done

# Loader adapters must start mappings on server lifecycle events and stop
# them when the server shuts down.
legacy_code="$(javap -p -s -v -classpath "$jar" "$legacy")"
grep -Fq 'cpw.mods.fml.common.Mod' <<< "$legacy_code"
grep -Fq 'FMLServerStartedEvent' <<< "$legacy_code"
grep -Fq 'FMLServerStoppingEvent' <<< "$legacy_code"
forge_code="$(javap -p -s -v -classpath "$jar" "$forge")"
grep -Fq 'net.minecraftforge.fml.common.Mod' <<< "$forge_code"
grep -Fq 'ServerStartedEvent' <<< "$forge_code"
grep -Fq 'ServerStoppingEvent' <<< "$forge_code"
neo_code="$(javap -p -s -v -classpath "$jar" "$neo")"
grep -Fq 'net.neoforged.fml.common.Mod' <<< "$neo_code"
grep -Fq 'ServerStartedEvent' <<< "$neo_code"
grep -Fq 'ServerStoppingEvent' <<< "$neo_code"
fabric_code="$(javap -p -s -v -classpath "$jar" "$fabric")"
grep -Fq 'net.fabricmc.api.ModInitializer' <<< "$fabric_code"
grep -Fq 'onInitialize' <<< "$fabric_code"

# Verify the actual packaged Mod Menu API implementation and its settings
# screen wiring, rather than checking only the fabric.mod.json entrypoint.
fabric_menu_code="$(javap -p -s -v -classpath "$jar" "$fabric_menu")"
grep -Fq 'com.terraformersmc.modmenu.api.ModMenuApi' <<< "$fabric_menu_code"
grep -Fq 'com.terraformersmc.modmenu.api.ConfigScreenFactory' <<< "$fabric_menu_code"
grep -Fq 'getModConfigScreenFactory' <<< "$fabric_menu_code"
config_screen_code="$(javap -p -s -v -classpath "$jar" "$config_screen")"
for required in 'me.shedaniel.clothconfig2.api.ConfigBuilder' 'Hide WAN IP' 'startBooleanToggle' 'setSaveConsumer' 'setSavingRunnable'; do
  grep -Fq "$required" <<< "$config_screen_code" || {
    echo "Missing Fabric/Cloth Config setting-screen behavior: $required"
    exit 1
  }
done
client_options_code="$(javap -p -s -v -classpath "$jar" "$client_options")"
grep -Fq 'client.cfg' <<< "$client_options_code"
grep -Fq 'boolean hideWanIp ->' "$mapping"

bukkit_code="$(javap -p -s -v -classpath "$jar" "$bukkit")"
grep -Fq 'onEnable' <<< "$bukkit_code"
grep -Fq 'onDisable' <<< "$bukkit_code"
velocity_code="$(javap -p -s -v -classpath "$jar" "$velocity")"
grep -Fq 'descriptor: (Lcom/velocitypowered/api/event/proxy/ProxyInitializeEvent;)V' <<< "$velocity_code"
grep -Fq 'descriptor: (Lcom/velocitypowered/api/event/proxy/ProxyShutdownEvent;)V' <<< "$velocity_code"
grep -Fq 'com.google.inject.Inject' <<< "$velocity_code"
grep -Fq 'com.velocitypowered.api.plugin.annotation.DataDirectory' <<< "$velocity_code"
grep -Fq 'org/slf4j/Logger.info' <<< "$velocity_code"
grep -Fq 'org/slf4j/Logger.warn' <<< "$velocity_code"
grep -Fq 'org/slf4j/Logger.error' <<< "$velocity_code"
grep -B 1 -F 'public void onProxyInitialize(' src/main/velocity/VelocityNmpf.java | grep -Fq '@Subscribe'
grep -B 1 -F 'public void onProxyShutdown(' src/main/velocity/VelocityNmpf.java | grep -Fq '@Subscribe'
grep -Fq 'com.velocitypowered.api.event.Subscribe' <<< "$velocity_code"

bungee_code="$(javap -p -s -v -classpath "$jar" "$bungee")"
grep -Fq 'net.md_5.bungee.api.plugin.Plugin' <<< "$bungee_code"
grep -Fq 'onEnable' <<< "$bungee_code"
grep -Fq 'onDisable' <<< "$bungee_code"
sponge_code="$(javap -p -s -v -classpath "$jar" "$sponge")"
grep -Fq 'org.spongepowered.plugin.builtin.jvm.Plugin' <<< "$sponge_code"
grep -Fq 'org.spongepowered.api.event.Listener' <<< "$sponge_code"
grep -Fq 'org.spongepowered.api.event.lifecycle.StartedEngineEvent' <<< "$sponge_code"
grep -Fq 'org.spongepowered.api.event.lifecycle.StoppingEngineEvent' <<< "$sponge_code"
grep -Fq 'org.spongepowered.api.config.ConfigDir' <<< "$sponge_code"
grep -Fq 'org.spongepowered.api.Server' <<< "$sponge_code"
sponge_legacy_code="$(javap -p -s -v -classpath "$jar" "$sponge_legacy")"
grep -Fq 'org.spongepowered.api.plugin.Plugin' <<< "$sponge_legacy_code"
grep -Fq 'org.spongepowered.api.event.Listener' <<< "$sponge_legacy_code"
grep -Fq 'org.spongepowered.api.event.game.state.GameStartedServerEvent' <<< "$sponge_legacy_code"
grep -Fq 'org.spongepowered.api.event.game.state.GameStoppingServerEvent' <<< "$sponge_legacy_code"
grep -Fq 'org.spongepowered.api.config.ConfigDir' <<< "$sponge_legacy_code"
grep -Fq 'org/slf4j/Logger.info' <<< "$sponge_legacy_code"
grep -Fq 'org/slf4j/Logger.warn' <<< "$sponge_legacy_code"
grep -Fq 'org/slf4j/Logger.error' <<< "$sponge_legacy_code"

size="$(stat -c %s "$jar")"
echo "Universal JAR size: $size bytes"
if (( size >= max_size )); then
  echo "::error::Universal JAR is $size bytes; the $max_size-byte size limit is exceeded."
  exit 1
fi
