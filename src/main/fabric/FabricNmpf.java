package io.github.that1tg.nmpf.platform.fabric;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import net.fabricmc.api.ModInitializer;

/** Loader-visible Fabric entrypoint; the watcher and runtime live in the nested archive. */
public final class FabricNmpf implements ModInitializer {
    @Override public void onInitialize() {
        NmpfBootstrap.createNestedHandler(
                "io.github.that1tg.nmpf.platform.fabric.FabricNmpfHandler");
    }
}