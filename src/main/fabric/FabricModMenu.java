package io.github.that1tg.nmpf.platform.fabric;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import net.minecraft.client.gui.screens.Screen;

public final class FabricModMenu implements ModMenuApi {
    @Override public ConfigScreenFactory<?> getModConfigScreenFactory() {
        if (!Boolean.TRUE.equals(NmpfBootstrap.call("io.github.that1tg.nmpf.core.NmpfConfigScreen", "available", new Class<?>[0]))) return null;
        return parent -> (Screen) NmpfBootstrap.call("io.github.that1tg.nmpf.core.NmpfConfigScreen", "create", new Class<?>[] { Object.class, String.class }, parent, "net.minecraft.network.chat.Component");
    }
}
