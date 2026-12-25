package io.github.that1tg.nmpf.platform.neoforge;

import io.github.that1tg.nmpf.core.NmpfRuntime;
import java.nio.file.Path;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;

@Mod("nmpf")
public final class NeoForgeNmpf {
    public NeoForgeNmpf() {
        Path directory = FMLPaths.CONFIGDIR.get().resolve("nmpf");
        NmpfRuntime.start(directory);
    }
}