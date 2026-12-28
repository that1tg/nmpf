package io.github.that1tg.nmpf.platform.forgemid;

import io.github.that1tg.nmpf.core.NmpfClientOptions;
import io.github.that1tg.nmpf.core.NmpfRuntime;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLServerStartedEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppingEvent;
import java.io.File;

/** Forge 1.8-1.12 adapter, using the pre-1.13 FML lifecycle API. */
@Mod(modid="nmpf",name="NMPF",version="1.0.0")
public final class ForgeMidNmpf {
    private NmpfRuntime runtime;
    private final File directory=new File("config","nmpf");

    public ForgeMidNmpf() {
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
