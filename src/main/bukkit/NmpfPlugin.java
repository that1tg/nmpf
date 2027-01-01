package io.github.that1tg.nmpf.platform.bukkit;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import java.nio.file.Path;
import org.bukkit.plugin.java.JavaPlugin;

public final class NmpfPlugin extends JavaPlugin {
    @Override public void onEnable() {
        Path directory = getDataFolder().toPath();
        NmpfBootstrap.start(directory, null);
    }

    @Override public void onDisable() {
        NmpfBootstrap.stop();
    }
}