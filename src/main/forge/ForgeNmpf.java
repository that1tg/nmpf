package io.github.that1tg.nmpf.platform.forge;

import io.github.that1tg.nmpf.core.NmpfClientOptions;
import io.github.that1tg.nmpf.core.NmpfRuntime;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import java.io.File;
import java.lang.reflect.Method;

@Mod("nmpf")
public final class ForgeNmpf {
    private static final ForgeConfigSpec CLIENT_SPEC;
    private static final ForgeConfigSpec.BooleanValue HIDE_WAN_IP;
    static {
        ForgeConfigSpec.Builder builder=new ForgeConfigSpec.Builder();
        HIDE_WAN_IP=builder.define("hideWanIp",false);
        CLIENT_SPEC=builder.build();
    }
    private NmpfRuntime runtime;

    public ForgeNmpf() {
        registerClientConfig();
        MinecraftForge.EVENT_BUS.addListener((ServerStartedEvent event)->startServer(event));
        MinecraftForge.EVENT_BUS.addListener((ServerStoppingEvent event)->stopServer());
    }

    /*
     * Forge changed config registration from ModLoadingContext.get() to the
     * injected FMLJavaModLoadingContext in newer releases. Resolve the
     * available context and method at runtime so the universal JAR can load
     * on both API generations without linking to a removed method descriptor.
     */
    private static void registerClientConfig() {
        Object context=null;
        try {
            Class<?> loadingContext=Class.forName("net.minecraftforge.fml.ModLoadingContext");
            try { context=loadingContext.getMethod("get").invoke(null); }
            catch (NoSuchMethodException ignored) {}
        } catch (Throwable ignored) {}
        if (context==null) {
            try {
                Class<?> javaContext=Class.forName("net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext");
                try { context=javaContext.getMethod("get").invoke(null); }
                catch (NoSuchMethodException ignored) {}
            } catch (Throwable ignored) {}
        }
        if (context==null) return;
        for (Method method:context.getClass().getMethods()) {
            if (!"registerConfig".equals(method.getName()) || method.getParameterTypes().length!=2) continue;
            try {
                method.invoke(context,ModConfig.Type.CLIENT,CLIENT_SPEC);
                return;
            } catch (Throwable ignored) {}
        }
    }

    private void startServer(Object event) {
        if (FMLEnvironment.dist==Dist.CLIENT)
            NmpfClientOptions.hideWanIp=HIDE_WAN_IP.get();
        else NmpfClientOptions.hideWanIp=false;
        if (runtime!=null) runtime.stop();
        runtime=NmpfRuntime.start(new File("config","nmpf").toPath(),serverFrom(event));
    }

    private void stopServer() {
        if (runtime!=null) { runtime.stop(); runtime=null; }
    }

    private static Object serverFrom(Object event) {
        try { return event.getClass().getMethod("getServer").invoke(event); }
        catch (Exception ignored) { return null; }
    }
}
