package io.github.that1tg.nmpf.platform.forge;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.fml.client.IModGuiFactory;
import java.util.Collections;
import java.util.Set;

/** Forge's loader-visible factory delegates its implementation to the nested runtime. */
public final class ForgeGuiFactory implements IModGuiFactory {
    private final Object handler;

    public ForgeGuiFactory() {
        handler=NmpfBootstrap.createNestedHandler(
                "io.github.that1tg.nmpf.platform.forge.ForgeGuiFactoryHandler");
    }

    @Override
    public void initialize(Minecraft minecraftInstance) {
        NmpfBootstrap.invokeNested(handler,"initialize",
                new Class<?>[] { Minecraft.class },minecraftInstance);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Class<? extends GuiScreen> mainConfigGuiClass() {
        return (Class<? extends GuiScreen>)NmpfBootstrap.invokeNested(
                handler,"mainConfigGuiClass",new Class<?>[0]);
    }

    @Override
    public RuntimeOptionGuiHandler getHandlerFor(RuntimeOptionCategoryElement element) {
        return null;
    }

    @Override
    public boolean hasConfigGui() {
        return true;
    }

    @Override
    public GuiScreen createConfigGui(GuiScreen parentScreen) {
        return (GuiScreen)NmpfBootstrap.invokeNested(handler,"createConfigGui",
                new Class<?>[] { GuiScreen.class },parentScreen);
    }

    @Override
    public Set<RuntimeOptionCategoryElement> runtimeGuiCategories() {
        return Collections.emptySet();
    }

    /** Implemented in the nested runtime so Forge can load its native GuiConfig. */
    public static final class ForgeConfigScreen extends net.minecraftforge.fml.client.config.GuiConfig {
        public ForgeConfigScreen(GuiScreen parentScreen) {
            super(parentScreen,
                    new net.minecraftforge.common.config.ConfigElement(
                            ((net.minecraftforge.common.config.Configuration)
                                    NmpfBootstrap.call("io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig", "configuration", new Class<?>[] { boolean.class }, NmpfBootstrap.getBoolean("io.github.that1tg.nmpf.core.NmpfClientOptions", "hideWanIp")))
                                    .getCategory(net.minecraftforge.common.config.Configuration.CATEGORY_CLIENT))
                            .getChildElements(),
                    "nmpf", false, false, "NMPF");
        }
    }
}