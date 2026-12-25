package io.github.that1tg.nmpf.platform.forge;

import io.github.that1tg.nmpf.core.NmpfRuntime;
import java.io.File;
import net.minecraftforge.fml.common.Mod;

@Mod(value = "nmpf", modid = "nmpf")
public final class ForgeNmpf {
    public ForgeNmpf() {
        File directory = new File("config", "nmpf");
        NmpfRuntime.start(directory.toPath());
    }
}
