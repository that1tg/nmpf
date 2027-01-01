package io.github.that1tg.nmpf.platform.bungeecord;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import java.io.File;
import net.md_5.bungee.api.plugin.Plugin;

public final class BungeeNmpf extends Plugin {
    @Override public void onEnable() {
        NmpfBootstrap.start(pluginDirectory().toPath(), null);
        getProxy().getPluginManager().registerCommand(this, new NmpfBungeeCommand());
    }

    @Override public void onDisable() {
        NmpfBootstrap.stop();
    }

    private File pluginDirectory() {
        try {
            return (File) getClass().getMethod("getDataFolder").invoke(this);
        } catch (Exception legacyApi) {
            return new File("plugins", "NMPF");
        }
    }
}