package io.github.sumomonight.vce.client.screen;

import io.github.sumomonight.vce.block.entity.ControllerBlockEntity;
import io.github.sumomonight.vce.menu.ControlTerminalMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

public class ControlTerminalScreen extends AbstractContainerScreen<ControlTerminalMenu> {

    private Button startBtn;
    private Button stopBtn;
    private Button autoBtn;

    public ControlTerminalScreen(ControlTerminalMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 220;
        this.imageHeight = 166;
    }

    private void sendBtn(int id) {
        if (this.minecraft != null && this.minecraft.gameMode != null) {
            this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, id);
        }
    }

    @Override
    protected void init() {
        super.init();
        int x = leftPos;
        int y = topPos;

        startBtn = addRenderableWidget(Button.builder(Component.literal("START"), b -> sendBtn(ControlTerminalMenu.BTN_START))
                .bounds(x + 12, y + 118, 62, 20).build());
        stopBtn = addRenderableWidget(Button.builder(Component.literal("STOP"), b -> sendBtn(ControlTerminalMenu.BTN_STOP))
                .bounds(x + 79, y + 118, 62, 20).build());
        autoBtn = addRenderableWidget(Button.builder(Component.literal("AUTO: OFF"), b -> sendBtn(ControlTerminalMenu.BTN_TOGGLE_AUTO))
                .bounds(x + 146, y + 118, 62, 20).build());
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        ControllerBlockEntity ctrl = menu.blockEntity.getController();
        if (ctrl == null) {
            startBtn.active = false;
            stopBtn.active = false;
            autoBtn.active = false;
            autoBtn.setMessage(Component.literal("AUTO: -"));
            return;
        }
        startBtn.active = ctrl.canStartSimulation();
        stopBtn.active = ctrl.isBusy();
        autoBtn.active = ctrl.isFormed();
        autoBtn.setMessage(Component.literal(ctrl.isAutoMode() ? "AUTO: ON" : "AUTO: OFF"));
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;

        g.fill(x, y, x + imageWidth, y + imageHeight, 0xFF2B2B2B);
        g.fill(x + 2, y + 2, x + imageWidth - 2, y + imageHeight - 2, 0xFF3C3F41);

        // 進捗バー
        ControllerBlockEntity ctrl = menu.blockEntity.getController();
        int pct = ctrl != null ? ctrl.getProgressPercent() : 0;
        g.fill(x + 12, y + 102, x + imageWidth - 12, y + 112, 0xFF1A1C1E);
        if (pct > 0) {
            int barW = (imageWidth - 26) * Math.min(100, pct) / 100;
            g.fill(x + 13, y + 103, x + 13 + barW, y + 111, 0xFF4CAF50);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(this.font, "Control Terminal", 8, 6, 0xFFE0E0E0, false);

        ControllerBlockEntity ctrl = menu.blockEntity.getController();
        if (ctrl == null || !ctrl.isFormed()) {
            g.drawString(this.font, "Multiblock: UNFORMED", 12, 24, 0xFFFF6666, false);
            g.drawString(this.font, "Arrange 3x2x1 around Controller", 12, 40, 0xFFAAAAAA, false);
            return;
        }

        int dispSide = ctrl.isBusy() && ctrl.getSimSide() > 0 ? ctrl.getSimSide() : ctrl.getPreviewSide();
        long dispDraw = ctrl.isBusy() ? ctrl.getCurrentFePerTick() : ctrl.getPreviewFePerTick();

        g.drawString(this.font, "Status: " + ctrl.getStatusText(), 12, 21, 0xFF88FF88, false);
        g.drawString(this.font, "Area: " + dispSide + "x" + dispSide + " (" + (dispSide * dispSide) + " chunks)", 12, 33, 0xFF88CCFF, false);
        g.drawString(this.font, "Seed: " + ctrl.getLastUsedSeed(), 12, 45, 0xFFCCCCCC, false);
        g.drawString(this.font, "Center: (" + ctrl.getLastCenterChunkX() + ", " + ctrl.getLastCenterChunkZ() + ")", 12, 56, 0xFFCCCCCC, false);
        g.drawString(this.font, "FE: " + formatFe(ctrl.getEnergyStored()) + " / " + formatFe(ctrl.getMaxEnergyStored()), 12, 68, 0xFFFFDD66, false);
        g.drawString(this.font, "Draw: " + formatFe(dispDraw) + " FE/t | Elapsed: " + ctrl.getLastElapsedMs() + "ms", 12, 80, 0xFFAAAAAA, false);
        g.drawString(this.font, "Progress: " + ctrl.getProgressPercent() + "%", 12, 91, 0xFFDDDDDD, false);
        g.drawString(this.font, "Drive Lock: " + (ctrl.isDriveLocked() ? "LOCKED" : "OPEN"), 12, 146,
                ctrl.isDriveLocked() ? 0xFFFF6666 : 0xFF88CCFF, false);
    }

    private static String formatFe(long fe) {
        if (fe >= 1_000_000_000_000L) return String.format("%.2fT", fe / 1_000_000_000_000.0);
        if (fe >= 1_000_000_000L) return String.format("%.2fG", fe / 1_000_000_000.0);
        if (fe >= 1_000_000L) return String.format("%.2fM", fe / 1_000_000.0);
        if (fe >= 1_000L) return String.format("%.1fK", fe / 1_000.0);
        return String.valueOf(fe);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }
}
