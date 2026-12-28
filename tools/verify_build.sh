#!/usr/bin/env bash
set -euo pipefail
set -x
version="${1:?Usage: verify_build.sh VERSION [MAX_SIZE_BYTES]}"
max_size="${2:-50000}"
[[ "$max_size" =~ ^[0-9]+$ ]] || { echo "MAX_SIZE_BYTES must be an integer"; exit 2; }
jar="build/libs/NMPF-$version.jar"
test -f "$jar"
mapfile -t jars < <(find . -type f -path '*/build/libs/*.jar' -print)
test "${#jars[@]}" -eq 1
test "${jars[0]#./}" = "$jar"

entries="$(jar tf "$jar")"
python3 tools/verify_forge172.py "$jar"
while IFS= read -r class_path; do
  class_name="${class_path%.class}"
  class_name="${class_name//\//.}"
  if javap -c -v -classpath "$jar" "$class_name" 2>/dev/null |
     grep -Eq 'invoke(static|special)[[:space:]].*InterfaceMethod'; then
    echo "Java 8 static/default interface invocation is not valid in a Java 7 class file: $class_name"
    exit 1
  fi
done < <(jar tf "$jar" | grep '[.]class$')
mapping="build/reports/proguard/universal.map"
mapped_class() {
  local value
  value="$(awk -v source="$1" '$1 == source && $2 == "->" { sub(/:$/, "", $3); print $3; exit }' "$mapping")"
  printf '%s\n' "${value:-$1}"
}
class_path() { printf '%s.class' "${1//.//}"; }
forge_handler="$(mapped_class io.github.that1tg.nmpf.platform.forge.ForgeNmpfHandler)"
forge_gui_handler="$(mapped_class io.github.that1tg.nmpf.platform.forge.ForgeGuiFactoryHandler)"
neo_handler="$(mapped_class io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpfHandler)"
fabric_handler="$(mapped_class io.github.that1tg.nmpf.platform.fabric.FabricNmpfHandler)"
test -n "$forge_handler" && test -n "$forge_gui_handler" && test -n "$neo_handler" && test -n "$fabric_handler"
adapters=(
  io.github.that1tg.nmpf.platform.bukkit.NmpfPlugin
  io.github.that1tg.nmpf.platform.fabric.FabricNmpf
  io.github.that1tg.nmpf.platform.fabric.FabricModMenu
  io.github.that1tg.nmpf.platform.forge.ForgeNmpf
  io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory
  io.github.that1tg.nmpf.bootstrap.NmpfBootstrap
  io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeNmpf
  io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeGuiFactory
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
bootstrap="${mapped[io.github.that1tg.nmpf.bootstrap.NmpfBootstrap]}"
bootstrap_internal="${bootstrap//.//}"
fabric="${mapped[io.github.that1tg.nmpf.platform.fabric.FabricNmpf]}"
fabric_menu="${mapped[io.github.that1tg.nmpf.platform.fabric.FabricModMenu]}"
config_screen="$(mapped_class io.github.that1tg.nmpf.core.NmpfConfigScreen)"
packed_dir="build/tmp/nmpf-packed-runtime"
python3 tools/verify_runtime_bundle.py "$jar" "$mapping" "$packed_dir"
while IFS= read -r class_file; do
  class_name="${class_file#"$packed_dir"/}"
  class_name="${class_name%.class}"
  class_name="${class_name//\//.}"
  if javap -c -v -classpath "$packed_dir:$jar" "$class_name" 2>/dev/null |
     grep -Eq 'invoke(static|special)[[:space:]].*InterfaceMethod'; then
    echo "Java 8 static/default interface invocation is not valid in a Java 7 class file: $class_name"
    exit 1
  fi
done < <(find "$packed_dir" -type f -name '*.class' -print)
for source in io.github.that1tg.nmpf.core.NmpfConfigScreen io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory\$ForgeConfigScreen io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeConfigScreen; do
  target="$(mapped_class "$source")"
  test -n "$target" || { echo "Missing ProGuard mapping for packed class $source"; exit 1; }
done
forge="${mapped[io.github.that1tg.nmpf.platform.forge.ForgeNmpf]}"
forge_gui="${mapped[io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory]}"
forge_legacy_config="$(mapped_class io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig)"
forge_gui_screen="$(mapped_class io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory\$ForgeConfigScreen)"
legacy="${mapped[io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeNmpf]}"
legacy_gui="${mapped[io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeGuiFactory]}"
legacy_screen="$(mapped_class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeConfigScreen)"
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
for descriptor in fabric.mod.json META-INF/mods.toml mcmod.info META-INF/neoforge.mods.toml velocity-plugin.json bungee.yml META-INF/sponge_plugins.json; do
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
legacy_gui_code="$(javap -p -s -v -classpath "$jar" "$legacy_gui")"
grep -Fq 'cpw.mods.fml.client.IModGuiFactory' <<< "$legacy_gui_code"
grep -Fq 'mainConfigGuiClass' <<< "$legacy_gui_code"
legacy_screen_code="$(javap -p -s -v -classpath "$packed_dir:$jar" "$legacy_screen")"
grep -Fq 'net.minecraft.client.gui.GuiScreen' <<< "$legacy_screen_code"
grep -Fq "$bootstrap_internal.a:(Ljava/lang/String;Ljava/lang/String;)Z" <<< "$legacy_screen_code"
grep -Fq "$bootstrap_internal.a:(Ljava/lang/String;Ljava/lang/String;Z)V" <<< "$legacy_screen_code"
grep -Fq "$bootstrap_internal.a:(Ljava/lang/String;Ljava/lang/String;[Ljava/lang/Class;[Ljava/lang/Object;)Ljava/lang/Object;" <<< "$legacy_screen_code"
forge_code="$(javap -p -s -v -classpath "$jar" "$forge")"
grep -Fq 'net.minecraftforge.fml.common.Mod' <<< "$forge_code"
grep -Fq 'value="nmpf"' <<< "$forge_code"
grep -Fq 'modid="nmpf"' <<< "$forge_code"


grep -Fq "$forge_gui" <<< "$forge_code"
forge_handler_code="$(javap -p -s -v -classpath "$packed_dir:$jar" "$forge_handler")"
grep -Fq 'com.google.common.eventbus.Subscribe' <<< "$forge_handler_code"
grep -Fq 'FMLServerStartedEvent' <<< "$forge_handler_code"
grep -Fq 'FMLServerStoppingEvent' <<< "$forge_handler_code"
test -f "$packed_dir/$(class_path "$forge_handler")"
forge_gui_code="$(javap -p -s -v -classpath "$jar" "$forge_gui")"
for required in 'mainConfigGuiClass' 'getHandlerFor' 'hasConfigGui' 'createConfigGui'; do
  grep -Fq "$required" <<< "$forge_gui_code" || {
    echo "Missing native Forge config GUI contract: $required"
    exit 1
  }
done
forge_gui_handler_code="$(javap -p -s -v -classpath "$packed_dir:$jar" "$forge_gui_handler")"
grep -Fq 'onConfigChanged' <<< "$forge_gui_handler_code"
grep -Fq 'net.minecraftforge.fml.common.eventhandler.SubscribeEvent' <<< "$forge_gui_handler_code"
test -f "$packed_dir/$(class_path "$forge_gui_handler")"
forge_legacy_config_code="$(javap -p -s -v -classpath "$packed_dir:$jar" "$forge_legacy_config")"
forge_gui_screen_code="$(javap -p -classpath "$packed_dir:$jar" "$forge_gui_screen")"
grep -Fq "net.minecraftforge.fml.client.config.GuiConfig" <<< "$forge_gui_screen_code"
grep -Fq "public $forge_gui_screen(net.minecraft.client.gui.GuiScreen)" <<< "$forge_gui_screen_code" || {
  echo "Forge config screen constructor is not public for reflective instantiation."
  exit 1
}
for required in 'load(boolean)' 'configuration(boolean)' 'saveAndRead()' 'net.minecraftforge.common.config.Configuration'; do
  grep -Fq "$required" <<< "$forge_legacy_config_code" || {
    echo "Missing legacy Forge configuration reflection method or type: $required"
    exit 1
  }
done
grep -Fq 'net.minecraftforge.common.config.Configuration' <<< "$forge_legacy_config_code"

grep -Fq '"modid": "nmpf"' <(unzip -p "$jar" mcmod.info)
grep -Fq 'ServerStartedEvent' <<< "$forge_handler_code"
grep -Fq 'ServerStoppingEvent' <<< "$forge_handler_code"
neo_code="$(javap -p -s -v -classpath "$jar" "$neo")"
grep -Fq 'net.neoforged.fml.common.Mod' <<< "$neo_code"
neo_handler_code="$(javap -p -s -v -classpath "$packed_dir:$jar" "$neo_handler")"
grep -Fq 'ServerStartedEvent' <<< "$neo_handler_code"
grep -Fq 'ServerStoppingEvent' <<< "$neo_handler_code"
grep -Fq 'descriptor: (Lnet/neoforged/fml/ModContainer;)V' <<< "$neo_handler_code" || {
  echo "The reflected NeoForge handler constructor descriptor changed."
  exit 1
}
test -f "$packed_dir/$(class_path "$neo_handler")"


fabric_code="$(javap -p -s -v -classpath "$jar" "$fabric")"
grep -Fq 'net.fabricmc.api.ModInitializer' <<< "$fabric_code"
grep -Fq 'onInitialize' <<< "$fabric_code"
test -f "$packed_dir/$(class_path "$fabric_handler")"

# Verify the actual packaged Mod Menu API implementation and its settings
# screen wiring, rather than checking only the fabric.mod.json entrypoint.
fabric_menu_code="$(javap -p -s -v -classpath "$jar" "$fabric_menu")"
grep -Fq 'com.terraformersmc.modmenu.api.ModMenuApi' <<< "$fabric_menu_code"
grep -Fq 'com.terraformersmc.modmenu.api.ConfigScreenFactory' <<< "$fabric_menu_code"
grep -Fq 'getModConfigScreenFactory' <<< "$fabric_menu_code"
config_screen_code="$(javap -p -s -v -classpath "$packed_dir:$jar" "$config_screen")"
for required in 'me.shedaniel.clothconfig2.api.ConfigBuilder' 'Hide WAN IP' 'startBooleanToggle' 'setSaveConsumer' 'setSavingRunnable'; do
  grep -Fq "$required" <<< "$config_screen_code" || {
    echo "Missing Fabric/Cloth Config setting-screen behavior: $required"
    exit 1
  }
done
runtime_options_code="$(javap -p -s -v -classpath "$packed_dir:$jar" "$(mapped_class io.github.that1tg.nmpf.core.NmpfRuntime)")"
grep -Fq 'client.cfg' <<< "$runtime_options_code"
grep -Fq 'loadClientOptions(java.nio.file.Path)' <<< "$runtime_options_code"
grep -Fq 'saveClientOptions()' <<< "$runtime_options_code"
grep -Fq 'descriptor: (Ljava/nio/file/Path;Ljava/util/logging/Logger;Ljava/lang/Object;)V' <<< "$runtime_options_code" || {
  echo "The reflected NmpfRuntime constructor descriptor changed."
  exit 1
}
grep -Fq 'public static volatile boolean hideWanIp;' <<< "$runtime_options_code" || {
  echo "The reflected NmpfRuntime.hideWanIp field is not public."
  exit 1
}
grep -Fq 'hideWanIp -> hideWanIp' "$mapping" || {
  echo "The reflected NmpfRuntime.hideWanIp field name was changed by ProGuard."
  exit 1
}

bukkit_code="$(javap -p -s -v -classpath "$jar" "$bukkit")"
grep -Fq 'onEnable' <<< "$bukkit_code"
grep -Fq 'onDisable' <<< "$bukkit_code"
velocity_code="$(javap -p -s -v -classpath "$jar" "$velocity")"
grep -Fq 'descriptor: (Lcom/velocitypowered/api/event/proxy/ProxyInitializeEvent;)V' <<< "$velocity_code"
grep -Fq 'descriptor: (Lcom/velocitypowered/api/event/proxy/ProxyShutdownEvent;)V' <<< "$velocity_code"
grep -Fq 'com.google.inject.Inject' <<< "$velocity_code"
grep -Fq 'com.velocitypowered.api.plugin.annotation.DataDirectory' <<< "$velocity_code"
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

size="$(stat -c %s "$jar")"
echo "Universal JAR size: $size bytes"
if (( size >= max_size )); then
  echo "::error::Universal JAR is $size bytes; the $max_size-byte size limit is exceeded."
  exit 1
fi
 "$mapping" || {
  echo "The reflected NmpfRuntime.hideWanIp field name was changed by ProGuard."
  exit 1
}

bukkit_code="$(javap -p -s -v -classpath "$jar" "$bukkit")"
grep -Fq 'onEnable' <<< "$bukkit_code"
grep -Fq 'onDisable' <<< "$bukkit_code"
velocity_code="$(javap -p -s -v -classpath "$jar" "$velocity")"
grep -Fq 'descriptor: (Lcom/velocitypowered/api/event/proxy/ProxyInitializeEvent;)V' <<< "$velocity_code"
grep -Fq 'descriptor: (Lcom/velocitypowered/api/event/proxy/ProxyShutdownEvent;)V' <<< "$velocity_code"
grep -Fq 'com.google.inject.Inject' <<< "$velocity_code"
grep -Fq 'com.velocitypowered.api.plugin.annotation.DataDirectory' <<< "$velocity_code"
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

size="$(stat -c %s "$jar")"
echo "Universal JAR size: $size bytes"
if (( size >= max_size )); then
  echo "::error::Universal JAR is $size bytes; the $max_size-byte size limit is exceeded."
  exit 1
fi
 "$mapping" || {
  echo "The reflected NmpfRuntime.hideWanIp field name was changed by ProGuard."
  exit 1
}

bukkit_code="$(javap -p -s -v -classpath "$jar" "$bukkit")"
grep -Fq 'onEnable' <<< "$bukkit_code"
grep -Fq 'onDisable' <<< "$bukkit_code"
velocity_code="$(javap -p -s -v -classpath "$jar" "$velocity")"
grep -Fq 'descriptor: (Lcom/velocitypowered/api/event/proxy/ProxyInitializeEvent;)V' <<< "$velocity_code"
grep -Fq 'descriptor: (Lcom/velocitypowered/api/event/proxy/ProxyShutdownEvent;)V' <<< "$velocity_code"
grep -Fq 'com.google.inject.Inject' <<< "$velocity_code"
grep -Fq 'com.velocitypowered.api.plugin.annotation.DataDirectory' <<< "$velocity_code"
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

size="$(stat -c %s "$jar")"
echo "Universal JAR size: $size bytes"
if (( size >= max_size )); then
  echo "::error::Universal JAR is $size bytes; the $max_size-byte size limit is exceeded."
  exit 1
fi
 "$mapping" || {
  echo "The reflected NmpfRuntime.hideWanIp field name was changed by ProGuard."
  exit 1
}

bukkit_code="$(javap -p -s -v -classpath "$jar" "$bukkit")"
grep -Fq 'onEnable' <<< "$bukkit_code"
grep -Fq 'onDisable' <<< "$bukkit_code"
velocity_code="$(javap -p -s -v -classpath "$jar" "$velocity")"
grep -Fq 'descriptor: (Lcom/velocitypowered/api/event/proxy/ProxyInitializeEvent;)V' <<< "$velocity_code"
grep -Fq 'descriptor: (Lcom/velocitypowered/api/event/proxy/ProxyShutdownEvent;)V' <<< "$velocity_code"
grep -Fq 'com.google.inject.Inject' <<< "$velocity_code"
grep -Fq 'com.velocitypowered.api.plugin.annotation.DataDirectory' <<< "$velocity_code"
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

size="$(stat -c %s "$jar")"
echo "Universal JAR size: $size bytes"
if (( size >= max_size )); then
  echo "::error::Universal JAR is $size bytes; the $max_size-byte size limit is exceeded."
  exit 1
fi
