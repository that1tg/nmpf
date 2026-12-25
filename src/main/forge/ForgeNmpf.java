package io.github.that1tg.nmpf.platform.forge;

import io.github.that1tg.nmpf.core.NmpfClientOptions;
import io.github.that1tg.nmpf.core.NmpfConfigScreen;
import io.github.that1tg.nmpf.core.NmpfRuntime;
import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;

@Mod("nmpf")
public final class ForgeNmpf {
    private NmpfRuntime runtime;

    public ForgeNmpf() {
        NmpfClientOptions.load(new File("config","nmpf").toPath());
        registerClientScreen();
        MinecraftForge.EVENT_BUS.addListener((ServerStartedEvent event) -> startServer(event));
        MinecraftForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> stopServer());
    }

    @SuppressWarnings({"unchecked","rawtypes"})
    private static void registerClientScreen() {
        if (!NmpfConfigScreen.available()) return;
        try {
            Class<?> environment=Class.forName("net.minecraftforge.fml.loading.FMLEnvironment");
            if (!"CLIENT".equals(String.valueOf(environment.getField("dist").get(null)))) return;
            Class<?> factoryType=Class.forName("net.minecraftforge.client.ConfigScreenHandler$ConfigScreenFactory");
            Constructor<?> constructor=factoryType.getConstructor(BiFunction.class);
            BiFunction<Object,Object,Object> screen=(minecraft,parent) ->
                    NmpfConfigScreen.create(parent,"net.minecraft.network.chat.Component");
            Object factory=constructor.newInstance(screen);
            Object context=ModLoadingContext.get();
            Method register=context.getClass().getMethod("registerExtensionPoint",Class.class,Supplier.class);
            Supplier<Object> supplier=() -> factory;
            register.invoke(context,factoryType,supplier);
        } catch (Throwable ignored) {}
    }

    private void startServer(Object event) {
        Object server=serverFrom(event);
        if (runtime!=null) runtime.stop();
        runtime=NmpfRuntime.start(new File("config","nmpf").toPath(),server);
    }

    private void stopServer() {
        if (runtime!=null) { runtime.stop(); runtime=null; }
    }

    private static Object serverFrom(Object event) {
        try { return event.getClass().getMethod("getServer").invoke(event); }
        catch (Exception ignored) { return null; }
    }
}
