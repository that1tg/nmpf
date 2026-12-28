package io.github.that1tg.nmpf.platform.forge;

import io.github.that1tg.nmpf.core.NmpfClientOptions;
import io.github.that1tg.nmpf.core.NmpfRuntime;
import com.google.common.eventbus.Subscribe;
import net.minecraftforge.fml.common.Mod;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.Consumer;

/*
 * Forge 1.8-1.12 exposes modid/name/version and guiFactory annotation members;
 * 1.13+ exposes value(). Keep one annotated entrypoint in the universal JAR.
 */
@Mod(value="nmpf",modid="nmpf",name="NMPF",version="1.0.0",
        guiFactory="io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory")
public final class ForgeNmpf {
    private NmpfRuntime runtime;
    private Object modernHideWanIpValue;
    private boolean legacyFml;

    private static final String[] SERVER_EVENT_CLASS_PREFIXES={
            "net.minecraftforge.event.server.",
            "net.minecraftforge.fmlserverevents.FML",
            "net.minecraftforge.fml.event.server.FML"
    };

    public ForgeNmpf() {
        NmpfClientOptions.load(new File("config","nmpf").toPath());
        if (!registerLegacyLifecycle()) {
            registerModernClientConfig();
            registerServerLifecycle();
        }
    }

    /*
     * Forge 1.8-1.12 posts lifecycle events on FMLCommonHandler's Guava EventBus.
     * The Object subscriber avoids linking this entrypoint to old FML event types.
     */
    private boolean registerLegacyLifecycle() {
        try {
            Class.forName("net.minecraftforge.fml.common.event.FMLServerStartedEvent");
        } catch (ClassNotFoundException unavailable) {
            return false;
        }
        try {
            NmpfClientOptions.hideWanIp=ForgeLegacyClientConfig.load(NmpfClientOptions.hideWanIp);
            Class<?> commonHandler=Class.forName("net.minecraftforge.fml.common.FMLCommonHandler");
            Object common=commonHandler.getMethod("instance").invoke(null);
            Object bus=commonHandler.getMethod("bus").invoke(common);
            bus.getClass().getMethod("register",Object.class).invoke(bus,this);
            legacyFml=true;
            return true;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not register the Forge 1.8-1.12 lifecycle listener.",error);
        }
    }

    @Subscribe
    public void onLegacyFmlEvent(Object event) {
        String name=event.getClass().getSimpleName();
        if ("FMLServerStartedEvent".equals(name)) startServer(event);
        else if ("FMLServerStoppingEvent".equals(name)) stopServer();
    }

    /*
     * ForgeConfigSpec is resolved reflectively so this class can still load on
     * 1.8-1.12, where the modern config API is absent.
     */
    private void registerModernClientConfig() {
        try {
            Class<?> builderType=Class.forName("net.minecraftforge.common.ForgeConfigSpec$Builder");
            Object builder=builderType.getConstructor().newInstance();
            modernHideWanIpValue=builderType.getMethod("define",String.class,boolean.class)
                    .invoke(builder,"hideWanIp",NmpfClientOptions.hideWanIp);
            Object clientSpec=builderType.getMethod("build").invoke(builder);

            Object context=null;
            String[] contextClasses={
                    "net.minecraftforge.fml.ModLoadingContext",
                    "net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext"
            };
            for (String contextName:contextClasses) {
                try {
                    Class<?> contextType=Class.forName(contextName);
                    context=contextType.getMethod("get").invoke(null);
                    if (context!=null) break;
                } catch (ReflectiveOperationException ignored) {}
            }
            if (context==null) return;

            Class<?> configType=Class.forName("net.minecraftforge.fml.config.ModConfig$Type");
            Object clientType=Enum.valueOf((Class)configType,"CLIENT");
            for (Method method:context.getClass().getMethods()) {
                Class<?>[] parameters=method.getParameterTypes();
                if (!"registerConfig".equals(method.getName()) || parameters.length!=2
                        || !parameters[0].isInstance(clientType)
                        || !parameters[1].isInstance(clientSpec)) continue;
                method.invoke(context,clientType,clientSpec);
                return;
            }
            modernHideWanIpValue=null;
        } catch (ReflectiveOperationException | LinkageError error) {
            modernHideWanIpValue=null;
        }
    }

