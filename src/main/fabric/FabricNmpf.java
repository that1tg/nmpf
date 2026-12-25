package io.github.that1tg.nmpf.platform.fabric;

import io.github.that1tg.nmpf.core.NmpfClientOptions;
import io.github.that1tg.nmpf.core.NmpfRuntime;
import java.lang.reflect.Method;
import java.nio.file.Path;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;

public final class FabricNmpf implements ModInitializer {
    @Override public void onInitialize() {
        Path directory=FabricLoader.getInstance().getConfigDir().resolve("nmpf");
        NmpfClientOptions.load(directory);
        if ("SERVER".equals(FabricLoader.getInstance().getEnvironmentType().name())) {
            NmpfRuntime.start(directory);
            return;
        }
        Thread watcher=new Thread(() -> watchIntegratedServer(directory),"NMPF-Server-Watcher");
        watcher.setDaemon(true);
        watcher.start();
    }

    private static void watchIntegratedServer(Path directory) {
        Object active=null;
        NmpfRuntime runtime=null;
        while (!Thread.currentThread().isInterrupted()) {
            Object server=integratedServer();
            if (server!=active) {
                if (runtime!=null) runtime.stop();
                runtime=server==null?null:NmpfRuntime.start(directory,server);
                active=server;
            }
            try { Thread.sleep(750L); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        if (runtime!=null) runtime.stop();
    }

    private static Object integratedServer() {
        try {
            Class<?> type=Class.forName("net.minecraft.client.MinecraftClient");
            Object client=type.getMethod("getInstance").invoke(null);
            return type.getMethod("getServer").invoke(client);
        } catch (Exception ignored) { return null; }
    }
}
