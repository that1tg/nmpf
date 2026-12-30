package io.github.that1tg.nmpf.platform.neoforge;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import java.lang.reflect.Method;
import java.nio.file.Path;

/** NeoForge config and server lifecycle implementation loaded from the nested runtime. */
public final class NeoForgeNmpfHandler {
    private final ModConfigSpec clientSpec;
    private final ModConfigSpec.BooleanValue enabled;
    private final ModConfigSpec.BooleanValue hideWanIp;
    private final ModConfigSpec.BooleanValue closePortsOnStop;
    private final ModConfigSpec.ConfigValue<String> gateway;
    private final ModConfigSpec.ConfigValue<String> protocol;
    private final ModConfigSpec.ConfigValue<String> javaPort;
    private final ModConfigSpec.ConfigValue<String> geyserPort;
    private final ModConfigSpec.ConfigValue<String> otherServices;
    private final Path directory=FMLPaths.CONFIGDIR.get().resolve("nmpf");

    public NeoForgeNmpfHandler(ModContainer container) {
        String runtime = "io.github.that1tg.nmpf.core.NmpfRuntime";
        NmpfBootstrap.call(runtime, "loadClientOptions", new Class<?>[] { Path.class }, directory);
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        enabled = builder.define("enabled", NmpfBootstrap.getBoolean(runtime, "enabledOption"));
        hideWanIp = builder.define("hideWanIp", NmpfBootstrap.getBoolean(runtime, "hideWanIp"));
        closePortsOnStop = builder.define("closePortsOnStop",
                NmpfBootstrap.getBoolean(runtime, "closePortsOnStopOption"));
        gateway = builder.define("gateway", NmpfBootstrap.getString(runtime, "gatewayOption"));
        protocol = builder.define("protocol", NmpfBootstrap.getString(runtime, "protocolOption"));
        javaPort = builder.define("javaPort", NmpfBootstrap.getString(runtime, "javaPortOption"));
        geyserPort = builder.define("geyserPort", NmpfBootstrap.getString(runtime, "geyserPortOption"));
        otherServices = builder.define("otherServices", NmpfBootstrap.getString(runtime, "otherServicesOption"));
        clientSpec = builder.build();
        registerClientConfig(container, clientSpec);
        registerClientScreen(container);
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event)->startServer(event));
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event)->stopServer());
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
            NmpfBootstrap.setBoolean(runtime, "enabledOption", enabled.get());
            NmpfBootstrap.setBoolean(runtime, "hideWanIp", hideWanIp.get());
            NmpfBootstrap.setBoolean(runtime, "closePortsOnStopOption", closePortsOnStop.get());
            NmpfBootstrap.setString(runtime, "gatewayOption", gateway.get());
            NmpfBootstrap.setString(runtime, "protocolOption", protocol.get());
            NmpfBootstrap.setString(runtime, "javaPortOption", javaPort.get());
            NmpfBootstrap.setString(runtime, "geyserPortOption", geyserPort.get());
            NmpfBootstrap.setString(runtime, "otherServicesOption", otherServices.get());
            NmpfBootstrap.call(runtime, "saveClientOptions", new Class<?>[0]);
        } else {
            NmpfBootstrap.setBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "hideWanIp", false);
        }
        NmpfBootstrap.start(directory, serverFrom(event));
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