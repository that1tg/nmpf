package io.github.that1tg.nmpf.platform.fabric;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import net.minecraft.client.gui.screen.Screen;

public final class FabricModMenu implements ModMenuApi {
    @Override public ConfigScreenFactory<?> getModConfigScreenFactory() {
        if (!NmpfBootstrap.clientConfigAvailable()) return null;
        return parent -> (Screen) NmpfBootstrap.createClientConfigScreen(parent, "net.minecraft.text.Text");
    }
}