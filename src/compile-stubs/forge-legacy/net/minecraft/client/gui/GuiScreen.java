package net.minecraft.client.gui;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;

public class GuiScreen {
    protected Minecraft mc;
    protected int width;
    protected int height;
    protected FontRenderer fontRendererObj;
    protected final List<GuiButton> buttonList=new ArrayList<GuiButton>();
    public void initGui() {}
    protected void actionPerformed(GuiButton button) {}
    public void onGuiClosed() {}
    public void drawDefaultBackground() {}
    public void drawCenteredString(FontRenderer font,String text,int x,int y,int color) {}
    public void drawScreen(int mouseX,int mouseY,float partialTicks) {}
}
