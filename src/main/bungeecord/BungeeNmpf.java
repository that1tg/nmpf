package io.github.that1tg.nmpf.platform.bungeecord;

import io.github.that1tg.nmpf.core.NmpfRuntime;
import java.io.File;
import java.lang.reflect.ReflectiveOperationException;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.plugin.Plugin;

public final class BungeeNmpf extends Plugin {
    private NmpfRuntime runtime;

    @Override public void onEnable() {
        runtime = new NmpfRuntime(
                pluginDirectory().toPath(),
                NmpfRuntime.jul(ProxyServer.getInstance().getLogger())
        );
        runtime.start();
    }

    @Override public void onDisable() {
        if (runtime != null) runtime.stop();
    }

    private File pluginDirectory() {
        try {
            // Modern BungeeCord exposes a per-plugin data-folder method.
            // Build #219 predates that API, so use its standard plugins/NMPF
            // directory without linking against the missing method.
            return (File) Plugin.class.getMethod("getDataFolder").invoke(this);
        } catch (NoSuchMethodException legacyApi) {
            return new File("plugins", "NMPF");
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not resolve the NMPF data directory.", error);
        }
    }
}
