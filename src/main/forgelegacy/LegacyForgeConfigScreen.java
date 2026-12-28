package io.github.that1tg.nmpf.platform.forgelegacy;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

/** Client settings screen for legacy Forge versions. */
public final class LegacyForgeConfigScreen extends GuiScreen {
    private final GuiScreen parent;
    private GuiButton hideWanIpButton;

    public LegacyForgeConfigScreen(GuiScreen parent) {
        this.parent = parent;
    }

    public void initGui() {
        buttonList.clear();
        hideWanIpButton = new GuiButton(0, width / 2 - 100, height / 2 - 10,
                200, 20, hideWanIpLabel());
        buttonList.add(hideWanIpButton);
        buttonList.add(new GuiButton(1, width / 2 - 100, height / 2 + 20, 200, 20, "Done"));
    }

    private String hideWanIpLabel() {
        return "Hide WAN IP: " + (NmpfBootstrap.getBoolean("io.github.that1tg.nmpf.core.NmpfClientOptions", "hideWanIp") ? "ON" : "OFF");
    }

    protected void actionPerformed(GuiButton button) {
        if (!button.enabled) return;
        if (button.id == 0) {
            NmpfBootstrap.setBoolean("io.github.that1tg.nmpf.core.NmpfClientOptions", "hideWanIp", !NmpfBootstrap.getBoolean("io.github.that1tg.nmpf.core.NmpfClientOptions", "hideWanIp"));
            hideWanIpButton.displayString = hideWanIpLabel();
        } else if (button.id == 1) {
            mc.displayGuiScreen(parent);
        }
    }

    public void onGuiClosed() {
        NmpfBootstrap.call("io.github.that1tg.nmpf.core.NmpfClientOptions", "save", new Class<?>[0]);
    }

    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        drawCenteredString(fontRendererObj, "NMPF Settings", width / 2, height / 2 - 55, 0xFFFFFF);
        drawCenteredString(fontRendererObj,
                "Controls whether the WAN address appears in the private host report.",
                width / 2, height / 2 - 30, 0xA0A0A0);
        super.drawScreen(mouseX, mouseY, partialTicks);
    }
}