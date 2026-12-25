package io.github.that1tg.nmpf.platform.fabric;

import io.github.that1tg.nmpf.core.NmpfRuntime;
import java.nio.file.Path;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;

public final class FabricNmpf implements ModInitializer {
    @Override public void onInitialize() {
        Path directory = FabricLoader.getInstance().getConfigDir().resolve("nmpf");
        NmpfRuntime.start(directory);
    }
}