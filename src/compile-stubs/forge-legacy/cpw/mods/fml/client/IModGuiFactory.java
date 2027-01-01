package cpw.mods.fml.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import java.util.Set;

public interface IModGuiFactory {
    void initialize(Minecraft minecraftInstance);
    Class<? extends GuiScreen> mainConfigGuiClass();
    Set<RuntimeOptionCategoryElement> runtimeGuiCategories();
    RuntimeOptionGuiHandler getHandlerFor(RuntimeOptionCategoryElement element);
    interface RuntimeOptionCategoryElement {}
    interface RuntimeOptionGuiHandler {}
}
