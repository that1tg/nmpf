package io.github.that1tg.nmpf.platform.fabric;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/** Fabric server and integrated-server lifecycle implementation. */
public final class FabricNmpfHandler {
    public FabricNmpfHandler() {
        FabricLoader loader=fabricLoader();
        Path directory=loader.getConfigDir().resolve("nmpf");
        NmpfBootstrap.call("io.github.that1tg.nmpf.core.NmpfRuntime", "loadClientOptions", new Class<?>[] { Path.class }, directory);
        if ("SERVER".equals(loader.getEnvironmentType().name())) {
            NmpfBootstrap.start(directory,null);
            return;
        }
        Thread watcher=new Thread(() -> watchIntegratedServer(directory),"NMPF-Server-Watcher");
        watcher.setDaemon(true);
        watcher.start();
    }

    private static FabricLoader fabricLoader() {
        try {
            return (FabricLoader)FabricLoader.class.getMethod("getInstance",(Class<?>[])null)
                    .invoke(null,(Object[])null);
        } catch (Exception error) {
            throw new Error();
        }
    }

    private static void watchIntegratedServer(Path directory) {
        Object active=null;
        while (!Thread.currentThread().isInterrupted()) {
            Object server=integratedServer();
            if (server!=active) {
                NmpfBootstrap.stop();
                if (server!=null) NmpfBootstrap.start(directory,server);
                active=server;
            }
            try { Thread.sleep(750L); }
            catch (InterruptedException error) { Thread.currentThread().interrupt(); }
        }
        NmpfBootstrap.stop();
    }

    private static Object integratedServer() {
        try {
            for (String name:new String[] {
                    "net.minecraft.class_310","net.minecraft.client.MinecraftClient"
            }) try {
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