package io.github.that1tg.nmpf.platform.forgelegacy;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLServerStartedEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;
import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import java.io.File;

@Mod(modid = "nmpf", name = "NMPF", version = "1.0.0",
        guiFactory = "io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeGuiFactory")
public final class LegacyForgeNmpf {
    private final File directory = new File("config", "nmpf");

    public LegacyForgeNmpf() {
        NmpfBootstrap.call("io.github.that1tg.nmpf.core.NmpfRuntime", "loadClientOptions", new Class<?>[] { java.nio.file.Path.class }, directory.toPath());
    }

    @Mod.EventHandler
    public void onServerStarted(FMLServerStartedEvent event) {
        NmpfBootstrap.call("io.github.that1tg.nmpf.core.NmpfRuntime", "loadClientOptions", new Class<?>[] { java.nio.file.Path.class }, directory.toPath());
        Object server = null;
        try {
            server = event.getClass().getMethod("getServer").invoke(event);
        } catch (Exception ignored) { }
        NmpfBootstrap.start(directory.toPath(), server);
        NmpfBootstrap.registerServerCommands(server);
    }

    @Mod.EventHandler
    public void onServerStopping(FMLServerStoppingEvent event) {
        NmpfBootstrap.stop();
    }
}