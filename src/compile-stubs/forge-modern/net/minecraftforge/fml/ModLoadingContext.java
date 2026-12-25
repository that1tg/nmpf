package net.minecraftforge.fml;
import java.util.function.Supplier;
public final class ModLoadingContext {
    public static ModLoadingContext get() { return null; }
    public <T> void registerExtensionPoint(Class<T> type,Supplier<T> factory) {}
}
