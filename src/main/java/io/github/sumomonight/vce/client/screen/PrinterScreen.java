package io.github.sumomonight.vce.client.screen;

import io.github.sumomonight.vce.block.entity.PrinterBlockEntity;
import io.github.sumomonight.vce.menu.PrinterMenu;
import io.github.sumomonight.vce.network.ModMessages;
import io.github.sumomonight.vce.network.SetPrinterConfigPacket;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

public class PrinterScreen extends AbstractContainerScreen<PrinterMenu> {

    private EditBox seedBox;
    private EditBox centerXBox;
    private EditBox centerZBox;
    private Button toggleBtn;
    private String errorMessage = "";

    public PrinterScreen(PrinterMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 238;
        this.imageHeight = 198;
    }

    @Override
    protected void init() {
        super.init();
        int x = leftPos;
        int y = topPos;
        PrinterBlockEntity be = menu.blockEntity;

        seedBox = new EditBox(this.font, x + 12, y + 30, 120, 16, Component.literal("Seed"));
        seedBox.setMaxLength(32);
        if (be.isUseSeed()) {
            seedBox.setValue(String.valueOf(be.getSeed()));
        }
        seedBox.setHint(Component.literal("Random if empty"));
        addRenderableWidget(seedBox);

        centerXBox = new EditBox(this.font, x + 12, y + 60, 57, 16, Component.literal("X"));
        centerXBox.setMaxLength(16);
        centerZBox = new EditBox(this.font, x + 75, y + 60, 57, 16, Component.literal("Z"));
        centerZBox.setMaxLength(16);
        if (be.isUseCenter()) {
            centerXBox.setValue(String.valueOf(be.getCenterX()));
            centerZBox.setValue(String.valueOf(be.getCenterZ()));
        }
        centerXBox.setHint(Component.literal("X"));
        centerZBox.setHint(Component.literal("Z"));
        addRenderableWidget(centerXBox);
        addRenderableWidget(centerZBox);

        addRenderableWidget(Button.builder(Component.literal("APPLY"), b -> onApply())
                .bounds(x + 12, y + 82, 57, 18).build());
        addRenderableWidget(Button.builder(Component.literal("CLEAR"), b -> onClear())
                .bounds(x + 75, y + 82, 57, 18).build());

        toggleBtn = addRenderableWidget(Button.builder(Component.literal("ON"), b -> {
            if (this.minecraft != null && this.minecraft.gameMode != null) {
                this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, PrinterMenu.BTN_TOGGLE_ENABLED);
            }
        }).bounds(x + 146, y + 82, 78, 18).build());
    }

    private void onApply() {
        String seedText = seedBox.getValue().trim();
        String xText = centerXBox.getValue().trim();
        String zText = centerZBox.getValue().trim();

        boolean useSeed = !seedText.isEmpty();
        long seed = 0L;
        if (useSeed) {
            try {
                seed = Long.parseLong(seedText);
            } catch (NumberFormatException e) {
                seed = seedText.hashCode();
            }
        }

        boolean hasX = !xText.isEmpty();
        boolean hasZ = !zText.isEmpty();
        if (hasX != hasZ) {
            errorMessage = "Enter both X & Z";
            return;
        }

        boolean useCenter = hasX;
        int cx = 0;
        int cz = 0;
        if (useCenter) {
            try {
                cx = Integer.parseInt(xText);
                cz = Integer.parseInt(zText);
            } catch (NumberFormatException e) {
                errorMessage = "X/Z must be int";
                return;
            }
        }

        errorMessage = "";
        ModMessages.sendToServer(new SetPrinterConfigPacket(
                menu.blockEntity.getBlockPos(), useSeed, seed, useCenter, cx, cz));
    }

    private void onClear() {
        seedBox.setValue("");
        centerXBox.setValue("");
        centerZBox.setValue("");
        errorMessage = "";
        ModMessages.sendToServer(new SetPrinterConfigPacket(
                menu.blockEntity.getBlockPos(), false, 0L, false, 0, 0));
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        boolean on = menu.blockEntity.isEnabled();
        toggleBtn.setMessage(Component.literal(on ? "STATUS: ON" : "STATUS: OFF"));
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (seedBox.isFocused() || centerXBox.isFocused() || centerZBox.isFocused()) {
            if (keyCode == 256) { // ESC
                return super.keyPressed(keyCode, scanCode, modifiers);
            }
            if (seedBox.keyPressed(keyCode, scanCode, modifiers)
                    || centerXBox.keyPressed(keyCode, scanCode, modifiers)
                    || centerZBox.keyPressed(keyCode, scanCode, modifiers)) {
                return true;
            }
            if (this.minecraft != null && this.minecraft.options.keyInventory.matches(keyCode, scanCode)) {
                return true; // 'E' 入力で GUI が閉じるのを防止
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;

        g.fill(x, y, x + imageWidth, y + imageHeight, 0xFF2B2B2B);
        g.fill(x + 2, y + 2, x + imageWidth - 2, y + imageHeight - 2, 0xFF3C3F41);

        // スロット背景
        for (int i = 0; i < this.menu.slots.size(); i++) {
            Slot slot = this.menu.slots.get(i);
            int sx = x + slot.x - 1;
            int sy = y + slot.y - 1;
            g.fill(sx, sy, sx + 18, sy + 18, 0xFF141517);
            int bg = (i == 0) ? 0xFF1F303B : (i < 5 ? 0xFF3B2C1F : 0xFF202224);
            g.fill(sx + 1, sy + 1, sx + 17, sy + 17, bg);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(this.font, "JobCard Printer", 8, 6, 0xFFE0E0E0, false);
        g.drawString(this.font, "Seed (long / text)", 12, 20, 0xFFCCCCCC, false);
        g.drawString(this.font, "Center Chunk (X / Z)", 12, 50, 0xFFCCCCCC, false);
        g.drawString(this.font, "IN", 151, 24, 0xFF88CCFF, false);
        g.drawString(this.font, "OUT", 197, 15, 0xFFFFBB77, false);
        g.drawString(this.font, "->", 170, 39, 0xFFDDDDDD, false);

        PrinterBlockEntity be = menu.blockEntity;
        String seedInfo = be.isUseSeed() ? ("S:" + be.getSeed()) : "S:Rand";
        String posInfo = be.isUseCenter() ? ("(" + be.getCenterX() + "," + be.getCenterZ() + ")") : "(Rand)";
        g.drawString(this.font, seedInfo, 146, 56, 0xFF88FF88, false);
        g.drawString(this.font, posInfo, 146, 66, 0xFF88FF88, false);

        if (!errorMessage.isEmpty()) {
            g.drawString(this.font, errorMessage, 12, 103, 0xFFFF6666, false);
        } else {
            g.drawString(this.font, this.playerInventoryTitle, 38, 103, 0xFFB0B0B0, false);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }
}
