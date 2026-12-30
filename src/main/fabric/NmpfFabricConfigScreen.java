package io.github.that1tg.nmpf.platform.fabric;

import io.github.that1tg.nmpf.core.NmpfConfigScreen;
import net.minecraft.client.gui.screens.Screen;

public final class NmpfFabricConfigScreen {
    private NmpfFabricConfigScreen() {}
    public static boolean isAvailable() { return NmpfConfigScreen.available(); }
    public static Screen create(Object parent) {
        return (Screen)NmpfConfigScreen.create(parent,"net.minecraft.network.chat.Component");
    }
}
