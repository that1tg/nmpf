package io.github.that1tg.nmpf.platform.bungeecord;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import java.io.File;
import java.util.logging.Logger;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.plugin.Plugin;

public final class BungeeNmpf extends Plugin {
    private Object runtime;

    @Override public void onEnable() {
        Logger logger = ProxyServer.getInstance().getLogger();
        runtime = NmpfBootstrap.start(pluginDirectory().toPath(), null, (level, message) -> {
            if (level == 0) logger.info(message);
            else if (level == 1) logger.warning(message);
            else logger.severe(message);
        });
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