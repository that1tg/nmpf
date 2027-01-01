package net.minecraftforge.fml;
import java.util.function.Supplier;
public final class ModLoadingContext {
    public static ModLoadingContext get() { return null; }
    public <T> void registerExtensionPoint(Class<T> type,Supplier<T> factory) {}
    public void registerConfig(net.minecraftforge.fml.config.ModConfig.Type type,net.minecraftforge.common.ForgeConfigSpec spec) {}
}
