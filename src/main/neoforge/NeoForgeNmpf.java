package io.github.that1tg.nmpf.platform.neoforge;

import io.github.that1tg.nmpf.core.NmpfClientOptions;
import io.github.that1tg.nmpf.core.NmpfRuntime;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import java.nio.file.Path;

@Mod("nmpf")
public final class NeoForgeNmpf {
    private static final ModConfigSpec CLIENT_SPEC;
    private static final ModConfigSpec.BooleanValue SHOW_HOST_REPORT;
    private static final ModConfigSpec.BooleanValue SHOW_LAN_IP;
    private static final ModConfigSpec.BooleanValue HIDE_WAN_IP;
    private static final ModConfigSpec.BooleanValue CHECK_SERVER_STATUS;
    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        SHOW_HOST_REPORT = builder.define("showHostReport", true);
        SHOW_LAN_IP = builder.define("showLanIp", true);
        HIDE_WAN_IP = builder.define("hideWanIp", false);
        CHECK_SERVER_STATUS = builder.define("checkServerStatus", true);
        CLIENT_SPEC = builder.build();
    }

    private final Path directory = FMLPaths.CONFIGDIR.get().resolve("nmpf");
    private NmpfRuntime runtime;

    public NeoForgeNmpf(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, CLIENT_SPEC);
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> startServer(event));
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> stopServer());
    }

    private void startServer(Object event) {
        Object server = serverFrom(event);
        NmpfClientOptions.set(SHOW_HOST_REPORT.get(), SHOW_LAN_IP.get(),
                HIDE_WAN_IP.get(), CHECK_SERVER_STATUS.get());
        if (runtime != null) runtime.stop();
        runtime = NmpfRuntime.start(directory, server);
    }

    private void stopServer() {
        if (runtime != null) {
            runtime.stop();
            runtime = null;
        }
    }

    private static Object serverFrom(Object event) {
        try { return event.getClass().getMethod("getServer").invoke(event); }
        catch (Exception ignored) { return null; }
    }
}
