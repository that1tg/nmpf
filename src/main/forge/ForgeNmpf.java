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
 * Forge 1.8-1.12 exposes modid/name/version annotation members, while 1.13+
 * exposes value(). Emit both sets so this remains the only Forge @Mod entrypoint.
 */
@Mod(value="nmpf",modid="nmpf",name="NMPF",version="1.0.0")
public final class ForgeNmpf {
    private NmpfRuntime runtime;

    private static final String[] SERVER_EVENT_CLASS_PREFIXES={
            "net.minecraftforge.event.server.",
            "net.minecraftforge.fmlserverevents.FML",
            "net.minecraftforge.fml.event.server.FML"
    };

    public ForgeNmpf() {
        NmpfClientOptions.load(new File("config","nmpf").toPath());
        if (!registerLegacyLifecycle()) registerServerLifecycle();
    }

    /*
     * Forge 1.8-1.12 posts lifecycle events on FMLCommonHandler's Guava EventBus.
     * The Object subscriber avoids linking this class to old FML event types.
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
            bus.getClass().getMethod("register",Object.class).invoke(bus,this);
            return true;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    @Subscribe
    public void onLegacyFmlEvent(Object event) {
        String name=event.getClass().getSimpleName();
        if ("FMLServerStartedEvent".equals(name)) startServer(event);
        else if ("FMLServerStoppingEvent".equals(name)) stopServer();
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
