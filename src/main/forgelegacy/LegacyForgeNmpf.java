package io.github.that1tg.nmpf.platform.forgelegacy;

import cpw.mods.fml.common.Mod;
import io.github.that1tg.nmpf.core.NmpfRuntime;
import java.io.File;

@Mod(modid = "nmpf", name = "NMPF", version = "0.9.0")
public final class LegacyForgeNmpf {
    public LegacyForgeNmpf() {
        NmpfRuntime.start(new File("config", "nmpf").toPath());
    }
}
