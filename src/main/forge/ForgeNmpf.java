package io.github.that1tg.nmpf.platform.forge;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import net.minecraftforge.fml.common.Mod;

/** Loader-visible Forge entrypoint; lifecycle handling lives in the packed runtime. */
@Mod(value="nmpf",modid="nmpf",name="NMPF",version="1.0.0",
        guiFactory="io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory")
public final class ForgeNmpf {
    public ForgeNmpf() {
        NmpfBootstrap.createNestedHandler(
                "io.github.that1tg.nmpf.platform.forge.ForgeNmpfHandler");
    }
}