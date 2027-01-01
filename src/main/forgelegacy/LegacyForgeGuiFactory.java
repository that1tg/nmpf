package io.github.that1tg.nmpf.platform.forgelegacy;

import cpw.mods.fml.client.IModGuiFactory;
import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import java.io.File;
import java.util.Collections;
import java.util.Set;

/** Exposes the legacy client settings screen through Forge's Mods > NMPF > Config button. */
public final class LegacyForgeGuiFactory implements IModGuiFactory {
    public void initialize(Minecraft minecraftInstance) {
        NmpfBootstrap.call("io.github.that1tg.nmpf.core.NmpfRuntime", "loadClientOptions", new Class<?>[] { java.nio.file.Path.class }, new File("config", "nmpf").toPath());
    }

    @SuppressWarnings("unchecked")
    public Class<? extends GuiScreen> mainConfigGuiClass() {
        return (Class<? extends GuiScreen>) NmpfBootstrap.nestedClass(
                "io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeConfigScreen");
    }

    public Set<RuntimeOptionCategoryElement> runtimeGuiCategories() {
        return Collections.emptySet();
    }

    public RuntimeOptionGuiHandler getHandlerFor(RuntimeOptionCategoryElement element) {
        return null;
    }
}