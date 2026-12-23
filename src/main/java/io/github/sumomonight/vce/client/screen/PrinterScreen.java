package io.github.sumomonight.vce.client.screen;

import io.github.sumomonight.vce.block.entity.PrinterBlockEntity;
import io.github.sumomonight.vce.item.JobCardBaseItem;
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
import net.minecraft.world.item.ItemStack;

public class PrinterScreen extends AbstractContainerScreen<PrinterMenu> {

    private EditBox seedBox;
    private EditBox centerXBox;
    private EditBox centerZBox;
    private Button toggleBtn;
    private String errorMessage = "";
    private ItemStack lastRefCard = ItemStack.EMPTY;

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

        ItemStack ref = getRefCard();
        lastRefCard = ref.copy();
        if (!ref.isEmpty()) {
            syncBoxesFromCard(ref);
        }
    }

    private ItemStack getRefCard() {
        ItemStack stack = menu.getSlot(PrinterBlockEntity.REF_SLOT).getItem();
        return (!stack.isEmpty() && stack.getItem() instanceof JobCardBaseItem) ? stack : ItemStack.EMPTY;
    }

    private void syncBoxesFromCard(ItemStack ref) {
        String desiredSeed = JobCardBaseItem.hasSeed(ref) ? String.valueOf(JobCardBaseItem.getSeed(ref)) : "";
        String desiredX = JobCardBaseItem.hasCenter(ref) ? String.valueOf(JobCardBaseItem.getCenterX(ref)) : "";
        String desiredZ = JobCardBaseItem.hasCenter(ref) ? String.valueOf(JobCardBaseItem.getCenterZ(ref)) : "";

        if (!seedBox.getValue().equals(desiredSeed)) {
            seedBox.setValue(desiredSeed);
        }
        if (!centerXBox.getValue().equals(desiredX)) {
            centerXBox.setValue(desiredX);
        }
        if (!centerZBox.getValue().equals(desiredZ)) {
            centerZBox.setValue(desiredZ);
        }
        errorMessage = "";
    }

    private void onApply() {
        ItemStack ref = getRefCard();
        if (!ref.isEmpty()) {
            syncBoxesFromCard(ref);
            return;
        }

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
        ItemStack ref = getRefCard();
        if (!ref.isEmpty()) {
            syncBoxesFromCard(ref);
            return;
        }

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

        ItemStack ref = getRefCard();
        boolean refChanged = !ItemStack.isSameItemSameTags(ref, lastRefCard);
        if (refChanged) {
            lastRefCard = ref.copy();
            if (!ref.isEmpty()) {
                syncBoxesFromCard(ref);
            }
        } else if (!ref.isEmpty() && !seedBox.isFocused() && !centerXBox.isFocused() && !centerZBox.isFocused()) {
            // 参照カードが入っている間は、編集後（フォーカス解除時）に自動でカードの値へ戻す
            syncBoxesFromCard(ref);
        }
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
            int bg;
            if (i == PrinterBlockEntity.INPUT_SLOT) {
                bg = 0xFF1F303B;
            } else if (i >= PrinterBlockEntity.OUTPUT_START && i < PrinterBlockEntity.OUTPUT_START + PrinterBlockEntity.OUTPUT_SLOTS) {
                bg = 0xFF3B2C1F;
            } else if (i == PrinterBlockEntity.REF_SLOT) {
                bg = 0xFF2C1F3B;
            } else {
                bg = 0xFF202224;
            }
            g.fill(sx + 1, sy + 1, sx + 17, sy + 17, bg);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(this.font, "Job-Card Printer", 8, 6, 0xFFE0E0E0, false);
        g.drawString(this.font, "Seed (long / text)", 12, 20, 0xFFCCCCCC, false);
        g.drawString(this.font, "Center Chunk (X / Z)", 12, 50, 0xFFCCCCCC, false);
        g.drawString(this.font, "IN", 151, 17, 0xFF88CCFF, false);
        g.drawString(this.font, "OUT", 197, 11, 0xFFFFBB77, false);
        g.drawString(this.font, "->", 170, 32, 0xFFDDDDDD, false);
        g.drawString(this.font, "REF", 147, 49, 0xFFCC88FF, false);

        PrinterBlockEntity be = menu.blockEntity;
        boolean locked = !getRefCard().isEmpty();
        int infoColor = locked ? 0xFFDDAAFF : 0xFF88FF88;
        String seedInfo = be.isUseSeed() ? ("S:" + be.getSeed()) : "S:Rand";
        String posInfo = be.isUseCenter() ? ("(" + be.getCenterX() + "," + be.getCenterZ() + ")") : "(Rand)";
        seedInfo = truncateToWidth(seedInfo, imageWidth - 175);
        posInfo = truncateToWidth(posInfo, imageWidth - 175);
        g.drawString(this.font, seedInfo, 169, 60, infoColor, false);
        g.drawString(this.font, posInfo, 169, 70, infoColor, false);

        if (!errorMessage.isEmpty()) {
            g.drawString(this.font, errorMessage, 12, 103, 0xFFFF6666, false);
        } else {
            g.drawString(this.font, this.playerInventoryTitle, 38, 103, 0xFFB0B0B0, false);
        }
    }

    private String truncateToWidth(String text, int maxWidth) {
        if (this.font.width(text) <= maxWidth) return text;
        String suffix = "...";
        int target = Math.max(0, maxWidth - this.font.width(suffix));
        return this.font.plainSubstrByWidth(text, target) + suffix;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
        Slot hovered = this.hoveredSlot;
        if (hovered != null && hovered.index == PrinterBlockEntity.REF_SLOT && !hovered.hasItem()) {
            g.renderTooltip(this.font, Component.literal("Ref Card (Job-Card / Shredded)"), mouseX, mouseY);
        }
    }
}
