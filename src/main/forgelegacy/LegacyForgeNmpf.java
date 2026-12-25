package io.github.that1tg.nmpf.platform.forgelegacy;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;
import io.github.that1tg.nmpf.core.NmpfClientOptions;
import io.github.that1tg.nmpf.core.NmpfRuntime;
import java.io.File;

@Mod(modid = "nmpf", name = "NMPF", version = "0.9.0")
public final class LegacyForgeNmpf {
    private NmpfRuntime runtime;
    private final File directory = new File("config", "nmpf");

    public LegacyForgeNmpf() {}

    @Mod.EventHandler
    public void onServerStarting(FMLServerStartingEvent event) {
        NmpfClientOptions.load(directory.toPath());
        Object server = null;
        try { server = event.getClass().getMethod("getServer").invoke(event); }
        catch (Exception ignored) {}
        runtime = NmpfRuntime.start(directory.toPath(), server);
    }

    @Mod.EventHandler
    public void onServerStopping(FMLServerStoppingEvent event) {
        if (runtime != null) {
            runtime.stop();
            runtime = null;
        }
    }
}
