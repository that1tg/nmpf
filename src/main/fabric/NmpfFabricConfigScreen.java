package io.github.that1tg.nmpf.platform.fabric;

import io.github.that1tg.nmpf.core.NmpfClientOptions;
import java.lang.reflect.Method;
import java.util.function.Consumer;
import net.minecraft.client.gui.screen.Screen;

/** Optional Cloth Config UI. Cloth Config remains a client-only optional dependency. */
public final class NmpfFabricConfigScreen {
    private NmpfFabricConfigScreen() {}

    public static boolean isAvailable() {
        try {
            Class.forName("me.shedaniel.clothconfig2.api.ConfigBuilder");
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static Screen create(Object parent) {
        try {
            Class<?> textClass = Class.forName("net.minecraft.text.Text");
            Object builder = Class.forName("me.shedaniel.clothconfig2.api.ConfigBuilder")
                    .getMethod("create").invoke(null);
            call(builder, "setParentScreen", parent);
            call(builder, "setTitle", text(textClass, "NMPF Client Settings"));
            call(builder, "setSavingRunnable", (Runnable)NmpfClientOptions::save);
            Object category = call(builder, "getOrCreateCategory", text(textClass, "General"));
            Object entries = call(builder, "entryBuilder");
            add(category, entries, textClass, "Show host-only status report",
                    NmpfClientOptions.showHostReport, true,
                    value -> NmpfClientOptions.showHostReport = value);
            add(category, entries, textClass, "Show LAN IP",
                    NmpfClientOptions.showLanIp, true,
                    value -> NmpfClientOptions.showLanIp = value);
            add(category, entries, textClass, "Hide WAN IP",
                    NmpfClientOptions.hideWanIp, false,
                    value -> NmpfClientOptions.hideWanIp = value);
            add(category, entries, textClass, "Check server reachability",
                    NmpfClientOptions.checkServerStatus, true,
                    value -> NmpfClientOptions.checkServerStatus = value);
            return (Screen)call(builder, "build");
        } catch (Exception error) {
            throw new IllegalStateException("Unable to create the NMPF settings screen", error);
        }
    }

    private static void add(Object category, Object entries, Class<?> textClass, String label,
            boolean current, boolean defaultValue, Consumer<Boolean> save) throws Exception {
        Object toggle = call(entries, "startBooleanToggle", text(textClass, label), current);
        toggle = call(toggle, "setDefaultValue", defaultValue);
        toggle = call(toggle, "setSaveConsumer", save);
        call(category, "addEntry", call(toggle, "build"));
    }

    private static Object text(Class<?> type, String value) throws Exception {
        try { return type.getMethod("literal", String.class).invoke(null, value); }
        catch (NoSuchMethodException missing) { return type.getMethod("of", String.class).invoke(null, value); }
    }

    private static Object call(Object target, String name, Object... arguments) throws Exception {
        for (Method method : target.getClass().getMethods()) {
            if (!method.getName().equals(name) || method.getParameterTypes().length != arguments.length) continue;
            Class<?>[] types = method.getParameterTypes();
            boolean compatible = true;
            for (int i = 0; i < types.length; i++) {
                if (arguments[i] == null) continue;
                Class<?> actual = arguments[i].getClass();
                if (!types[i].isAssignableFrom(actual)
                        && !(types[i] == boolean.class && actual == Boolean.class)) {
                    compatible = false;
                    break;
                }
            }
            if (compatible) return method.invoke(target, arguments);
        }
        throw new NoSuchMethodException(target.getClass().getName() + "." + name);
    }
}
