package io.github.that1tg.nmpf.platform.forge;

import io.github.that1tg.nmpf.core.NmpfClientOptions;
import io.github.that1tg.nmpf.core.NmpfRuntime;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import java.io.File;

@Mod("nmpf")
public final class ForgeNmpf {
    private static final ForgeConfigSpec CLIENT_SPEC;
    private static final ForgeConfigSpec.BooleanValue SHOW_HOST_REPORT,SHOW_LAN_IP,HIDE_WAN_IP,CHECK_SERVER_STATUS;
    static {
        ForgeConfigSpec.Builder builder=new ForgeConfigSpec.Builder();
        SHOW_HOST_REPORT=builder.define("showHostReport",true);
        SHOW_LAN_IP=builder.define("showLanIp",true);
        HIDE_WAN_IP=builder.define("hideWanIp",false);
        CHECK_SERVER_STATUS=builder.define("checkServerStatus",true);
        CLIENT_SPEC=builder.build();
    }
    private NmpfRuntime runtime;

    public ForgeNmpf() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT,CLIENT_SPEC);
        MinecraftForge.EVENT_BUS.addListener((ServerStartedEvent event)->startServer(event));
        MinecraftForge.EVENT_BUS.addListener((ServerStoppingEvent event)->stopServer());
    }

    private void startServer(Object event) {
        if (FMLEnvironment.dist==Dist.CLIENT)
            NmpfClientOptions.set(SHOW_HOST_REPORT.get(),SHOW_LAN_IP.get(),HIDE_WAN_IP.get(),CHECK_SERVER_STATUS.get());
        else NmpfClientOptions.set(true,true,false,true);
        if (runtime!=null) runtime.stop();
        runtime=NmpfRuntime.start(new File("config","nmpf").toPath(),serverFrom(event));
    }

    private void stopServer() {
        if (runtime!=null) { runtime.stop(); runtime=null; }
    }

    private static Object serverFrom(Object event) {
        try { return event.getClass().getMethod("getServer").invoke(event); }
        catch (Exception ignored) { return null; }
    }
}
