package io.github.that1tg.nmpf.platform.forge;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLServerStartedEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppingEvent;

/** Loader-visible Forge entrypoint; lifecycle handling lives in the packed runtime. */
@Mod(value="nmpf",modid="nmpf",name="NMPF",version="1.0.0",
        guiFactory="io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory")
public final class ForgeNmpf {
    private final Object lifecycleHandler;

    public ForgeNmpf() {
        lifecycleHandler = NmpfBootstrap.createNestedHandler(
                "io.github.that1tg.nmpf.platform.forge.ForgeNmpfHandler");
    }

    @Mod.EventHandler
    public void onLegacyServerStarted(FMLServerStartedEvent event) {
        NmpfBootstrap.invokeNested(lifecycleHandler, "startLegacyServer",
                new Class<?>[] { Object.class }, event);
    }

    @Mod.EventHandler
    public void onLegacyServerStopping(FMLServerStoppingEvent event) {
        NmpfBootstrap.invokeNested(lifecycleHandler, "stopLegacyServer",
                new Class<?>[0]);
    }
}