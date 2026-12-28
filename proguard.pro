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
-keep,allowoptimization class io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig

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

# The compact bootstrap stays in the outer JAR; runtime internals are loaded
# from the nested runtime archive. Keep only names and members used reflectively.
-keep,allowoptimization class io.github.that1tg.nmpf.bootstrap.NmpfBootstrap { *; }

-keep,allowoptimization class io.github.that1tg.nmpf.core.NmpfRuntime
-keepclassmembers class io.github.that1tg.nmpf.core.NmpfRuntime {
    public <init>(java.nio.file.Path,io.github.that1tg.nmpf.core.NmpfRuntime$Log,java.lang.Object);
    public void start();
    public void stop();
}

-keep,allowoptimization interface io.github.that1tg.nmpf.core.NmpfRuntime$Log
-keepclassmembers interface io.github.that1tg.nmpf.core.NmpfRuntime$Log {
    public void log(int,java.lang.String);
}

-keep,allowoptimization class io.github.that1tg.nmpf.core.NmpfClientOptions
-keepclassmembers class io.github.that1tg.nmpf.core.NmpfClientOptions {
    public static volatile boolean hideWanIp;
    public static synchronized void load(java.nio.file.Path);
    public static synchronized void save();
}

-keep,allowoptimization class io.github.that1tg.nmpf.core.NmpfConfigScreen
-keepclassmembers class io.github.that1tg.nmpf.core.NmpfConfigScreen {
    public static boolean available();
    public static java.lang.Object create(java.lang.Object,java.lang.String);
}

-keep,allowoptimization class io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig
-keepclassmembers class io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig {
    static boolean load(boolean);
    static net.minecraftforge.common.config.Configuration configuration(boolean);
    static boolean saveAndRead();
}

# These classes are addressed by Forge's string-based GUI-factory metadata.
-keep,allowoptimization class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeGuiFactory
-keepclassmembers class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeGuiFactory {
    public <init>();
    public void initialize(net.minecraft.client.Minecraft);
    public java.lang.Class mainConfigGuiClass();
    public java.util.Set runtimeGuiCategories();
    public cpw.mods.fml.client.IModGuiFactory$RuntimeOptionGuiHandler getHandlerFor(cpw.mods.fml.client.IModGuiFactory$RuntimeOptionCategoryElement);
}
-keep,allowoptimization class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeConfigScreen
-keepclassmembers class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeConfigScreen {
    public <init>(net.minecraft.client.gui.GuiScreen);
    public void initGui();
    protected void actionPerformed(net.minecraft.client.gui.GuiButton);
    public void onGuiClosed();
    public void drawScreen(int,int,float);
}

-keep,allowoptimization class io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory$ForgeConfigScreen
-keepclassmembers class io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory$ForgeConfigScreen {
    public <init>(net.minecraft.client.gui.GuiScreen);
}

# Adapter implementation classes are loaded through NmpfBootstrap's URLClassLoader.
# Keep class identities and only their constructor / reflected event entrypoints.
-keep,allowoptimization class io.github.that1tg.nmpf.platform.forge.ForgeNmpfHandler
-keepclassmembers class io.github.that1tg.nmpf.platform.forge.ForgeNmpfHandler {
    public <init>();
    @com.google.common.eventbus.Subscribe public void onLegacyFmlEvent(java.lang.Object);
}

-keep,allowoptimization class io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpfHandler
-keepclassmembers class io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpfHandler {
    public <init>(net.neoforged.fml.ModContainer);
}

-keep,allowoptimization class io.github.that1tg.nmpf.platform.fabric.FabricNmpfHandler
-keepclassmembers class io.github.that1tg.nmpf.platform.fabric.FabricNmpfHandler {
    public <init>();
}

-keep,allowoptimization class io.github.that1tg.nmpf.platform.forge.ForgeGuiFactoryHandler
-keepclassmembers class io.github.that1tg.nmpf.platform.forge.ForgeGuiFactoryHandler {
    public <init>();
    public void initialize(net.minecraft.client.Minecraft);
    public java.lang.Class mainConfigGuiClass();
    public net.minecraft.client.gui.GuiScreen createConfigGui(net.minecraft.client.gui.GuiScreen);
    @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
    public void onConfigChanged(net.minecraftforge.fml.client.event.ConfigChangedEvent$OnConfigChangedEvent);
}
