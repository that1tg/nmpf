package io.github.that1tg.nmpf.platform.forge;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.Consumer;

/** Reflective lifecycle bridge for the Forge 1.8 through current Forge generations. */
public final class ForgeNmpfHandler {
    private Object modernEnabledValue;
    private Object modernHideWanIpValue;
    private Object modernClosePortsOnStopValue;
    private Object modernGatewayValue;
    private Object modernProtocolValue;
    private Object modernJavaPortValue;
    private final Object[] modernServicePortValues = new Object[25];
    private Object modernMotdLine1Value;
    private Object modernMotdLine2Value;
    private Object modernClientSpec;
    private boolean legacyFml;

    private static final String[] SERVER_EVENT_CLASS_PREFIXES={
            "net.minecraftforge.event.",
            "net.minecraftforge.event.server.",
            "net.minecraftforge.fmlserverevents.FML",
            "net.minecraftforge.fml.event.server.FML"
    };

    public ForgeNmpfHandler() {
        NmpfBootstrap.call("io.github.that1tg.nmpf.core.NmpfRuntime", "loadClientOptions", new Class<?>[] { java.nio.file.Path.class }, new File("config","nmpf").toPath());
        if (!registerLegacyLifecycle()) {
            registerModernClientConfig();
            registerServerLifecycle();
            registerCommandRegistration();
        }
    }