    private void registerServerLifecycle() {
        registerServerEvent("ServerStartedEvent",event -> startServer(event));
        registerServerEvent("ServerStoppingEvent",event -> stopServer());
    }

    private static void registerServerEvent(String eventName,Consumer<Object> listener) {
        Class<?> eventType=null;
        for (String eventPrefix:SERVER_EVENT_CLASS_PREFIXES) {
            try {
                eventType=Class.forName(eventPrefix+eventName);
                break;
            } catch (ClassNotFoundException ignored) {}
        }
        if (eventType==null) throw new IllegalStateException(eventName);

        Object bus=null;
        boolean eventSpecificBus=false;
        try {
            Field eventBus=eventType.getField("BUS");
            bus=eventBus.get(null);
            eventSpecificBus=bus!=null;
        } catch (NoSuchFieldException ignored) {
            // EventBus 6 exposes a shared global bus instead of per-event BUS fields.
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }

        if (bus==null) {
            try {
                Class<?> forge=Class.forName("net.minecraftforge.common.MinecraftForge");
                bus=forge.getField("EVENT_BUS").get(null);
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException(error);
            }
        }

        if (eventSpecificBus) {
            for (Method method:bus.getClass().getMethods()) {
                Class<?>[] parameters=method.getParameterTypes();
                if (!"addListener".equals(method.getName()) || parameters.length!=1
                        || parameters[0]!=Consumer.class) continue;
                invokeListener(method,bus,new Object[]{listener},eventType);
                return;
            }
            throw new IllegalStateException(eventName);
        }

        for (Method method:bus.getClass().getMethods()) {
            Class<?>[] parameters=method.getParameterTypes();
            if (!"addListener".equals(method.getName()) || parameters.length!=4
                    || parameters[1]!=boolean.class || parameters[2]!=Class.class
                    || parameters[3]!=Consumer.class) continue;
            Object normalPriority=Enum.valueOf((Class)parameters[0],"NORMAL");
            invokeListener(method,bus,new Object[]{normalPriority,Boolean.FALSE,eventType,listener},eventType);
            return;
        }

        throw new IllegalStateException(eventName);
    }

    private static void invokeListener(Method method,Object bus,Object[] arguments,Class<?> eventType) {
        try {
            method.invoke(bus,arguments);
        } catch (java.lang.reflect.InvocationTargetException error) {
            Throwable cause=error.getCause()==null?error:error.getCause();
            throw new IllegalStateException(cause);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private void startServer(Object event) {
        if (runtime!=null) runtime.stop();
        if (legacyFml) {
            NmpfClientOptions.hideWanIp=ForgeLegacyClientConfig.load(NmpfClientOptions.hideWanIp);
        } else if (modernHideWanIpValue!=null) {
            if (isClientDist()) {
                try {
                    NmpfClientOptions.hideWanIp=Boolean.TRUE.equals(
                            modernHideWanIpValue.getClass().getMethod("get").invoke(modernHideWanIpValue));
                } catch (ReflectiveOperationException ignored) {}
            } else {
                NmpfClientOptions.hideWanIp=false;
            }
        }
        runtime=NmpfRuntime.start(new File("config","nmpf").toPath(),serverFrom(event));
    }

    private static boolean isClientDist() {
        try {
            Object dist=Class.forName("net.minecraftforge.fml.loading.FMLEnvironment").getField("dist").get(null);
            return "CLIENT".equals(String.valueOf(dist));
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return false;
        }
    }

    private void stopServer() {
        if (runtime!=null) { runtime.stop(); runtime=null; }
    }

    private static Object serverFrom(Object event) {
        try { return event.getClass().getMethod("getServer").invoke(event); }
        catch (Exception ignored) { return null; }
    }
}
