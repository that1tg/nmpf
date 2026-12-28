package io.github.that1tg.nmpf.platform.bungeecord;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import java.io.File;
import net.md_5.bungee.api.plugin.Plugin;

public final class BungeeNmpf extends Plugin {
    private Object runtime;

    @Override public void onEnable() {
        runtime = NmpfBootstrap.start(pluginDirectory().toPath(), null);
    }

    @Override public void onDisable() {
        if (runtime != null) {
            NmpfBootstrap.stop(runtime);
            runtime = null;
        }
    }

    private File pluginDirectory() {
        try {
            return (File) getClass().getMethod("getDataFolder").invoke(this);
        } catch (Exception legacyApi) {
            return new File("plugins", "NMPF");
        }
    }
}