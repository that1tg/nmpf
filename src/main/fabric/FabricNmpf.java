package io.github.that1tg.nmpf.platform.fabric;

import io.github.that1tg.nmpf.core.NmpfClientOptions;
import io.github.that1tg.nmpf.core.NmpfRuntime;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.function.Consumer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;

public final class FabricNmpf implements ModInitializer {
    private static volatile NmpfRuntime activeRuntime;

    @Override public void onInitialize() {
        Path directory = FabricLoader.getInstance().getConfigDir().resolve("nmpf");
        NmpfClientOptions.load(directory);
        boolean serverEnvironment =
                "SERVER".equals(FabricLoader.getInstance().getEnvironmentType().name());
        boolean hooked = registerLifecycleEvents(directory);
        if (serverEnvironment && !hooked) activeRuntime = NmpfRuntime.start(directory);
    }

    private static boolean registerLifecycleEvents(final Path directory) {
        try {
            Class<?> events = Class.forName(
                    "net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents");
            register(events.getField("SERVER_STARTED").get(null), server -> {
                NmpfClientOptions.load(directory);
                stopActiveRuntime();
                activeRuntime = NmpfRuntime.start(directory, server);
            });
            register(events.getField("SERVER_STOPPING").get(null), server -> stopActiveRuntime());
            return true;
        } catch (Exception error) {
            return false;
        }
    }

    private static void register(Object event, final Consumer<Object> consumer) throws Exception {
        Method register = null;
        for (Method method : event.getClass().getMethods()) {
            if ("register".equals(method.getName()) && method.getParameterTypes().length == 1) {
                register = method;
                break;
            }
        }
        if (register == null) throw new NoSuchMethodException("Fabric event register");
        Class<?> callbackType = register.getParameterTypes()[0];
        Object callback = Proxy.newProxyInstance(callbackType.getClassLoader(),
                new Class<?>[] { callbackType }, (proxy, method, args) -> {
                    if (args != null && args.length > 0) consumer.accept(args[0]);
                    return null;
                });
        register.invoke(event, callback);
    }

    private static void stopActiveRuntime() {
        NmpfRuntime runtime = activeRuntime;
        activeRuntime = null;
        if (runtime != null) runtime.stop();
    }
}
