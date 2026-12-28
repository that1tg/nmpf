# Keep loader metadata annotations, but allow adapter classes to use compact names.
-keepattributes RuntimeVisibleAnnotations,LocalVariableTypeTable
-adaptresourcefilecontents fabric.mod.json,plugin.yml,bungee.yml,mcmod.info,velocity-plugin.json,META-INF/sponge_plugins.json

# Keep the Java 8 runtime bytecode compact, then the deterministic JAR
# compressor changes only the class-file major version 52 -> 51. ASM 4.1
# supports Java 7 CONSTANT_InvokeDynamic; Java 8 remains the minimum runtime.
-target 1.8

# Repackage into a short, non-empty package. Velocity 3.4's legacy lambda
# generator defines helper classes in the plugin package and rejects the default package.
-repackageclasses a

# The descriptors are rewritten by -adaptresourcefilecontents. Keep loader-
# required members by their original names while allowing adapter class names
# and method bodies to be optimized.
-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.bukkit.NmpfPlugin
-keepclassmembers class io.github.that1tg.nmpf.platform.bukkit.NmpfPlugin {
    public <init>();
    public void onEnable();
    public void onDisable();
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.fabric.FabricNmpf
-keepclassmembers class io.github.that1tg.nmpf.platform.fabric.FabricNmpf {
    public <init>();
    public void onInitialize();
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.fabric.FabricModMenu
-keepclassmembers class io.github.that1tg.nmpf.platform.fabric.FabricModMenu {
    public <init>();
    public com.terraformersmc.modmenu.api.ConfigScreenFactory getModConfigScreenFactory();
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.forge.ForgeNmpf
-keepclassmembers class io.github.that1tg.nmpf.platform.forge.ForgeNmpf {
    public <init>();
    @com.google.common.eventbus.Subscribe public void onLegacyFmlEvent(java.lang.Object);
}

-keep,allowoptimization class io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory { *; }
-keep,allowoptimization class io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory$ForgeConfigScreen { *; }
-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig { *; }

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeNmpf
-keepclassmembers class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeNmpf {
    public <init>();
    public void onServerStarted(cpw.mods.fml.common.event.FMLServerStartedEvent);
    public void onServerStopping(cpw.mods.fml.common.event.FMLServerStoppingEvent);
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpf
-keepclassmembers class io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpf {
    public <init>(net.neoforged.fml.ModContainer);
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.velocity.VelocityNmpf
-keepclassmembers class io.github.that1tg.nmpf.platform.velocity.VelocityNmpf {
    public <init>();
    @com.velocitypowered.api.event.Subscribe public void onProxyInitialize(com.velocitypowered.api.event.proxy.ProxyInitializeEvent);
    @com.velocitypowered.api.event.Subscribe public void onProxyShutdown(com.velocitypowered.api.event.proxy.ProxyShutdownEvent);
    @com.google.inject.Inject <fields>;
    @com.velocitypowered.api.plugin.annotation.DataDirectory <fields>;
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.bungeecord.BungeeNmpf
-keepclassmembers class io.github.that1tg.nmpf.platform.bungeecord.BungeeNmpf {
    public <init>();
    public void onEnable();
    public void onDisable();
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.sponge.SpongeNmpf
-keepclassmembers class io.github.that1tg.nmpf.platform.sponge.SpongeNmpf {
    public <init>();
    @org.spongepowered.api.event.Listener public void onServerStart(org.spongepowered.api.event.lifecycle.StartedEngineEvent);
    @org.spongepowered.api.event.Listener public void onServerStop(org.spongepowered.api.event.lifecycle.StoppingEngineEvent);
    @com.google.inject.Inject <fields>;
    @org.spongepowered.api.config.ConfigDir <fields>;
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.spongelegacy.SpongeLegacyNmpf
-keepclassmembers class io.github.that1tg.nmpf.platform.spongelegacy.SpongeLegacyNmpf {
    public <init>();
    @org.spongepowered.api.event.Listener public void onServerStart(org.spongepowered.api.event.game.state.GameStartedServerEvent);
    @org.spongepowered.api.event.Listener public void onServerStop(org.spongepowered.api.event.game.state.GameStoppingServerEvent);
    @com.google.inject.Inject <fields>;
    @org.spongepowered.api.config.ConfigDir <fields>;
}

# Preserve the runtime constructor used by the Java compatibility smoke test.
-keepclassmembers class io.github.that1tg.nmpf.core.NmpfRuntime {
    public <init>(...);
}

-allowaccessmodification
-optimizeaggressively
-optimizationpasses 40
-mergeinterfacesaggressively
-overloadaggressively


# The compact root loader is the only class that is directly linked to the packed runtime.
-keep class io.github.that1tg.nmpf.bootstrap.NmpfBootstrap { *; }
-keep class io.github.that1tg.nmpf.bootstrap.NmpfBootstrap$RuntimeClassLoader { *; }

# These classes are loaded reflectively from the runtime resource.
-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.core.NmpfRuntime { *; }
-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.core.NmpfRuntime$Log { *; }
-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.core.NmpfClientOptions { *; }
-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.core.NmpfConfigScreen { *; }
-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig { *; }
-keepclassmembers class io.github.that1tg.nmpf.core.NmpfRuntime {
    public <init>(java.nio.file.Path,io.github.that1tg.nmpf.core.NmpfRuntime$Log,java.lang.Object);
    public void start();
    public void stop();
}
-keepclassmembers class io.github.that1tg.nmpf.core.NmpfRuntime$Log {
    public void log(int,java.lang.String);
}
-keepclassmembers class io.github.that1tg.nmpf.core.NmpfClientOptions {
    public static volatile boolean hideWanIp;
    public static synchronized void load(java.nio.file.Path);
    public static synchronized void save();
}
-keepclassmembers class io.github.that1tg.nmpf.core.NmpfConfigScreen {
    public static boolean available();
    public static java.lang.Object create(java.lang.Object,java.lang.String);
}
-keepclassmembers class io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig {
    static boolean load(boolean);
    static net.minecraftforge.common.config.Configuration configuration(boolean);
    static boolean saveAndRead();
}


# Forge 1.7.2-1.7.10 discovers this GUI factory and its screen by class name.
-keep class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeGuiFactory { *; }
-keep class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeConfigScreen { *; }
