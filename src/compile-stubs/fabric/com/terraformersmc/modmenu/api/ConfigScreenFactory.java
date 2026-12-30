package com.terraformersmc.modmenu.api;
import net.minecraft.client.gui.screens.Screen;
public interface ConfigScreenFactory<T extends Screen> { T create(Screen parent); }
