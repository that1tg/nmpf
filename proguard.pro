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

-keep,allowoptimization class io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory {
    public <init>();
    public void initialize(net.minecraft.client.Minecraft);
    public java.lang.Class mainConfigGuiClass();
    public cpw.mods.fml.client.IModGuiFactory$RuntimeOptionGuiHandler getHandlerFor(cpw.mods.fml.client.IModGuiFactory$RuntimeOptionCategoryElement);
    public boolean hasConfigGui();
    public net.minecraft.client.gui.GuiScreen createConfigGui(net.minecraft.client.gui.GuiScreen);
    public java.util.Set runtimeGuiCategories();
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeNmpf {
    public <init>();
    public void onServerStarted(cpw.mods.fml.common.event.FMLServerStartedEvent);
    public void onServerStopping(cpw.mods.fml.common.event.FMLServerStoppingEvent);
}

-keep,allowoptimization class io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpf {
    public <init>(net.neoforged.fml.ModContainer);
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.velocity.VelocityNmpf {
    public <init>();
    @com.velocitypowered.api.event.Subscribe public void onProxyInitialize(com.velocitypowered.api.event.proxy.ProxyInitializeEvent);
    @com.velocitypowered.api.event.Subscribe public void onProxyShutdown(com.velocitypowered.api.event.proxy.ProxyShutdownEvent);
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
    @org.spongepowered.api.event.Listener public void onServerStart(org.spongepowered.api.event.lifecycle.StartedEngineEvent);
    @org.spongepowered.api.event.Listener public void onServerStop(org.spongepowered.api.event.lifecycle.StoppingEngineEvent);
    @com.google.inject.Inject <fields>;
    @org.spongepowered.api.config.ConfigDir <fields>;
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.spongelegacy.SpongeLegacyNmpf {
    public <init>();
    @org.spongepowered.api.event.Listener public void onServerStart(org.spongepowered.api.event.game.state.GameStartedServerEvent);
    @org.spongepowered.api.event.Listener public void onServerStop(org.spongepowered.api.event.game.state.GameStoppingServerEvent);
    @com.google.inject.Inject <fields>;
    @org.spongepowered.api.config.ConfigDir <fields>;
}

# The bootstrap is directly referenced by the outer adapters, with additional
# entrypoints selected reflectively by Forge and legacy GUI factories.
-keep,allowoptimization class io.github.that1tg.nmpf.bootstrap.NmpfBootstrap {
    public static java.lang.Object start(java.nio.file.Path,java.lang.Object);
    public static void stop(java.lang.Object);
    public static void loadClientOptions(java.nio.file.Path);
    public static void saveClientOptions();
    public static boolean hideWanIp();
    public static void setHideWanIp(boolean);
    public static boolean clientConfigAvailable();
    public static java.lang.Object createClientConfigScreen(java.lang.Object,java.lang.String);
    public static boolean loadForgeClientConfig(boolean);
    public static java.lang.Object forgeClientConfiguration(boolean);
    public static boolean saveForgeClientConfig();
    public static java.lang.Class forgeConfigScreenClass();
    public static java.lang.Object createForgeConfigScreen(java.lang.Object);
    public static java.lang.Class nestedClass(java.lang.String);
    public java.lang.Object invoke(java.lang.Object,java.lang.reflect.Method,java.lang.Object[]);
}

# Preserve only methods reached reflectively in the nested runtime.
-keep,allowoptimization class io.github.that1tg.nmpf.core.NmpfRuntime {
    public <init>(java.nio.file.Path,io.github.that1tg.nmpf.core.NmpfRuntime$Log,java.lang.Object);
    public void start();
    public void stop();
}

-keep,allowoptimization interface io.github.that1tg.nmpf.core.NmpfRuntime$Log {
    public void log(int,java.lang.String);
}

-keep,allowoptimization class io.github.that1tg.nmpf.core.NmpfClientOptions {
    public static volatile boolean hideWanIp;
    public static synchronized void load(java.nio.file.Path);
    public static synchronized void save();
}

-keep,allowoptimization class io.github.that1tg.nmpf.core.NmpfConfigScreen {
    public static boolean available();
    public static java.lang.Object create(java.lang.Object,java.lang.String);
}

-keep,allowoptimization class io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig {
    static boolean load(boolean);
    static net.minecraftforge.common.config.Configuration configuration(boolean);
    static boolean saveAndRead();
}

# Legacy Forge discovers its factory and screen through string-based metadata.
-keep,allowoptimization class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeGuiFactory {
    public <init>();
    public void initialize(net.minecraft.client.Minecraft);
    public java.lang.Class mainConfigGuiClass();
    public java.util.Set runtimeGuiCategories();
    public cpw.mods.fml.client.IModGuiFactory$RuntimeOptionGuiHandler getHandlerFor(cpw.mods.fml.client.IModGuiFactory$RuntimeOptionCategoryElement);
}
-keep,allowoptimization class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeConfigScreen {
    public <init>(net.minecraft.client.gui.GuiScreen);
    public void initGui();
    protected void actionPerformed(net.minecraft.client.gui.GuiButton);
    public void onGuiClosed();
    public void drawScreen(int,int,float);
}

-keep,allowoptimization class io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory$ForgeConfigScreen {
    public <init>(net.minecraft.client.gui.GuiScreen);
}

# Nested handlers are loaded by class name. Keep their constructors and the
# methods invoked by loader event buses; shrink everything else.
-keep,allowoptimization class io.github.that1tg.nmpf.platform.forge.ForgeNmpfHandler {
    public <init>();
    @com.google.common.eventbus.Subscribe public void onLegacyFmlEvent(java.lang.Object);
}
-keep,allowoptimization class io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpfHandler {
    public <init>(net.neoforged.fml.ModContainer);
}
-keep,allowoptimization class io.github.that1tg.nmpf.platform.fabric.FabricNmpfHandler {
    public <init>();
}
-keep,allowoptimization class io.github.that1tg.nmpf.platform.forge.ForgeGuiFactoryHandler {
    public <init>();
    public void initialize(net.minecraft.client.Minecraft);
    public java.lang.Class mainConfigGuiClass();
    public net.minecraft.client.gui.GuiScreen createConfigGui(net.minecraft.client.gui.GuiScreen);
    @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
    public void onConfigChanged(net.minecraftforge.fml.client.event.ConfigChangedEvent$OnConfigChangedEvent);
}

# Restore the aggressive whole-program optimizer used by the original size budget.
-allowaccessmodification
-optimizeaggressively
-optimizationpasses 40
-mergeinterfacesaggressively
-overloadaggressively
