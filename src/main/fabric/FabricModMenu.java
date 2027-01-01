package io.github.that1tg.nmpf.platform.fabric;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import java.lang.reflect.Proxy;

/** Uses Mod Menu's own runtime-mapped Screen interface, avoiding hard-coded Minecraft names. */
public final class FabricModMenu implements ModMenuApi {
    @Override public ConfigScreenFactory<?> getModConfigScreenFactory() {
        if (!Boolean.TRUE.equals(NmpfBootstrap.call(
                "io.github.that1tg.nmpf.core.NmpfConfigScreen", "available", new Class<?>[0]))) return null;

        return (ConfigScreenFactory<?>) Proxy.newProxyInstance(
                ConfigScreenFactory.class.getClassLoader(),
                new Class<?>[] { ConfigScreenFactory.class },
                (proxy, method, arguments) -> {
                    if ("create".equals(method.getName())) {
                        Object parent = arguments == null || arguments.length == 0 ? null : arguments[0];
                        return NmpfBootstrap.call(
                                "io.github.that1tg.nmpf.core.NmpfConfigScreen",
                                "create",
                                new Class<?>[] { Object.class, String.class },
                                parent,
                                textType());
                    }
                    if ("toString".equals(method.getName())) return "NMPF Config Screen Factory";
                    if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
                    if ("equals".equals(method.getName()))
                        return arguments != null && arguments.length == 1 && proxy == arguments[0];
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static String textType() {
        String[] candidates = {
                "net.minecraft.network.chat.Component",
                "net.minecraft.class_2561",
                "net.minecraft.text.Text"
        };
        ClassLoader loader = FabricModMenu.class.getClassLoader();
        for (String candidate : candidates) try {
            Class.forName(candidate, false, loader);
            return candidate;
        } catch (ClassNotFoundException ignored) {}
        return candidates[0];
    }
}
