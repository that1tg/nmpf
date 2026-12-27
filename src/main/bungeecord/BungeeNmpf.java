package io.github.that1tg.nmpf.platform.bungeecord;

import io.github.that1tg.nmpf.core.NmpfRuntime;
import java.io.File;
import java.util.logging.Logger;
import net.md_5.bungee.api.plugin.Plugin;

public final class BungeeNmpf extends Plugin {
    private NmpfRuntime runtime;

    @Override public void onEnable() {
        runtime = new NmpfRuntime(
                new File("plugins", "NMPF").toPath(),
                NmpfRuntime.jul(Logger.getLogger("NMPF")));
        runtime.start();
    }

    @Override public void onDisable() {
        if (runtime != null) runtime.stop();
    }
}
