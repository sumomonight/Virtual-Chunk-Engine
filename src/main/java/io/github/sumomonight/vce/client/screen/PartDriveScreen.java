package io.github.sumomonight.vce.client.screen;

import io.github.sumomonight.vce.menu.PartDriveMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

public class PartDriveScreen extends AbstractContainerScreen<PartDriveMenu> {

    private static final String[] ROW_LABELS = {"CPU", "GPU", "RAM", "STR"};

    public PartDriveScreen(PartDriveMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 180;
        this.imageHeight = 198;
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = this.leftPos;
        int y = this.topPos;

        // 外枠と背景
        g.fill(x, y, x + imageWidth, y + imageHeight, 0xFF2B2B2B);
        g.fill(x + 2, y + 2, x + imageWidth - 2, y + imageHeight - 2, 0xFF3C3F41);

        // 各スロット背景
        boolean locked = this.menu.blockEntity.isLocked();
        int slotBg = locked ? 0xFF4F2B2B : 0xFF202224;
        for (Slot slot : this.menu.slots) {
            int sx = x + slot.x - 1;
            int sy = y + slot.y - 1;
            g.fill(sx, sy, sx + 18, sy + 18, 0xFF141517);
            g.fill(sx + 1, sy + 1, sx + 17, sy + 17, slotBg);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(this.font, this.title, 8, 6, 0xFFE0E0E0, false);
        if (this.menu.blockEntity.isLocked()) {
            g.drawString(this.font, "LOCKED", imageWidth - 46, 6, 0xFFFF6666, false);
        }
        for (int row = 0; row < 4; row++) {
            g.drawString(this.font, ROW_LABELS[row], 7, 26 + row * 20, 0xFFCCCCCC, false);
        }
        g.drawString(this.font, this.playerInventoryTitle, 10, 103, 0xFFB0B0B0, false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }
}
