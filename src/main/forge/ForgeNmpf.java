package io.github.that1tg.nmpf.platform.forge;

import io.github.that1tg.nmpf.core.NmpfClientOptions;
import io.github.that1tg.nmpf.core.NmpfConfigScreen;
import io.github.that1tg.nmpf.core.NmpfRuntime;
import java.io.File;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;

@Mod("nmpf")
public final class ForgeNmpf {
    private NmpfRuntime runtime;

    public ForgeNmpf() {
        NmpfClientOptions.load(new File("config","nmpf").toPath());
        if (FMLEnvironment.dist==Dist.CLIENT && NmpfConfigScreen.available())
            ModLoadingContext.get().registerExtensionPoint(ConfigScreenHandler.ConfigScreenFactory.class,
                    () -> new ConfigScreenHandler.ConfigScreenFactory((minecraft,parent) ->
                            (net.minecraft.client.gui.screens.Screen)NmpfConfigScreen.create(parent,
                                    "net.minecraft.network.chat.Component")));
        MinecraftForge.EVENT_BUS.addListener((ServerStartedEvent event) -> startServer(event));
        MinecraftForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> stopServer());
    }

    private void startServer(Object event) {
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
