package io.github.that1tg.nmpf.platform.fabric;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

public final class FabricModMenu implements ModMenuApi {
    @Override public ConfigScreenFactory<?> getModConfigScreenFactory() {
        if (!NmpfFabricConfigScreen.isAvailable()) return null;
        return parent -> NmpfFabricConfigScreen.create(parent);
    }
}
