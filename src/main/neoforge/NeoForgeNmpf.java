package io.github.that1tg.nmpf.platform.neoforge;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;

/** Loader-visible NeoForge entrypoint; runtime setup is delegated to the nested handler. */
@Mod("nmpf")
public final class NeoForgeNmpf {
    public NeoForgeNmpf(ModContainer container) {
        NmpfBootstrap.createNestedHandler(
                "io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpfHandler",
                new Class<?>[] { ModContainer.class }, container);
    }
}