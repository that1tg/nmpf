package io.github.that1tg.nmpf.platform.bukkit;

import io.github.that1tg.nmpf.core.NmpfRuntime;
import java.nio.file.Path;
import org.bukkit.plugin.java.JavaPlugin;

public final class NmpfPlugin extends JavaPlugin {
    private NmpfRuntime runtime;

    @Override public void onEnable() {
        Path directory = getDataFolder().toPath();
        runtime = new NmpfRuntime(directory, NmpfRuntime.jul(getLogger()));
        runtime.start();
    }

    @Override public void onDisable() {
        if (runtime != null) runtime.stop();
    }
}