package io.github.that1tg.nmpf.platform.forge;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;
import java.io.File;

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
    private static Property geyserPort;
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
            geyserPort = configuration.get(Configuration.CATEGORY_CLIENT, "geyserPort",
                    NmpfBootstrap.getString(RUNTIME, "geyserPortOption"), "Single Geyser UDP server port.");
            otherServices = configuration.get(Configuration.CATEGORY_CLIENT, "otherServices",
                    NmpfBootstrap.getString(RUNTIME, "otherServicesOption"),
                    "Additional mappings: PROTOCOL PORT NAME; PROTOCOL PORT NAME; ...");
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

    private static void applyRuntimeOptions() {
        NmpfBootstrap.setBoolean(RUNTIME, "enabledOption", enabled.getBoolean(true));
        NmpfBootstrap.setBoolean(RUNTIME, "closePortsOnStopOption", closePortsOnStop.getBoolean(true));
        NmpfBootstrap.setString(RUNTIME, "gatewayOption", gateway.getString());
        NmpfBootstrap.setString(RUNTIME, "protocolOption", protocol.getString());
        NmpfBootstrap.setString(RUNTIME, "javaPortOption", javaPort.getString());
        NmpfBootstrap.setString(RUNTIME, "geyserPortOption", geyserPort.getString());
        NmpfBootstrap.setString(RUNTIME, "otherServicesOption", otherServices.getString());
    }
}
