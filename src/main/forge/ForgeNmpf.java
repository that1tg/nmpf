package io.github.that1tg.nmpf.platform.forge;

import io.github.that1tg.nmpf.core.NmpfClientOptions;
import io.github.that1tg.nmpf.core.NmpfRuntime;
import net.minecraftforge.fml.common.Mod;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.Consumer;

/*
 * Forge 1.8-1.12 exposes modid/name/version annotation members, while 1.13+
 * exposes value(). Emit both sets: each loader reads its own members and
 * ignores the members it does not define. Keep this as the only Forge @Mod
 * entrypoint so the universal JAR never presents duplicate mod IDs.
 */
@Mod(value="nmpf",modid="nmpf",name="NMPF",version="1.0.0")
public final class ForgeNmpf {
    private NmpfRuntime runtime;
    private Object hideWanIpValue;

    private static final String[] SERVER_EVENT_CLASS_PREFIXES={
            "net.minecraftforge.event.server.",
            "net.minecraftforge.fmlserverevents.FML",
            "net.minecraftforge.fml.event.server.FML"
    };

    public ForgeNmpf() {
        NmpfClientOptions.load(new File("config","nmpf").toPath());
        if (!registerLegacyLifecycle()) {
            registerClientConfig();
            registerServerLifecycle();
        }
    }

    /*
     * Forge 1.8-1.12 posts FML lifecycle events on FMLCommonHandler's Guava
     * EventBus. Keep its event-typed @Subscribe methods in a helper class that
     * is loaded only on those versions; this avoids linking old event classes
     * while modern Forge scans the universal JAR.
     */
    private boolean registerLegacyLifecycle() {
        try {
            Class.forName("net.minecraftforge.fml.common.event.FMLServerStartedEvent");
        } catch (ClassNotFoundException unavailable) {
            return false;
        }
        try {
            Class<?> commonHandler=Class.forName("net.minecraftforge.fml.common.FMLCommonHandler");
            Object common=commonHandler.getMethod("instance").invoke(null);
            Object bus=commonHandler.getMethod("bus").invoke(common);
            Class<?> bridgeType=Class.forName("io.github.that1tg.nmpf.platform.forgemid.ForgeMidNmpf");
            Object bridge=bridgeType.getConstructor(Consumer.class,Runnable.class)
                    .newInstance((Consumer<Object>)this::startServer,(Runnable)this::stopServer);
            bus.getClass().getMethod("register",Object.class).invoke(bus,bridge);
            return true;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not register the Forge 1.8-1.12 lifecycle bridge.",error);
        }
    }

    /*
     * Modern Forge config classes are resolved reflectively so the same
     * annotated entrypoint can also load on Forge 1.8-1.12, where those classes
     * do not exist.
     */
    private void registerClientConfig() {
        try {
            Class<?> builderType=Class.forName("net.minecraftforge.common.ForgeConfigSpec$Builder");
            Object builder=builderType.getConstructor().newInstance();
            hideWanIpValue=builderType.getMethod("define",String.class,boolean.class)
                    .invoke(builder,"hideWanIp",false);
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
                if (!"registerConfig".equals(method.getName()) || method.getParameterTypes().length!=2) continue;
                try {
                    method.invoke(context,clientType,clientSpec);
                    return;
                } catch (ReflectiveOperationException ignored) {}
            }
        } catch (ReflectiveOperationException | LinkageError ignored) {}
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
        if (eventType==null)
            throw new IllegalStateException("Forge server lifecycle event is unavailable: "+eventName);

        Object bus=null;
        boolean eventSpecificBus=false;
        try {
            Field eventBus=eventType.getField("BUS");
            bus=eventBus.get(null);
            eventSpecificBus=bus!=null;
        } catch (NoSuchFieldException ignored) {
            // EventBus 6 exposes a shared global bus instead of per-event BUS fields.
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not resolve the Forge event bus for "+eventType.getName(),error);
        }

        if (bus==null) {
            try {
                Class<?> forge=Class.forName("net.minecraftforge.common.MinecraftForge");
                bus=forge.getField("EVENT_BUS").get(null);
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Could not resolve a Forge event bus for "+eventType.getName(),error);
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
            throw new IllegalStateException("No compatible addListener(Consumer) method on Forge event bus for "+eventType.getName());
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

        throw new IllegalStateException("No typed addListener(EventPriority, boolean, Class, Consumer) method on Forge EventBus 6 for "+eventType.getName());
    }

    private static void invokeListener(Method method,Object bus,Object[] arguments,Class<?> eventType) {
        try {
            method.invoke(bus,arguments);
        } catch (java.lang.reflect.InvocationTargetException error) {
            Throwable cause=error.getCause()==null?error:error.getCause();
            throw new IllegalStateException("Could not register Forge listener for "+eventType.getName()+": "+cause,cause);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not register Forge listener for "+eventType.getName()+": "+error,error);
        }
    }

    private void startServer(Object event) {
        if (hideWanIpValue!=null) {
            if (isClientDist()) {
                try {
                    NmpfClientOptions.hideWanIp=Boolean.TRUE.equals(
                            hideWanIpValue.getClass().getMethod("get").invoke(hideWanIpValue));
                } catch (ReflectiveOperationException ignored) {}
            } else {
                NmpfClientOptions.hideWanIp=false;
            }
        }
        if (runtime!=null) runtime.stop();
        runtime=NmpfRuntime.start(new File("config","nmpf").toPath(),serverFrom(event));
    }

    private void stopServer() {
        if (runtime!=null) { runtime.stop(); runtime=null; }
    }

    private static boolean isClientDist() {
        try {
            Object dist=Class.forName("net.minecraftforge.fml.loading.FMLEnvironment").getField("dist").get(null);
            return "CLIENT".equals(String.valueOf(dist));
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return false;
        }
    }

    private static Object serverFrom(Object event) {
        try { return event.getClass().getMethod("getServer").invoke(event); }
        catch (Exception ignored) { return null; }
    }
}
