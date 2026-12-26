package net.neoforged.fml;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;
public class ModContainer {
    public void registerConfig(ModConfig.Type type,ModConfigSpec spec) {}
    public <T extends IExtensionPoint> void registerExtensionPoint(Class<T> type,T point) {}
}
