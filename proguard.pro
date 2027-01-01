# Keep loader metadata annotations, but allow adapter classes to use compact names.
-keepattributes RuntimeVisibleAnnotations,Signature,LocalVariableTable,LocalVariableTypeTable
-optimizationpasses 5
-overloadaggressively
-adaptresourcefilecontents fabric.mod.json,plugin.yml,bungee.yml,mcmod.info,velocity-plugin.json,META-INF/sponge_plugins.json
-adaptclassstrings

# Keep the Java 8 runtime bytecode compact, then the deterministic JAR
# compressor changes only the class-file major version 52 -> 51. ASM 4.1
# supports Java 7 CONSTANT_InvokeDynamic; Java 8 remains the minimum runtime.
-target 1.8

# Repackage into a short, non-empty package. Velocity 3.4's legacy lambda
# generator defines helper classes in the plugin package and rejects the default package.
-repackageclasses a

# Platform metadata names the adapter classes directly. Keep only the entrypoints
# invoked by the loaders; allow shrinking of private implementation details.
-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.bukkit.NmpfPlugin {
    public <init>();
    public void onEnable();
    public void onDisable();
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.fabric.FabricNmpf {
    public <init>();
    public void onInitialize();
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.fabric.FabricModMenu {
    public <init>();
    public com.terraformersmc.modmenu.api.ConfigScreenFactory getModConfigScreenFactory();
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.forge.ForgeNmpf {
    public <init>();
}
# FML discovers these callbacks through @Mod.EventHandler at runtime.
-keepclassmembers class io.github.that1tg.nmpf.platform.forge.ForgeNmpf {
    @net.minecraftforge.fml.common.Mod$EventHandler
    public void onLegacyServerStarted(net.minecraftforge.fml.common.event.FMLServerStartedEvent);
    @net.minecraftforge.fml.common.Mod$EventHandler
    public void onLegacyServerStopping(net.minecraftforge.fml.common.event.FMLServerStoppingEvent);
}

-keep,allowoptimization class io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory {
    public <init>();
    public void initialize(net.minecraft.client.Minecraft);
    public java.lang.Class mainConfigGuiClass();
    public cpw.mods.fml.client.IModGuiFactory$RuntimeOptionGuiHandler getHandlerFor(cpw.mods.fml.client.IModGuiFactory$RuntimeOptionCategoryElement);
    public boolean hasConfigGui();
    public net.minecraft.client.gui.GuiScreen createConfigGui(net.minecraft.client.gui.GuiScreen);
    public java.util.Set runtimeGuiCategories();
}

-keep,allowobfuscation class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeNmpf {
    public <init>();
    public void onServerStarted(cpw.mods.fml.common.event.FMLServerStartedEvent);
    public void onServerStopping(cpw.mods.fml.common.event.FMLServerStoppingEvent);
}

-keep,allowobfuscation class io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpf {
    public <init>(net.neoforged.fml.ModContainer);
}

-keep,allowobfuscation class io.github.that1tg.nmpf.platform.velocity.VelocityNmpf {
    public <init>();
    public void onProxyInitialize(com.velocitypowered.api.event.proxy.ProxyInitializeEvent);
    public void onProxyShutdown(com.velocitypowered.api.event.proxy.ProxyShutdownEvent);
}
-keepclassmembers class io.github.that1tg.nmpf.platform.velocity.VelocityNmpf {
    @com.google.inject.Inject <fields>;
    @com.velocitypowered.api.plugin.annotation.DataDirectory <fields>;
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.bungeecord.BungeeNmpf {
    public <init>();
    public void onEnable();
    public void onDisable();
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.sponge.SpongeNmpf {
    public <init>();
}
-keepclassmembers class io.github.that1tg.nmpf.platform.sponge.SpongeNmpf {
    @org.spongepowered.api.event.Listener
    public void onServerStart(org.spongepowered.api.event.lifecycle.StartedEngineEvent);
    @org.spongepowered.api.event.Listener
    public void onServerStop(org.spongepowered.api.event.lifecycle.StoppingEngineEvent);
    @com.google.inject.Inject <fields>;
    @org.spongepowered.api.config.ConfigDir <fields>;
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.spongelegacy.SpongeLegacyNmpf {
    public <init>();
}
-keepclassmembers class io.github.that1tg.nmpf.platform.spongelegacy.SpongeLegacyNmpf {
    @org.spongepowered.api.event.Listener
    public void onServerStart(org.spongepowered.api.event.game.state.GameStartedServerEvent);
    @org.spongepowered.api.event.Listener
    public void onServerStop(org.spongepowered.api.event.game.state.GameStoppingServerEvent);
    @com.google.inject.Inject <fields>;
    @org.spongepowered.api.config.ConfigDir <fields>;
}

# The bootstrap is directly referenced by the outer adapters, with additional
# entrypoints selected reflectively by Forge and legacy GUI factories.
-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.bootstrap.NmpfBootstrap {
    public static void start(java.nio.file.Path,java.lang.Object);
    public static void stop();
    public static java.lang.Object call(java.lang.String,java.lang.String,java.lang.Class[],java.lang.Object[]);
    public static boolean getBoolean(java.lang.String,java.lang.String);
    public static void setBoolean(java.lang.String,java.lang.String,boolean);
    public static java.lang.String getString(java.lang.String,java.lang.String);
    public static void setString(java.lang.String,java.lang.String,java.lang.String);
    public static java.lang.Object createNestedHandler(java.lang.String);
    public static java.lang.Object createNestedHandler(java.lang.String,java.lang.Class[],java.lang.Object[]);
    public static java.lang.Object invokeNested(java.lang.Object,java.lang.String,java.lang.Class[],java.lang.Object[]);
    public static java.lang.Class nestedClass(java.lang.String);
}
-keepclassmembers class io.github.that1tg.nmpf.bootstrap.NmpfBootstrap {
    public static java.lang.String getString(java.lang.String,java.lang.String);
    public static void setString(java.lang.String,java.lang.String,java.lang.String);
}
# Preserve only methods reached reflectively in the nested runtime.
-keep,allowobfuscation class io.github.that1tg.nmpf.core.NmpfRuntime {
    public static volatile boolean hideWanIp;
    public static volatile boolean enabledOption;
    public static volatile java.lang.String javaPortOption;
    public static volatile java.lang.String motdLine1Option;
    public static volatile java.lang.String motdLine2Option;
    public static volatile java.lang.String otherServicesOption;
    public static volatile java.lang.String gatewayOption;
    public static volatile java.lang.String protocolOption;
    public static volatile boolean closePortsOnStopOption;
    public static synchronized void loadClientOptions(java.nio.file.Path);
    public static synchronized void migrateLegacySpecConfig(java.nio.file.Path);
    public static synchronized void saveClientOptions();
    public static synchronized java.lang.String getServicePortOption(int);
    public static synchronized void setServicePortOption(int,java.lang.String);
    public static synchronized void setAdditionalPortsFromText(java.lang.String);
    public <init>(java.nio.file.Path,java.util.logging.Logger,java.lang.Object);
    public void start();
    public void stop();
}

# These two methods are invoked by name from the outer loader adapters.
# Keep their exact names and descriptors while allowing the runtime class itself
# to be repackaged and its other implementation details to be optimized.
-keepclassmembers class io.github.that1tg.nmpf.core.NmpfRuntime {
    public static volatile boolean hideWanIp;
    public static volatile boolean enabledOption;
    public static volatile java.lang.String javaPortOption;
    public static volatile java.lang.String motdLine1Option;
    public static volatile java.lang.String motdLine2Option;
    public static volatile java.lang.String otherServicesOption;
    public static volatile java.lang.String gatewayOption;
    public static volatile java.lang.String protocolOption;
    public static volatile boolean closePortsOnStopOption;
    public static synchronized void loadClientOptions(java.nio.file.Path);
    public static synchronized void migrateLegacySpecConfig(java.nio.file.Path);
    public static synchronized void saveClientOptions();
    public static synchronized java.lang.String getServicePortOption(int);
    public static synchronized void setServicePortOption(int,java.lang.String);
    public static synchronized void setAdditionalPortsFromText(java.lang.String);
    public void start();
    public void stop();
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.core.NmpfConfigScreen {
    public static boolean available();
    public static java.lang.Object create(java.lang.Object,java.lang.String);
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig
-keepclassmembers class io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig {
    boolean load(boolean);
    net.minecraftforge.common.config.Configuration configuration(boolean);
    boolean saveAndRead();
}

# Legacy Forge discovers its factory and screen through string-based metadata.
-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeGuiFactory {
    public <init>();
    public void initialize(net.minecraft.client.Minecraft);
    public java.lang.Class mainConfigGuiClass();
    public java.util.Set runtimeGuiCategories();
    public cpw.mods.fml.client.IModGuiFactory$RuntimeOptionGuiHandler getHandlerFor(cpw.mods.fml.client.IModGuiFactory$RuntimeOptionCategoryElement);
}
-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeConfigScreen {
    public <init>(net.minecraft.client.gui.GuiScreen);
    public void initGui();
    protected void actionPerformed(net.minecraft.client.gui.GuiButton);
    public void onGuiClosed();
    public void drawScreen(int,int,float);
}

-keep,allowobfuscation class io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory$ForgeConfigScreen {
    public <init>(net.minecraft.client.gui.GuiScreen);
}

# Nested handlers are loaded by class name. Keep their constructors and the
# methods invoked by loader event buses; shrink everything else.
-keep,allowobfuscation class io.github.that1tg.nmpf.platform.forge.ForgeNmpfHandler {
    public <init>();
}
# Invoked reflectively by the Forge @Mod.EventHandler methods above.
-keepclassmembers class io.github.that1tg.nmpf.platform.forge.ForgeNmpfHandler {
    public void startLegacyServer(java.lang.Object);
    public void stopLegacyServer();
}
-keep,allowobfuscation class io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpfHandler {
    public <init>(net.neoforged.fml.ModContainer);
}
-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.fabric.FabricNmpfHandler {
    public <init>();
}
-keep,allowobfuscation class io.github.that1tg.nmpf.platform.forge.ForgeGuiFactoryHandler {
    public <init>();
    public void initialize(net.minecraft.client.Minecraft);
    public java.lang.Class mainConfigGuiClass();
    public net.minecraft.client.gui.GuiScreen createConfigGui(net.minecraft.client.gui.GuiScreen);
}
-keepclassmembers class io.github.that1tg.nmpf.platform.forge.ForgeGuiFactoryHandler {
    @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
    public void onConfigChanged(net.minecraftforge.fml.client.event.ConfigChangedEvent$OnConfigChangedEvent);
}
# Runtime method names used as string literals by platform adapters.
-keepclassmembers class io.github.that1tg.nmpf.core.NmpfConfigScreen {
    public static boolean available();
    public static java.lang.Object create(java.lang.Object,java.lang.String);
}
-keepclassmembers class io.github.that1tg.nmpf.platform.forge.ForgeGuiFactoryHandler {
    public void initialize(net.minecraft.client.Minecraft);
    public java.lang.Class mainConfigGuiClass();
    public net.minecraft.client.gui.GuiScreen createConfigGui(net.minecraft.client.gui.GuiScreen);
}

# Permit package flattening and access adjustment during whole-program shrinking.
-allowaccessmodification


# Preserve exact reflective entry points used by the configuration-save refresh path.
-keepclassmembers class io.github.that1tg.nmpf.bootstrap.NmpfBootstrap {
    public static synchronized boolean refresh();
}
-keepclassmembers class io.github.that1tg.nmpf.core.NmpfRuntime {
    public static void saveClientOptionsAndRefresh();
    public void announceConfigurationRefresh();
    public void stopAndUnmap();
}


# Keep command bridges invoked reflectively by the platform adapters.
-keepclassmembers class io.github.that1tg.nmpf.bootstrap.NmpfBootstrap {
    public static void executeCommand(java.lang.Object,java.lang.String[]);
    public static void registerServerCommands(java.lang.Object);
    public static boolean registerBrigadierDispatcher(java.lang.Object);
}
-keepclassmembers class io.github.that1tg.nmpf.core.NmpfRuntime {
    public static void refreshClientRuntime();
    public void executeCommand(java.lang.Object,java.lang.String[]);
    public int stopAndUnmap();
}
-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.bungeecord.NmpfBungeeCommand {
    public <init>();
    public void execute(net.md_5.bungee.api.CommandSender,java.lang.String[]);
}
-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.velocity.NmpfVelocityCommand {
    public <init>();
    public void execute(com.velocitypowered.api.command.SimpleCommand$Invocation);
    public boolean hasPermission(com.velocitypowered.api.command.SimpleCommand$Invocation);
}
-keepclassmembers class io.github.that1tg.nmpf.platform.sponge.SpongeNmpf {
    @org.spongepowered.api.event.Listener
    public void registerNmpfCommand(org.spongepowered.api.event.lifecycle.RegisterCommandEvent);
}
-keepclassmembers class io.github.that1tg.nmpf.platform.spongelegacy.SpongeLegacyNmpf {
    public void registerNmpfCommand();
}
