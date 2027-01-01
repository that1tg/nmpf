package io.github.that1tg.nmpf.core;

import java.lang.reflect.Method;
import java.util.function.Consumer;

/** Shared optional Cloth Config UI for Fabric and Forge clients. */
public final class NmpfConfigScreen {
    private NmpfConfigScreen() {}

    public static boolean available() {
        try { Class.forName("me.shedaniel.clothconfig2.api.ConfigBuilder"); return true; }
        catch (Throwable ignored) { return false; }
    }

    public static Object create(Object parent, String textType) {
        try {
            NmpfRuntime.reloadClientOptions();
            Class<?> text = Class.forName(textType);
            Object builder = Class.forName("me.shedaniel.clothconfig2.api.ConfigBuilder")
                    .getMethod("create").invoke(null);
            call(builder, "setParentScreen", parent);
            call(builder, "setTitle", literal(text, "NMPF Settings"));
            call(builder, "setSavingRunnable", (Runnable) NmpfRuntime::saveClientOptions);

            Object category = call(builder, "getOrCreateCategory", literal(text, "General"));
            Object entries = call(builder, "entryBuilder");

            addBoolean(category, entries, text, "Enable NMPF",
                    NmpfRuntime.enabledOption, true,
                    value -> NmpfRuntime.enabledOption = value);
            addBoolean(category, entries, text, "Close ports on stop",
                    NmpfRuntime.closePortsOnStopOption, true,
                    value -> NmpfRuntime.closePortsOnStopOption = value);
            addString(category, entries, text, "Gateway",
                    NmpfRuntime.gatewayOption, "automatic",
                    value -> NmpfRuntime.gatewayOption = value);
            addString(category, entries, text, "Protocol",
                    NmpfRuntime.protocolOption, "automatic",
                    value -> NmpfRuntime.protocolOption = value);
            addString(category, entries, text, "Java TCP port",
                    NmpfRuntime.javaPortOption, "25565",
                    value -> NmpfRuntime.javaPortOption = value);

            for (int i = 0; i < 25; i++) {
                final int index = i;
                addString(category, entries, text,
                        "Additional port " + (i + 1) + " (TCP 8100 or UDP 19132)",
                        NmpfRuntime.getServicePortOption(i), "",
                        value -> NmpfRuntime.setServicePortOption(index, value));
            }

            addString(category, entries, text, "MOTD line 1",
                    NmpfRuntime.motdLine1Option, "A Minecraft Server",
                    value -> NmpfRuntime.motdLine1Option = value);
            addString(category, entries, text, "MOTD line 2 (blank keeps NMPF footer)",
                    NmpfRuntime.motdLine2Option, "",
                    value -> NmpfRuntime.motdLine2Option = value);
            addBoolean(category, entries, text, "Hide WAN IP",
                    NmpfRuntime.hideWanIp, false,
                    value -> NmpfRuntime.hideWanIp = value);
            return call(builder, "build");
        } catch (Exception error) {
            throw new IllegalStateException("Unable to create NMPF settings screen", error);
        }
    }

    private static void addBoolean(Object category, Object entries, Class<?> text,
                                   String label, boolean value, boolean defaultValue,
                                   Consumer<Boolean> save) throws Exception {
        Object option = call(entries, "startBooleanToggle", literal(text, label), value);
        option = call(option, "setDefaultValue", defaultValue);
        option = call(option, "setSaveConsumer", save);
        call(category, "addEntry", call(option, "build"));
    }

    private static void addString(Object category, Object entries, Class<?> text,
                                  String label, String value, String defaultValue,
                                  Consumer<String> save) throws Exception {
        Object option = call(entries, "startStrField", literal(text, label), value == null ? "" : value);
        option = call(option, "setDefaultValue", defaultValue);
        option = call(option, "setSaveConsumer", save);
        call(category, "addEntry", call(option, "build"));
    }

    private static Object literal(Class<?> type, String value) throws Exception {
        for (String method : new String[] {
                "literal", "of", "method_30163", "method_43470", "method_10851"
        }) try {
            return type.getMethod(method, String.class).invoke(null, value);
        } catch (NoSuchMethodException ignored) {}
        throw new NoSuchMethodException("Minecraft text literal factory");
    }

    private static Object call(Object target, String name, Object... args) throws Exception {
        for (Method method : target.getClass().getMethods()) {
            if (!method.getName().equals(name) || method.getParameterTypes().length != args.length) continue;
            try { return method.invoke(target, args); }
            catch (IllegalArgumentException ignored) {}
        }
        throw new NoSuchMethodException(name);
    }
}
