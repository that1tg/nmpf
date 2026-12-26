package io.github.that1tg.nmpf.platform.neoforge;

import net.minecraft.client.gui.screens.Screen;
import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

public final class NmpfNeoForgeConfigScreen implements IConfigScreenFactory {
    @Override public Screen createScreen(ModContainer container,Screen parent) {
        return new ConfigurationScreen(container,parent);
    }
}
