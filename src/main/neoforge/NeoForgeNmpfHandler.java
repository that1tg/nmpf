package io.github.that1tg.nmpf.platform.neoforge;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import java.lang.reflect.Method;
import java.util.function.Consumer;
import java.nio.file.Path;

/** NeoForge config and server lifecycle implementation loaded from the nested runtime. */
public final class NeoForgeNmpfHandler {
    private final ModConfigSpec clientSpec;
    private final ModConfigSpec.BooleanValue hideWanIp;
    private final ModConfigSpec.BooleanValue closePortsOnStop;
    private final ModConfigSpec.ConfigValue<String> gateway;
    private final ModConfigSpec.ConfigValue<String> protocol;
    private final ModConfigSpec.ConfigValue<String> javaPort;
    private final ModConfigSpec.ConfigValue<String> otherServices;
    private final ModConfigSpec.ConfigValue<String> motdLine1;
    private final ModConfigSpec.ConfigValue<String> motdLine2;
    private final Path directory=FMLPaths.CONFIGDIR.get().resolve("nmpf");

    public NeoForgeNmpfHandler(ModContainer container) {
        String runtime = "io.github.that1tg.nmpf.core.NmpfRuntime";
        NmpfBootstrap.call(runtime, "loadClientOptions", new Class<?>[] { Path.class }, directory);
        NmpfBootstrap.call(runtime, "migrateLegacySpecConfig",
                new Class<?>[] { Path.class }, FMLPaths.CONFIGDIR.get());
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        hideWanIp = builder.define("hideWanIp", NmpfBootstrap.getBoolean(runtime, "hideWanIp"));
        closePortsOnStop = builder.define("closePortsOnStop",
                NmpfBootstrap.getBoolean(runtime, "closePortsOnStopOption"));
        gateway = builder.define("gateway", NmpfBootstrap.getString(runtime, "gatewayOption"));
        protocol = builder.define("protocol", NmpfBootstrap.getString(runtime, "protocolOption"));
        javaPort = builder.define("javaPort", NmpfBootstrap.getString(runtime, "javaPortOption"));
        otherServices = builder.define("otherServices", NmpfBootstrap.getString(runtime, "otherServicesOption"));
        motdLine1 = builder.define("motdLine1", NmpfBootstrap.getString(runtime, "motdLine1Option"));
        motdLine2 = builder.define("motdLine2", NmpfBootstrap.getString(runtime, "motdLine2Option"));
        clientSpec = builder.build();
        registerClientConfig(container, clientSpec);
        registerClientConfigReloadListener();
        registerClientScreen(container);
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event)->startServer(event));
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event)->stopServer());
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event)->{
            try {
                Object dispatcher = event.getClass().getMethod("getDispatcher").invoke(event);
                NmpfBootstrap.registerBrigadierDispatcher(dispatcher);
            } catch (Exception error) {
                System.err.println("[NMPF] Could not register /nmpf: " + error.getMessage());
            }
        });
    }

    private void registerClientConfigReloadListener() {
        try {
            Class<?> contextType = Class.forName("net.neoforged.fml.javafmlmod.FMLJavaModLoadingContext");
            Object context = contextType.getMethod("get").invoke(null);
            Object bus = context.getClass().getMethod("getModEventBus").invoke(context);
            Class<?> eventType = Class.forName(
                    "net.neoforged.fml.event.config.ModConfigEvent$Reloading");
            Consumer<Object> listener = this::onClientConfigReload;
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
            System.err.println("[NMPF] Could not register NeoForge config reload listener: " + error.getMessage());
        }
    }

    private void onClientConfigReload(Object event) {
        if (!isClient()) return;
        try {
            Object config = event.getClass().getMethod("getConfig").invoke(event);
            Object spec = config.getClass().getMethod("getSpec").invoke(config);
            if (spec != clientSpec) return;
            String runtime = "io.github.that1tg.nmpf.core.NmpfRuntime";
            NmpfBootstrap.setBoolean(runtime, "hideWanIp", hideWanIp.get());
            NmpfBootstrap.setBoolean(runtime, "closePortsOnStopOption", closePortsOnStop.get());
            NmpfBootstrap.setString(runtime, "gatewayOption", gateway.get());
            NmpfBootstrap.setString(runtime, "protocolOption", protocol.get());
            NmpfBootstrap.setString(runtime, "javaPortOption", javaPort.get());
            NmpfBootstrap.call(runtime, "setAdditionalPortsFromText",
                    new Class<?>[] { String.class }, otherServices.get());
            NmpfBootstrap.setString(runtime, "motdLine1Option", motdLine1.get());
            NmpfBootstrap.setString(runtime, "motdLine2Option", motdLine2.get());
            NmpfBootstrap.call(runtime, "saveClientOptionsAndRefresh", new Class<?>[0]);
        } catch (Exception error) {
            System.err.println("[NMPF] Could not apply reloaded NeoForge config: " + error.getMessage());
        }
    }

    private static void registerClientConfig(ModContainer container, ModConfigSpec spec) {
        if (invokeConfigRegistration(container, spec)) return;
        try {
            Class<?> loadingContext = Class.forName("net.neoforged.fml.ModLoadingContext");
            Object context = loadingContext.getMethod("get").invoke(null);
            invokeConfigRegistration(context, spec);
        } catch (Throwable ignored) {}
    }

    private static boolean invokeConfigRegistration(Object target, ModConfigSpec spec) {
        if (target == null) return false;
        for (Method method : target.getClass().getMethods()) {
            if (!"registerConfig".equals(method.getName()) || method.getParameterTypes().length != 2) continue;
            try {
                method.invoke(target, ModConfig.Type.CLIENT, spec);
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
        if (isClient()) {
            String runtime = "io.github.that1tg.nmpf.core.NmpfRuntime";
            NmpfBootstrap.setBoolean(runtime, "hideWanIp", hideWanIp.get());
            NmpfBootstrap.setBoolean(runtime, "closePortsOnStopOption", closePortsOnStop.get());
            NmpfBootstrap.setString(runtime, "gatewayOption", gateway.get());
            NmpfBootstrap.setString(runtime, "protocolOption", protocol.get());
            NmpfBootstrap.setString(runtime, "javaPortOption", javaPort.get());
            NmpfBootstrap.call(runtime, "setAdditionalPortsFromText",
                    new Class<?>[] { String.class }, otherServices.get());
            NmpfBootstrap.setString(runtime, "motdLine1Option", motdLine1.get());
            NmpfBootstrap.setString(runtime, "motdLine2Option", motdLine2.get());
            NmpfBootstrap.call(runtime, "saveClientOptions", new Class<?>[0]);
        } else {
            NmpfBootstrap.setBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "hideWanIp", false);
        }
        Object server = serverFrom(event);
        NmpfBootstrap.start(directory, server);
        NmpfBootstrap.registerServerCommands(server);
    }
    private void stopServer() {
        NmpfBootstrap.stop();
    }
    private static boolean isClient() {
        try {
            return "CLIENT".equals(String.valueOf(Class.forName(
                    "net.neoforged.fml.loading.FMLEnvironment").getField("dist").get(null)));
        } catch (Exception ignored) { return false; }
    }
    private static Object serverFrom(Object event) {
        try { return event.getClass().getMethod("getServer").invoke(event); }
        catch (Exception ignored) { return null; }
    }
}