    private boolean registerLegacyLifecycle() {
        try {
            Class.forName("net.minecraftforge.fml.common.event.FMLServerStartedEvent");
        } catch (ClassNotFoundException unavailable) {
            return false;
        }
        NmpfBootstrap.setBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "hideWanIp", Boolean.TRUE.equals(
                NmpfBootstrap.call("io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig", "load", new Class<?>[] { boolean.class },
                        NmpfBootstrap.getBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "hideWanIp"))));
        // FMLServerStartedEvent and FMLServerStoppingEvent are posted to
        // the mod-specific Guava event channel. Forge creates that channel
        // in ModContainer.registerBus(), after this mod's constructor.
        // ForgeNmpf receives the lifecycle through @Mod.EventHandler and
        // delegates to this handler once the channel is ready.
        legacyFml=true;
        return true;
    }

    public void startLegacyServer(Object event) {
        if (legacyFml) startServer(event);
    }

    public void stopLegacyServer() {
        if (legacyFml) stopServer();
    }

    private void registerModernClientConfig() {
        try {
            String runtime = "io.github.that1tg.nmpf.core.NmpfRuntime";
            NmpfBootstrap.call(runtime, "migrateLegacySpecConfig",
                    new Class<?>[] { java.nio.file.Path.class }, new File("config").toPath());
            Class<?> builderType = Class.forName("net.minecraftforge.common.ForgeConfigSpec$Builder");
            Object builder = builderType.getConstructor().newInstance();
            Method defineBoolean = builderType.getMethod("define", String.class, boolean.class);
            Method defineString = builderType.getMethod("define", String.class, String.class);
            modernEnabledValue = defineBoolean.invoke(builder, "enabled",
                    NmpfBootstrap.getBoolean(runtime, "enabledOption"));
            modernHideWanIpValue = defineBoolean.invoke(builder, "hideWanIp",
                    NmpfBootstrap.getBoolean(runtime, "hideWanIp"));
            modernClosePortsOnStopValue = defineBoolean.invoke(builder, "closePortsOnStop",
                    NmpfBootstrap.getBoolean(runtime, "closePortsOnStopOption"));
            modernGatewayValue = defineString.invoke(builder, "gateway",
                    NmpfBootstrap.getString(runtime, "gatewayOption"));
            modernProtocolValue = defineString.invoke(builder, "protocol",
                    NmpfBootstrap.getString(runtime, "protocolOption"));
            modernJavaPortValue = defineString.invoke(builder, "javaPort",
                    NmpfBootstrap.getString(runtime, "javaPortOption"));
            for (int i=0;i<modernServicePortValues.length;i++) {
                String initial=String.valueOf(NmpfBootstrap.call(runtime,"getServicePortOption",
                        new Class<?>[] { int.class },i));
                modernServicePortValues[i]=defineString.invoke(builder,"additionalPort"+(i+1),initial);
            }
            modernMotdLine1Value=defineString.invoke(builder,"motdLine1",
                    NmpfBootstrap.getString(runtime,"motdLine1Option"));
            modernMotdLine2Value=defineString.invoke(builder,"motdLine2",
                    NmpfBootstrap.getString(runtime,"motdLine2Option"));
            Object clientSpec = builderType.getMethod("build").invoke(builder);
            modernClientSpec = clientSpec;

            Object context = null;
            String[] contextClasses = {
                    "net.minecraftforge.fml.ModLoadingContext",
                    "net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext"
            };
            for (String contextName : contextClasses) {
                try {
                    Class<?> contextType = Class.forName(contextName);
                    context = contextType.getMethod("get").invoke(null);
                    if (context != null) break;
                } catch (ReflectiveOperationException ignored) {}
            }
            if (context == null) {
                clearModernConfigValues();
                return;
            }

            Class<?> configType = Class.forName("net.minecraftforge.fml.config.ModConfig$Type");
            Object clientType = Enum.valueOf((Class) configType, "CLIENT");
            for (Method method : context.getClass().getMethods()) {
                Class<?>[] parameters = method.getParameterTypes();
                if (!"registerConfig".equals(method.getName()) || parameters.length != 2
                        || !parameters[0].isInstance(clientType)
                        || !parameters[1].isInstance(clientSpec)) continue;
                method.invoke(context, clientType, clientSpec);
                registerConfigReloadListener();
                return;
            }
            clearModernConfigValues();
        } catch (ReflectiveOperationException | LinkageError error) {
            clearModernConfigValues();
        }
    }

    private void clearModernConfigValues() {
        modernEnabledValue = null;
        modernHideWanIpValue = null;
        modernClosePortsOnStopValue = null;
        modernGatewayValue = null;
        modernProtocolValue = null;
        modernJavaPortValue = null;
        for (int i=0;i<modernServicePortValues.length;i++) modernServicePortValues[i]=null;
        modernMotdLine1Value = null;
        modernMotdLine2Value = null;
        modernClientSpec = null;
    }

    private void applyModernClientConfig() {
        String runtime = "io.github.that1tg.nmpf.core.NmpfRuntime";
        NmpfBootstrap.setBoolean(runtime, "enabledOption", readBooleanValue(modernEnabledValue));
        NmpfBootstrap.setBoolean(runtime, "hideWanIp", readBooleanValue(modernHideWanIpValue));
        NmpfBootstrap.setBoolean(runtime, "closePortsOnStopOption", readBooleanValue(modernClosePortsOnStopValue));
        NmpfBootstrap.setString(runtime, "gatewayOption", readStringValue(modernGatewayValue));
        NmpfBootstrap.setString(runtime, "protocolOption", readStringValue(modernProtocolValue));
        NmpfBootstrap.setString(runtime, "javaPortOption", readStringValue(modernJavaPortValue));
        for (int i=0;i<modernServicePortValues.length;i++)
            NmpfBootstrap.call(runtime,"setServicePortOption",
                    new Class<?>[] { int.class, String.class },i,readStringValue(modernServicePortValues[i]));
        NmpfBootstrap.setString(runtime,"motdLine1Option",readStringValue(modernMotdLine1Value));
        NmpfBootstrap.setString(runtime,"motdLine2Option",readStringValue(modernMotdLine2Value));
        NmpfBootstrap.call(runtime, "saveClientOptionsAndRefresh", new Class<?>[0]);
    }

    private void registerConfigReloadListener() {
        try {
            Class<?> contextType = Class.forName("net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext");
            Object context = contextType.getMethod("get").invoke(null);
            Object bus = context.getClass().getMethod("getModEventBus").invoke(context);
            Class<?> eventType = Class.forName(
                    "net.minecraftforge.fml.event.config.ModConfigEvent$Reloading");
            Consumer<Object> listener = this::onModernConfigReload;
            for (Method method : bus.getClass().getMethods()) {
                Class<?>[] parameters = method.getParameterTypes();
                if (!"addListener".equals(method.getName())) continue;
                if (parameters.length == 4 && parameters[2] == Class.class
                        && parameters[3] == Consumer.class && parameters[0].isEnum()) {
                    Object priority = Enum.valueOf((Class) parameters[0], "NORMAL");
                    method.invoke(bus, priority, Boolean.FALSE, eventType, listener);
                    return;
                }
                if (parameters.length == 2 && parameters[0] == Class.class
                        && parameters[1] == Consumer.class) {
                    method.invoke(bus, eventType, listener);
                    return;
                }
            }
            throw new NoSuchMethodException("mod event bus addListener(Class, Consumer)");
        } catch (ReflectiveOperationException | LinkageError error) {
            System.err.println("[NMPF] Could not register Forge config reload listener: " + error.getMessage());
        }
    }

    private void onModernConfigReload(Object event) {
        if (modernClientSpec == null || !isClientDist()) return;
        try {
            Object config = event.getClass().getMethod("getConfig").invoke(event);
            Object spec = config.getClass().getMethod("getSpec").invoke(config);
            if (spec != modernClientSpec) return;
            applyModernClientConfig();
        } catch (Exception error) {
            System.err.println("[NMPF] Could not apply reloaded Forge config: " + error.getMessage());
        }
    }

    private static boolean readBooleanValue(Object value) {
        try { return Boolean.TRUE.equals(value.getClass().getMethod("get").invoke(value)); }
        catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not read Forge client setting.", error);
        }
    }

    private static String readStringValue(Object value) {
        try {
            Object result = value.getClass().getMethod("get").invoke(value);
            return result == null ? "" : String.valueOf(result);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not read Forge client setting.", error);
        }
    }


    private void registerCommandRegistration() {
        try {
            registerServerEvent("RegisterCommandsEvent", event -> {
                try {
                    Object dispatcher = event.getClass().getMethod("getDispatcher").invoke(event);
                    NmpfBootstrap.registerBrigadierDispatcher(dispatcher);
                } catch (Exception error) {
                    System.err.println("[NMPF] Could not register /nmpf: " + error.getMessage());
                }
            });
        } catch (RuntimeException unavailable) {
            // Older Forge uses the legacy ICommand registration path at server startup.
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
        } else if (modernHideWanIpValue != null) {
            if (isClientDist()) applyModernClientConfig();
            else NmpfBootstrap.setBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "hideWanIp", false);
        }
        Object server = serverFrom(event);
        NmpfBootstrap.start(new File("config","nmpf").toPath(), server);
        NmpfBootstrap.registerServerCommands(server);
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