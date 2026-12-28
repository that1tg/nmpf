package io.github.that1tg.nmpf.platform.fabric;

import io.github.that1tg.nmpf.core.NmpfClientOptions;
import io.github.that1tg.nmpf.core.NmpfRuntime;
import java.lang.reflect.Method;
import java.nio.file.Path;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;

public final class FabricNmpf implements ModInitializer {
    @Override public void onInitialize() {
        FabricLoader loader=fabricLoader();
        Path directory=loader.getConfigDir().resolve("nmpf");
        NmpfClientOptions.load(directory);
        if ("SERVER".equals(loader.getEnvironmentType().name())) {
            NmpfRuntime.start(directory);
            return;
        }
        Thread watcher=new Thread(() -> watchIntegratedServer(directory),"NMPF-Server-Watcher");
        watcher.setDaemon(true);
        watcher.start();
    }

    private static FabricLoader fabricLoader() {
        try {
            return (FabricLoader) FabricLoader.class.getMethod("getInstance").invoke(null);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not resolve the Fabric Loader instance.", error);
        }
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
            for (String name:new String[]{"net.minecraft.class_310","net.minecraft.client.MinecraftClient"}) try {
                Class<?> type=Class.forName(name);
                Object client;
                try { client=type.getMethod("getInstance").invoke(null); }
                catch (NoSuchMethodException missing) { client=type.getMethod("method_1551").invoke(null); }
                try { return type.getMethod("getServer").invoke(client); }
                catch (NoSuchMethodException missing) { return type.getMethod("method_1576").invoke(client); }
            } catch (ClassNotFoundException ignored) {}
            return null;
        } catch (Exception ignored) { return null; }
    }
}
