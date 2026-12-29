package io.github.that1tg.nmpf.platform.fabric;

import io.github.that1tg.nmpf.core.NmpfConfigScreen;
import net.minecraft.class_437;

public final class NmpfFabricConfigScreen {
    private NmpfFabricConfigScreen() {}
    public static boolean isAvailable() { return NmpfConfigScreen.available(); }
    public static class_437 create(Object parent) {
        return (class_437)NmpfConfigScreen.create(parent,"net.minecraft.class_2561");
    }
}
