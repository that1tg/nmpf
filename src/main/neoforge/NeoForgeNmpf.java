package io.github.that1tg.nmpf.platform.neoforge;

import io.github.that1tg.nmpf.core.NmpfClientOptions;
import io.github.that1tg.nmpf.core.NmpfRuntime;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import java.lang.reflect.Method;
import java.nio.file.Path;

@Mod("nmpf")
public final class NeoForgeNmpf {
    private static final ModConfigSpec CLIENT_SPEC;
    private static final ModConfigSpec.BooleanValue HIDE_WAN_IP;
    static {
        ModConfigSpec.Builder builder=new ModConfigSpec.Builder();
        HIDE_WAN_IP=builder.define("hideWanIp",false);
        CLIENT_SPEC=builder.build();
    }
    private final Path directory=FMLPaths.CONFIGDIR.get().resolve("nmpf");
    private NmpfRuntime runtime;

    public NeoForgeNmpf(ModContainer container) {
        registerClientConfig(container);
        registerClientScreen(container);
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event)->startServer(event));
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event)->stopServer());
    }

    /*
     * NeoForge 20.2 used ModLoadingContext for config registration; newer
     * releases expose it directly on ModContainer. Use reflection to select
     * the API present in the running loader without creating hard links to
     * either method signature.
     */
    private static void registerClientConfig(ModContainer container) {
        if (invokeConfigRegistration(container)) return;
        try {
            Class<?> loadingContext=Class.forName("net.neoforged.fml.ModLoadingContext");
            Object context=loadingContext.getMethod("get").invoke(null);
            invokeConfigRegistration(context);
        } catch (Throwable ignored) {}
    }

    private static boolean invokeConfigRegistration(Object target) {
        if (target==null) return false;
        for (Method method:target.getClass().getMethods()) {
            if (!"registerConfig".equals(method.getName()) || method.getParameterTypes().length!=2) continue;
            try {
                method.invoke(target,ModConfig.Type.CLIENT,CLIENT_SPEC);
                return true;
            } catch (Throwable ignored) {}
        }
        return false;
    }

    @SuppressWarnings({"unchecked","rawtypes"})
    private static void registerClientScreen(ModContainer container) {
        try {
            if (!"CLIENT".equals(String.valueOf(Class.forName("net.neoforged.fml.loading.FMLEnvironment")
                    .getField("dist").get(null)))) return;
            Class<?> factory=Class.forName("net.neoforged.neoforge.client.gui.IConfigScreenFactory");
            Class<?> extension=Class.forName("net.neoforged.fml.IExtensionPoint");
            Object screen=java.lang.reflect.Proxy.newProxyInstance(factory.getClassLoader(),
                    new Class<?>[]{factory},(proxy,method,args)->{
                        if (!"createScreen".equals(method.getName())) return null;
                        Class<?>[] types=method.getParameterTypes();
                        Class<?> screenType=Class.forName("net.neoforged.neoforge.client.gui.ConfigurationScreen");
                        return screenType.getConstructor(types).newInstance(args);
                    });
            container.getClass().getMethod("registerExtensionPoint",Class.class,extension)
                    .invoke(container,factory,screen);
        } catch (Throwable ignored) {}
    }

    private void startServer(Object event) {
        if (isClient())
            NmpfClientOptions.hideWanIp=HIDE_WAN_IP.get();
        else NmpfClientOptions.hideWanIp=false;
        if (runtime!=null) runtime.stop();
        runtime=NmpfRuntime.start(directory,serverFrom(event));
    }
    private void stopServer() { if (runtime!=null) { runtime.stop(); runtime=null; } }
    private static boolean isClient() {
        try { return "CLIENT".equals(String.valueOf(Class.forName(
                "net.neoforged.fml.loading.FMLEnvironment").getField("dist").get(null))); }
        catch (Exception ignored) { return false; }
    }
    private static Object serverFrom(Object event) {
        try { return event.getClass().getMethod("getServer").invoke(event); }
        catch (Exception ignored) { return null; }
    }
}
