package net.minecraftforge.fml.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import java.util.Set;

/** Compile-time superset of the Forge 1.8.9 and 1.12 IModGuiFactory contracts. */
public interface IModGuiFactory {
    void initialize(Minecraft minecraftInstance);
    Class<? extends GuiScreen> mainConfigGuiClass();
    RuntimeOptionGuiHandler getHandlerFor(RuntimeOptionCategoryElement element);
    Set<RuntimeOptionCategoryElement> runtimeGuiCategories();
    boolean hasConfigGui();
    GuiScreen createConfigGui(GuiScreen parentScreen);

    class RuntimeOptionCategoryElement {
        public final String parent;
        public final String child;
        public RuntimeOptionCategoryElement(String parent,String child) {
            this.parent=parent;
            this.child=child;
        }
    }

    interface RuntimeOptionGuiHandler {
    }
}
