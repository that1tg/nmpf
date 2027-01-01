package io.github.that1tg.nmpf.platform.forgelegacy;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLServerStartedEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;
import io.github.that1tg.nmpf.core.NmpfClientOptions;
import io.github.that1tg.nmpf.core.NmpfRuntime;
import java.io.File;

@Mod(modid="nmpf",name="NMPF",version="1.0.0",guiFactory="io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeGuiFactory")
public final class LegacyForgeNmpf {
    private NmpfRuntime runtime;
    private final File directory=new File("config","nmpf");

    public LegacyForgeNmpf() {
        NmpfClientOptions.load(directory.toPath());
    }

    @Mod.EventHandler
    public void onServerStarted(FMLServerStartedEvent event) {
        NmpfClientOptions.load(directory.toPath());
        Object server=null;
        try { server=event.getClass().getMethod("getServer").invoke(event); }
        catch (Exception ignored) {}
        runtime=NmpfRuntime.start(directory.toPath(),server);
    }

    @Mod.EventHandler
    public void onServerStopping(FMLServerStoppingEvent event) {
        if (runtime!=null) { runtime.stop(); runtime=null; }
    }
}
