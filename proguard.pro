# Preserve loader entry points and the reflective Velocity event methods.
# The embedded library is private to NMPF, so its implementation can be fully
# shrunk, optimized, obfuscated and repackaged in the universal artifact.
-keepattributes RuntimeVisibleAnnotations

-allowaccessmodification
-target 1.8

# Keep loader/runtime packages and place shrunk implementation classes in one non-default package.
-repackageclasses a

-keep,allowoptimization class io.github.that1tg.nmpf.platform.bukkit.NmpfPlugin {
    public <init>();
    public void onEnable();
    public void onDisable();
}
-keep,allowoptimization class io.github.that1tg.nmpf.platform.fabric.FabricNmpf {
    public <init>();
    public void onInitialize();
}
-keep,allowoptimization class io.github.that1tg.nmpf.platform.fabric.FabricModMenu {
    public <init>();
    public com.terraformersmc.modmenu.api.ConfigScreenFactory getModConfigScreenFactory();
}
-keep,allowoptimization class io.github.that1tg.nmpf.platform.forge.ForgeNmpf {
    public <init>();
}
-keep,allowoptimization class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeNmpf {
    public <init>();
    public void onServerStarted(cpw.mods.fml.common.event.FMLServerStartedEvent);
    public void onServerStopping(cpw.mods.fml.common.event.FMLServerStoppingEvent);
}
-keep,allowoptimization class io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpf {
    public <init>(net.neoforged.fml.ModContainer);
}

-keep,allowoptimization class io.github.that1tg.nmpf.platform.velocity.VelocityNmpf {
    *;
}

# Preserve only the runtime type names required by the Java compatibility check.
# Its reachable methods remain available, while unused members can be removed.
-keepclassmembers class io.github.that1tg.nmpf.core.NmpfRuntime {
    public <init>(...);
}

# The NeoForge settings screen is client-only and intentionally not linked on a dedicated server.
-dontwarn net.minecraft.client.**
-dontwarn net.neoforged.neoforge.client.gui.**

-optimizeaggressively
# Let ProGuard merge private embedded implementation classes where safe.
-optimizationpasses 30
-mergeinterfacesaggressively
-overloadaggressively
-keep class io.github.that1tg.nmpf.platform.neoforge.NmpfNeoForgeConfigScreen {
    public <init>();
    public net.minecraft.client.gui.screens.Screen createScreen(net.neoforged.fml.ModContainer,net.minecraft.client.gui.screens.Screen);
}
