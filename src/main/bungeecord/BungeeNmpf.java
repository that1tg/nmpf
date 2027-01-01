package io.github.that1tg.nmpf.platform.bungeecord;

import io.github.that1tg.nmpf.core.NmpfRuntime;
import java.io.File;
import java.lang.reflect.Method;
import java.util.logging.Logger;
import net.md_5.bungee.api.plugin.Plugin;

public final class BungeeNmpf extends Plugin {
    private NmpfRuntime runtime;

    @Override public void onEnable() {
        File directory = new File("plugins", "NMPF");
        Logger logger = Logger.getLogger("NMPF");

        // BungeeCord's early plugin API (including build #219) does not expose
        // Plugin#getDataFolder or Plugin#getLogger. Resolve those conveniences
        // reflectively when they exist, and fall back to the original plugins
        // directory and ProxyServer logger for the legacy API.
        try {
            Method method = getClass().getMethod("getDataFolder");
            Object value = method.invoke(this);
            if (value instanceof File) directory = (File)value;
        } catch (ReflectiveOperationException ignored) {}

        try {
            Class<?> proxyType = Class.forName("net.md_5.bungee.api.ProxyServer");
            Object proxy = proxyType.getMethod("getInstance").invoke(null);
            Object value = proxyType.getMethod("getLogger").invoke(proxy);
            if (value instanceof Logger) logger = (Logger)value;
        } catch (ReflectiveOperationException ignored) {}

        runtime = new NmpfRuntime(directory.toPath(), NmpfRuntime.jul(logger));
        runtime.start();
    }

    @Override public void onDisable() {
        if (runtime != null) runtime.stop();
    }
}
