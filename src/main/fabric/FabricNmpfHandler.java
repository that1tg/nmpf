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
        String[] clientTypes={
                "net.minecraft.client.Minecraft",
                "net.minecraft.class_310",
                "net.minecraft.client.MinecraftClient"
        };
        for (String name:clientTypes) try {
            Class<?> type=Class.forName(name);
            Object client=invokeStatic(type,"getInstance","method_1551");
            if (client==null) continue;
            Object server=invokeNoArgs(client,"getSingleplayerServer","getServer","method_1576");
            if (server!=null) return server;
        } catch (ClassNotFoundException ignored) {
        } catch (Exception ignored) {
        }
        return null;
    }

    private static Object invokeStatic(Class<?> type,String... names) throws Exception {
        for (String name:names) try {
            return type.getMethod(name).invoke(null);
        } catch (NoSuchMethodException ignored) {}
        throw new NoSuchMethodException(names[0]);
    }

    private static Object invokeNoArgs(Object target,String... names) throws Exception {
        for (String name:names) try {
            return target.getClass().getMethod(name).invoke(target);
        } catch (NoSuchMethodException ignored) {}
        throw new NoSuchMethodException(names[0]);
    }
}
