package io.github.that1tg.nmpf.platform.bukkit;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import java.nio.file.Path;
import org.bukkit.plugin.java.JavaPlugin;

public final class NmpfPlugin extends JavaPlugin {
    private Object runtime;

    @Override public void onEnable() {
        Path directory = getDataFolder().toPath();
        runtime = NmpfBootstrap.start(directory, null, (level, message) -> {
            if (level == 0) getLogger().info(message);
            else if (level == 1) getLogger().warning(message);
            else getLogger().severe(message);
        });
    }

    @Override public void onDisable() {
        if (runtime != null) {
            NmpfBootstrap.stop(runtime);
            runtime = null;
        }
    }
}