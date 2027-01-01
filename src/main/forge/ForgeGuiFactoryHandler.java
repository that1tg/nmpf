package io.github.that1tg.nmpf.platform.forge;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.event.ConfigChangedEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Implementation for Forge's Mods-list client configuration screen. */
public final class ForgeGuiFactoryHandler {
    public ForgeGuiFactoryHandler() {}

    public void initialize(Minecraft minecraftInstance) {
        NmpfBootstrap.call("io.github.that1tg.nmpf.core.NmpfRuntime", "loadClientOptions", new Class<?>[] { java.nio.file.Path.class }, new File("config","nmpf").toPath());
        NmpfBootstrap.setBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "hideWanIp", Boolean.TRUE.equals(
                NmpfBootstrap.call("io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig", "load", new Class<?>[] { boolean.class },
                        NmpfBootstrap.getBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "hideWanIp"))));
        try {
            Object bus=MinecraftForge.EVENT_BUS;
            bus.getClass().getMethod("register",Object.class).invoke(bus,this);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not register the NMPF config-change listener.",error);
        }
    }

    @SuppressWarnings("unchecked")
    public Class<? extends GuiScreen> mainConfigGuiClass() {
        return (Class<? extends GuiScreen>)NmpfBootstrap.nestedClass("io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory$ForgeConfigScreen");
    }

    public GuiScreen createConfigGui(GuiScreen parentScreen) {
        return (GuiScreen)NmpfBootstrap.createNestedHandler("io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory$ForgeConfigScreen",
                new Class<?>[] { GuiScreen.class }, parentScreen);
    }

    @SubscribeEvent
    public void onConfigChanged(ConfigChangedEvent.OnConfigChangedEvent event) {
        if (!"nmpf".equals(configEventModId(event))) return;
        NmpfBootstrap.setBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "hideWanIp", Boolean.TRUE.equals(
                NmpfBootstrap.call("io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig", "saveAndRead", new Class<?>[0])));
        NmpfBootstrap.call("io.github.that1tg.nmpf.core.NmpfRuntime", "saveClientOptionsAndRefresh", new Class<?>[0]);
    }

    private static String configEventModId(Object event) {
        try {
            Field field=event.getClass().getField("modID");
            return String.valueOf(field.get(event));
        } catch (ReflectiveOperationException ignored) {
            try {
                Method getter=event.getClass().getMethod("getModID");
                return String.valueOf(getter.invoke(event));
            } catch (ReflectiveOperationException unavailable) {
                return "";
            }
        }
    }
}