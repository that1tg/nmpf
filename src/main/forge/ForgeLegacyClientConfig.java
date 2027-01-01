package io.github.that1tg.nmpf.platform.forge;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;
import java.io.File;
import java.lang.reflect.Method;

/** Forge 1.8-1.12 native GuiConfig backing settings. */
final class ForgeLegacyClientConfig {
    private static final String RUNTIME = "io.github.that1tg.nmpf.core.NmpfRuntime";
    private static Configuration configuration;
    private static Property enabled;
    private static Property hideWanIp;
    private static Property closePortsOnStop;
    private static Property gateway;
    private static Property protocol;
    private static Property javaPort;
    private static Property otherServices;

    private ForgeLegacyClientConfig() {}

    private static synchronized void ensureLoaded(boolean defaultHideWan) {
        if (configuration == null) {
            configuration = new Configuration(new File("config", "nmpf.cfg"));
            configuration.load();
        }
        if (enabled == null) {
            enabled = configuration.get(Configuration.CATEGORY_CLIENT, "enabled",
                    NmpfBootstrap.getBoolean(RUNTIME, "enabledOption"),
                    "Enable or disable NMPF port mapping.");
            hideWanIp = configuration.get(Configuration.CATEGORY_CLIENT, "hideWanIp", defaultHideWan,
                    "Hide the WAN IP address in the integrated-server owner report.");
            closePortsOnStop = configuration.get(Configuration.CATEGORY_CLIENT, "closePortsOnStop",
                    NmpfBootstrap.getBoolean(RUNTIME, "closePortsOnStopOption"),
                    "Remove NMPF-created port mappings when the server stops.");
            gateway = configuration.get(Configuration.CATEGORY_CLIENT, "gateway",
                    NmpfBootstrap.getString(RUNTIME, "gatewayOption"), "Gateway IP address, or automatic.");
            protocol = configuration.get(Configuration.CATEGORY_CLIENT, "protocol",
                    NmpfBootstrap.getString(RUNTIME, "protocolOption"),
                    "Mapping protocol: automatic, upnp, natpmp, or pcp.");
            javaPort = configuration.get(Configuration.CATEGORY_CLIENT, "javaPort",
                    NmpfBootstrap.getString(RUNTIME, "javaPortOption"), "Single Java TCP server port.");
            otherServices = configuration.get(Configuration.CATEGORY_CLIENT, "otherServices",
                    NmpfBootstrap.getString(RUNTIME, "otherServicesOption"),
                    "Additional mappings: TCP 8100; UDP 19132; UDP 24454; ...");
            migrateLegacyGeyserProperty();
            if (configuration.hasChanged()) configuration.save();
        }
    }

    static synchronized boolean load(boolean defaultValue) {
        ensureLoaded(defaultValue);
        applyRuntimeOptions();
        return hideWanIp.getBoolean(defaultValue);
    }

    static synchronized Configuration configuration(boolean defaultValue) {
        ensureLoaded(defaultValue);
        applyRuntimeOptions();
        return configuration;
    }

    static synchronized boolean saveAndRead() {
        ensureLoaded(false);
        configuration.save();
        applyRuntimeOptions();
        return hideWanIp.getBoolean(false);
    }

    private static void migrateLegacyGeyserProperty() {
        try {
            Object category = configuration.getCategory(Configuration.CATEGORY_CLIENT);
            Method containsKey = category.getClass().getMethod("containsKey", Object.class);
            if (!Boolean.TRUE.equals(containsKey.invoke(category, "geyserPort"))) return;

            Property legacyGeyser = configuration.get(Configuration.CATEGORY_CLIENT, "geyserPort",
                    "19132", "Migrated to otherServices as a UDP service.");
            String migrated = migrateLegacyGeyserService(
                    otherServices.getString(), legacyGeyser.getString());
            otherServices.getClass().getMethod("set", String.class).invoke(otherServices, migrated);
            category.getClass().getMethod("remove", Object.class).invoke(category, "geyserPort");
            configuration.save();
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not migrate the legacy Geyser config setting.", error);
        }
    }

    private static String migrateLegacyGeyserService(String current, String legacyPort) {
        StringBuilder result = new StringBuilder();
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?i)(TCP|UDP)\\s+([0-9]{1,5})(?:\\s+[^;]*)?")
                .matcher(current == null ? "" : current);
        while (matcher.find()) {
            String entry = matcher.group(1).toUpperCase(java.util.Locale.ROOT) + " " + matcher.group(2);
            if (result.length() > 0) result.append("; ");
            result.append(entry);
        }
        int port = 0;
        try { port = Integer.parseInt(legacyPort == null ? "" : legacyPort.trim()); }
        catch (NumberFormatException ignored) {}
        if (port >= 1 && port <= 65535) {
            String entry = "UDP " + port;
            if (!result.toString().contains(entry)) {
                if (result.length() > 0) result.append("; ");
                result.append(entry);
            }
        }
        return result.toString();
    }
    private static void applyRuntimeOptions() {
        NmpfBootstrap.setBoolean(RUNTIME, "enabledOption", enabled.getBoolean(true));
        NmpfBootstrap.setBoolean(RUNTIME, "hideWanIp", hideWanIp.getBoolean(false));
        NmpfBootstrap.setBoolean(RUNTIME, "closePortsOnStopOption", closePortsOnStop.getBoolean(true));
        NmpfBootstrap.setString(RUNTIME, "gatewayOption", gateway.getString());
        NmpfBootstrap.setString(RUNTIME, "protocolOption", protocol.getString());
        NmpfBootstrap.setString(RUNTIME, "javaPortOption", javaPort.getString());
        NmpfBootstrap.call(RUNTIME, "setAdditionalPortsFromText",
                new Class<?>[] { String.class }, otherServices.getString());
        NmpfBootstrap.call(RUNTIME, "saveClientOptions", new Class<?>[0]);
    }
}
