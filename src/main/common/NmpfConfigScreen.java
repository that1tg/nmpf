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
            Class<?> text = Class.forName(textType);
            Object builder = Class.forName("me.shedaniel.clothconfig2.api.ConfigBuilder")
                    .getMethod("create").invoke(null);
            call(builder, "setParentScreen", parent);
            call(builder, "setTitle", literal(text, "NMPF Client Settings"));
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
            addString(category, entries, text, "Java port",
                    NmpfRuntime.javaPortOption, "25565",
                    value -> {
                        NmpfRuntime.javaPortOption = value;
                        NmpfRuntime.tcpPortsOption = value;
                    });
            addString(category, entries, text, "Geyser port",
                    NmpfRuntime.geyserPortOption, "19132",
                    value -> {
                        NmpfRuntime.geyserPortOption = value;
                        NmpfRuntime.udpPortsOption = value;
                    });
            addString(category, entries, text, "Other services (PROTO PORT NAME; ...)",
                    NmpfRuntime.otherServicesOption,
                    "UDP 24454 Simple Voice Chat; TCP 8100 BlueMap",
                    value -> NmpfRuntime.otherServicesOption = value);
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
        Object option = call(entries, "startStrField", literal(text, label), value);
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
