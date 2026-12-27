package io.github.that1tg.nmpf.platform.forge;

import io.github.that1tg.nmpf.core.NmpfClientOptions;
import io.github.that1tg.nmpf.core.NmpfRuntime;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.Consumer;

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
        registerServerLifecycle();
    }

    /*
     * Forge 1.13 used FMLServer* events on MinecraftForge.EVENT_BUS.
     * Forge 1.14-26.3 used Server* events on that bus.
     * Forge 26.4 moved to EventBus 7, where each event owns a BUS field.
     * Resolve both the event class and its bus reflectively so the universal
     * JAR never links against a loader-specific field or event descriptor.
     */
    private void registerServerLifecycle() {
        registerServerEvent(
                event -> startServer(event),
                "net.minecraftforge.event.server.ServerStartedEvent",
                "net.minecraftforge.fmlserverevents.FMLServerStartedEvent",
                "net.minecraftforge.fml.event.server.FMLServerStartedEvent");
        registerServerEvent(
                event -> stopServer(),
                "net.minecraftforge.event.server.ServerStoppingEvent",
                "net.minecraftforge.fmlserverevents.FMLServerStoppingEvent",
                "net.minecraftforge.fml.event.server.FMLServerStoppingEvent");
    }

    private static void registerServerEvent(Consumer<Object> listener,String... eventNames) {
        Class<?> eventType=null;
        ClassNotFoundException missing=null;
        for (String eventName:eventNames) {
            try {
                eventType=Class.forName(eventName);
                break;
            } catch (ClassNotFoundException error) {
                if (missing==null) missing=error;
                else missing.addSuppressed(error);
            }
        }
        if (eventType==null) {
            throw new IllegalStateException(
                    "Forge server lifecycle event is unavailable: "+String.join(", ",eventNames),missing);
        }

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
            // EventBus 7's per-event bus already knows its concrete event type.
            for (Method method:bus.getClass().getMethods()) {
                Class<?>[] parameters=method.getParameterTypes();
                if (!"addListener".equals(method.getName()) || parameters.length!=1
                        || parameters[0]!=Consumer.class) continue;
                invokeListener(method,bus,new Object[]{listener},eventType);
                return;
            }
            throw new IllegalStateException("No compatible addListener(Consumer) method on Forge event bus for "+eventType.getName());
        }

        /*
         * EventBus 6's shared bus cannot infer the event type from a
         * Consumer<Object>. Supply the actual event Class explicitly. Without
         * this overload, 1.13/1.21 try to register Object as an event and fail
         * during listener-list construction.
         */
        for (Method method:bus.getClass().getMethods()) {
            Class<?>[] parameters=method.getParameterTypes();
            if (!"addListener".equals(method.getName()) || parameters.length!=4
                    || parameters[1]!=boolean.class || parameters[2]!=Class.class
                    || parameters[3]!=Consumer.class) continue;
            Object normalPriority=normalPriority(parameters[0]);
            invokeListener(method,bus,new Object[]{normalPriority,Boolean.FALSE,eventType,listener},eventType);
            return;
        }

        throw new IllegalStateException("No typed addListener(EventPriority, boolean, Class, Consumer) method on Forge EventBus 6 for "+eventType.getName());
    }

    private static Object normalPriority(Class<?> priorityType) {
        if (priorityType.isEnum()) {
            Object[] constants=priorityType.getEnumConstants();
            if (constants!=null) {
                for (Object constant:constants) {
                    if ("NORMAL".equals(((Enum<?>)constant).name())) return constant;
                }
            }
        }
        try {
            return priorityType.getField("NORMAL").get(null);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Forge EventPriority.NORMAL is unavailable on "+priorityType.getName(),error);
        }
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
