package io.github.that1tg.nmpf.platform.forgelegacy;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

/** Client settings screen for legacy Forge versions. */
public final class LegacyForgeConfigScreen extends GuiScreen {
    private final GuiScreen parent;
    private GuiButton enabledButton;
    private GuiButton hideWanIpButton;

    public LegacyForgeConfigScreen(GuiScreen parent) {
        this.parent = parent;
    }

    public void initGui() {
        buttonList.clear();
        enabledButton = new GuiButton(0, width / 2 - 100, height / 2 - 35,
                200, 20, enabledLabel());
        hideWanIpButton = new GuiButton(1, width / 2 - 100, height / 2 - 5,
                200, 20, hideWanIpLabel());
        buttonList.add(enabledButton);
        buttonList.add(hideWanIpButton);
        buttonList.add(new GuiButton(2, width / 2 - 100, height / 2 + 25, 200, 20, "Done"));
    }

    private String enabledLabel() {
        return "Enable NMPF: " + (NmpfBootstrap.getBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "enabledOption") ? "ON" : "OFF");
    }

    private String hideWanIpLabel() {
        return "Hide WAN IP: " + (NmpfBootstrap.getBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "hideWanIp") ? "ON" : "OFF");
    }

    protected void actionPerformed(GuiButton button) {
        if (!button.enabled) return;
        if (button.id == 0) {
            NmpfBootstrap.setBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "enabledOption", !NmpfBootstrap.getBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "enabledOption"));
            enabledButton.displayString = enabledLabel();
        } else if (button.id == 1) {
            NmpfBootstrap.setBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "hideWanIp", !NmpfBootstrap.getBoolean("io.github.that1tg.nmpf.core.NmpfRuntime", "hideWanIp"));
            hideWanIpButton.displayString = hideWanIpLabel();
        } else if (button.id == 2) {
            mc.displayGuiScreen(parent);
        }
    }

    public void onGuiClosed() {
        NmpfBootstrap.call("io.github.that1tg.nmpf.core.NmpfRuntime", "saveClientOptionsAndRefresh", new Class<?>[0]);
    }

    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        drawCenteredString(fontRendererObj, "NMPF Settings", width / 2, height / 2 - 55, 0xFFFFFF);
        drawCenteredString(fontRendererObj,
                "Enable or disable port mapping and control WAN address visibility.",
                width / 2, height / 2 - 60, 0xA0A0A0);
        super.drawScreen(mouseX, mouseY, partialTicks);
    }
}