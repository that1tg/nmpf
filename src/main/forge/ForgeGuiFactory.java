package io.github.that1tg.nmpf.platform.forge;

import io.github.that1tg.nmpf.core.NmpfClientOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.config.ConfigElement;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.fml.client.IModGuiFactory;
import net.minecraftforge.fml.client.config.GuiConfig;
import net.minecraftforge.fml.client.event.ConfigChangedEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;

public final class ForgeGuiFactory implements IModGuiFactory {
    public ForgeGuiFactory() {}

    @Override
    public void initialize(Minecraft minecraftInstance) {
        ForgeLegacyClientConfig.load(NmpfClientOptions.hideWanIp);
        try {
            Object bus=MinecraftForge.EVENT_BUS;
            bus.getClass().getMethod("register",Object.class).invoke(bus,this);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not register the NMPF config-change listener.",error);
        }
    }

    // Forge 1.8.9's IModGuiFactory contract.
    @Override
    public Class<? extends GuiScreen> mainConfigGuiClass() {
        return ForgeConfigScreen.class;
    }

    @Override
    public RuntimeOptionGuiHandler getHandlerFor(RuntimeOptionCategoryElement element) {
        return null;
    }

    // Forge 1.12's IModGuiFactory contract.
    @Override
    public boolean hasConfigGui() {
        return true;
    }

    @Override
    public GuiScreen createConfigGui(GuiScreen parentScreen) {
        return new ForgeConfigScreen(parentScreen);
    }

    @Override
    public Set<RuntimeOptionCategoryElement> runtimeGuiCategories() {
        return Collections.emptySet();
    }

    @SubscribeEvent
    public void onConfigChanged(ConfigChangedEvent.OnConfigChangedEvent event) {
        if (!"nmpf".equals(configEventModId(event))) return;
        NmpfClientOptions.hideWanIp=ForgeLegacyClientConfig.saveAndRead();
        NmpfClientOptions.save();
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

    public static final class ForgeConfigScreen extends GuiConfig {
        public ForgeConfigScreen(GuiScreen parentScreen) {
            super(parentScreen,
                    new ConfigElement(ForgeLegacyClientConfig.configuration(
                            NmpfClientOptions.hideWanIp).getCategory(Configuration.CATEGORY_CLIENT))
                            .getChildElements(),
                    "nmpf",false,false,"NMPF");
        }
    }
}
