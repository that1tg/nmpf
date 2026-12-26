# Keep loader metadata annotations, but allow adapter classes to use compact names.
-keepattributes RuntimeVisibleAnnotations
-adaptresourcefilecontents fabric.mod.json,plugin.yml,velocity-plugin.json

-target 1.8

# Repackage the shared runtime and all loader adapters into a short package.
-repackageclasses a

# The descriptors are rewritten by -adaptresourcefilecontents. Keep loader-
# required members by their original names while allowing adapter class names
# and method bodies to be optimized.
-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.bukkit.NmpfPlugin
-keepclassmembers,allowoptimization class io.github.that1tg.nmpf.platform.bukkit.NmpfPlugin {
    public <init>();
    public void onEnable();
    public void onDisable();
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.fabric.FabricNmpf
-keepclassmembers,allowoptimization class io.github.that1tg.nmpf.platform.fabric.FabricNmpf {
    public <init>();
    public void onInitialize();
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.fabric.FabricModMenu
-keepclassmembers,allowoptimization class io.github.that1tg.nmpf.platform.fabric.FabricModMenu {
    public <init>();
    public com.terraformersmc.modmenu.api.ConfigScreenFactory getModConfigScreenFactory();
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.forge.ForgeNmpf
-keepclassmembers,allowoptimization class io.github.that1tg.nmpf.platform.forge.ForgeNmpf {
    public <init>();
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeNmpf
-keepclassmembers,allowoptimization class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeNmpf {
    public <init>();
    public void onServerStarted(cpw.mods.fml.common.event.FMLServerStartedEvent);
    public void onServerStopping(cpw.mods.fml.common.event.FMLServerStoppingEvent);
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpf
-keepclassmembers,allowoptimization class io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpf {
    public <init>(net.neoforged.fml.ModContainer);
}

-keep,allowoptimization,allowobfuscation class io.github.that1tg.nmpf.platform.velocity.VelocityNmpf
-keepclassmembers,allowoptimization class io.github.that1tg.nmpf.platform.velocity.VelocityNmpf {
    public <init>();
    @com.velocitypowered.api.event.Subscribe public void onProxyInitialize(com.velocitypowered.api.event.proxy.ProxyInitializeEvent);
    @com.velocitypowered.api.event.Subscribe public void onProxyShutdown(com.velocitypowered.api.event.proxy.ProxyShutdownEvent);
    @com.google.inject.Inject <fields>;
    @com.velocitypowered.api.plugin.annotation.DataDirectory <fields>;
}

# Preserve the runtime constructor used by the Java compatibility smoke test.
-keepclassmembers,allowoptimization class io.github.that1tg.nmpf.core.NmpfRuntime {
    public <init>(...);
}

-optimizeaggressively
-optimizationpasses 100
-mergeinterfacesaggressively
-overloadaggressively
-allowaccessmodification
