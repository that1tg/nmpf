package io.github.that1tg.nmpf.platform.forge;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import com.google.common.eventbus.Subscribe;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.Consumer;

/** Reflective lifecycle bridge for the Forge 1.8 through current Forge generations. */
public final class ForgeNmpfHandler {
    private Object modernHideWanIpValue;
    private boolean legacyFml;

    private static final String[] SERVER_EVENT_CLASS_PREFIXES={
            "net.minecraftforge.event.server.",
            "net.minecraftforge.fmlserverevents.FML",
            "net.minecraftforge.fml.event.server.FML"
    };

    public ForgeNmpfHandler() {
        NmpfBootstrap.call("io.github.that1tg.nmpf.core.NmpfRuntime", "loadClientOptions", new Class<?>[] { java.nio.file.Path.class }, new File("config","nmpf").toPath());
        if (!registerLegacyLifecycle()) {
            registerModernClientConfig();
            registerServerLifecycle();
        }
    }

    private boolean registerLegacyLifecycle() {
        try {
            Class.forName("net.minecraftforge.fml.common.event.FMLServerStartedEvent");
        } catch (ClassNotFoundException unavailable) {
            return false;
        }
        try {
            NmpfBootstrap.setBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "hideWanIp", Boolean.TRUE.equals(
                    NmpfBootstrap.call("io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig", "load", new Class<?>[] { boolean.class },
                            NmpfBootstrap.getBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "hideWanIp"))));
            Class<?> commonHandler=Class.forName("net.minecraftforge.fml.common.FMLCommonHandler");
            Object common=commonHandler.getMethod("instance").invoke(null);
            // FMLEvents are dispatched on each mod container's event bus, not
            // FMLCommonHandler's global bus. Resolve NMPF by mod id so this is
            // also safe during the mod instance's constructor.
            Object container=commonHandler.getMethod("findContainerFor",Object.class)
                    .invoke(common,"nmpf");
            if (container==null) {
                throw new IllegalStateException("Forge could not resolve NMPF's mod container.");
            }
            java.lang.reflect.Field eventBusField=container.getClass().getDeclaredField("eventBus");
            eventBusField.setAccessible(true);
            Object modEventBus=eventBusField.get(container);
            if (modEventBus==null) {
                throw new IllegalStateException("Forge has not initialized NMPF's lifecycle event bus.");
            }
            modEventBus.getClass().getMethod("register",Object.class).invoke(modEventBus,this);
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

    private void registerModernClientConfig() {
        try {
            Class<?> builderType=Class.forName("net.minecraftforge.common.ForgeConfigSpec$Builder");
            Object builder=builderType.getConstructor().newInstance();
            modernHideWanIpValue=builderType.getMethod("define",String.class,boolean.class)
                    .invoke(builder,"hideWanIp",NmpfBootstrap.getBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "hideWanIp"));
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
                invokeListener(method,bus,new Object[]{listener});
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
            invokeListener(method,bus,new Object[]{normalPriority,Boolean.FALSE,eventType,listener});
            return;
        }
        throw new IllegalStateException(eventName);
    }

    private static void invokeListener(Method method,Object bus,Object[] arguments) {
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
        if (legacyFml) {
            NmpfBootstrap.setBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "hideWanIp", Boolean.TRUE.equals(
                    NmpfBootstrap.call("io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig", "load",
                            new Class<?>[] { boolean.class },
                            NmpfBootstrap.getBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "hideWanIp"))));
        } else if (modernHideWanIpValue!=null) {
            if (isClientDist()) {
                try {
                    NmpfBootstrap.setBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "hideWanIp", Boolean.TRUE.equals(
                            modernHideWanIpValue.getClass().getMethod("get").invoke(modernHideWanIpValue)));
                } catch (ReflectiveOperationException ignored) {}
            } else {
                NmpfBootstrap.setBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "hideWanIp", false);
            }
        }
        NmpfBootstrap.start(new File("config","nmpf").toPath(),serverFrom(event));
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
        NmpfBootstrap.stop();
    }

    private static Object serverFrom(Object event) {
        try { return event.getClass().getMethod("getServer").invoke(event); }
        catch (Exception ignored) { return null; }
    }
}