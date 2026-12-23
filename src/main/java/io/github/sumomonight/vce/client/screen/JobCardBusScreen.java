package io.github.sumomonight.vce.client.screen;

import io.github.sumomonight.vce.menu.JobCardBusMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

public class JobCardBusScreen extends AbstractContainerScreen<JobCardBusMenu> {

    public JobCardBusScreen(JobCardBusMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 180;
        this.imageHeight = 204;
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = this.leftPos;
        int y = this.topPos;

        g.fill(x, y, x + imageWidth, y + imageHeight, 0xFF2B2B2B);
        g.fill(x + 2, y + 2, x + imageWidth - 2, y + imageHeight - 2, 0xFF3C3F41);

        // 上段/下段の仕切りバー
        g.fill(x + 8, y + 60, x + imageWidth - 8, y + 61, 0xFF666666);

        for (int i = 0; i < this.menu.slots.size(); i++) {
            Slot slot = this.menu.slots.get(i);
            int sx = x + slot.x - 1;
            int sy = y + slot.y - 1;
            g.fill(sx, sy, sx + 18, sy + 18, 0xFF141517);
            int bg = (i < 16) ? 0xFF1F303B : (i < 32 ? 0xFF3B2C1F : 0xFF202224);
            g.fill(sx + 1, sy + 1, sx + 17, sy + 17, bg);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(this.font, "Job-Card Bus", 8, 5, 0xFFE0E0E0, false);
        g.drawString(this.font, "IN (Job-Card)", 19, 13, 0xFF88CCFF, false);
        g.drawString(this.font, "OUT (Shredded)", 19, 63, 0xFFFFBB77, false);
        g.drawString(this.font, this.playerInventoryTitle, 10, 109, 0xFFB0B0B0, false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }
}
