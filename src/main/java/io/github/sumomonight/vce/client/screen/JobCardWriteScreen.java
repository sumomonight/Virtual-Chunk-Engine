package io.github.sumomonight.vce.client.screen;

import io.github.sumomonight.vce.item.JobCardBaseItem;
import io.github.sumomonight.vce.network.ModMessages;
import io.github.sumomonight.vce.network.WriteJobCardPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

public class JobCardWriteScreen extends Screen {

    private final InteractionHand hand;
    private EditBox seedBox;
    private EditBox centerXBox;
    private EditBox centerZBox;
    private String errorMessage = "";

    public JobCardWriteScreen(InteractionHand hand) {
        super(Component.literal("Job-Card Writer"));
        this.hand = hand;
    }

    @Override
    protected void init() {
        super.init();

        int panelW = 200;
        int panelH = 148;
        int left = (this.width - panelW) / 2;
        int top = (this.height - panelH) / 2;

        // 現在のカードに入っている値を初期値として読み込む
        ItemStack stack = Minecraft.getInstance().player != null
                ? Minecraft.getInstance().player.getItemInHand(hand)
                : ItemStack.EMPTY;

        this.seedBox = new EditBox(this.font, left + 16, top + 34, 168, 18, Component.literal("Seed"));
        this.seedBox.setMaxLength(32);
        if (JobCardBaseItem.hasSeed(stack)) {
            this.seedBox.setValue(String.valueOf(JobCardBaseItem.getSeed(stack)));
        }
        this.seedBox.setHint(Component.literal("Random if empty"));
        this.addRenderableWidget(this.seedBox);

        this.centerXBox = new EditBox(this.font, left + 16, top + 72, 80, 18, Component.literal("Center X"));
        this.centerXBox.setMaxLength(16);
        this.centerZBox = new EditBox(this.font, left + 104, top + 72, 80, 18, Component.literal("Center Z"));
        this.centerZBox.setMaxLength(16);
        if (JobCardBaseItem.hasCenter(stack)) {
            this.centerXBox.setValue(String.valueOf(JobCardBaseItem.getCenterX(stack)));
            this.centerZBox.setValue(String.valueOf(JobCardBaseItem.getCenterZ(stack)));
        }
        this.centerXBox.setHint(Component.literal("X"));
        this.centerZBox.setHint(Component.literal("Z"));
        this.addRenderableWidget(this.centerXBox);
        this.addRenderableWidget(this.centerZBox);

        // APPLY（保存して閉じる）
        this.addRenderableWidget(Button.builder(Component.literal("APPLY"), btn -> onApply())
                .bounds(left + 16, top + 104, 80, 20)
                .build());

        // CLEAR（入力欄を全消去＝ランダム状態）
        this.addRenderableWidget(Button.builder(Component.literal("CLEAR"), btn -> {
            this.seedBox.setValue("");
            this.centerXBox.setValue("");
            this.centerZBox.setValue("");
            this.errorMessage = "";
        }).bounds(left + 104, top + 104, 80, 20).build());
    }

    private void onApply() {
        String seedText = this.seedBox.getValue().trim();
        String xText = this.centerXBox.getValue().trim();
        String zText = this.centerZBox.getValue().trim();

        boolean useSeed = !seedText.isEmpty();
        long seed = 0L;
        if (useSeed) {
            try {
                seed = Long.parseLong(seedText);
            } catch (NumberFormatException e) {
                // 文字列シードも Java の String.hashCode() で long 化
                seed = seedText.hashCode();
            }
        }

        boolean hasX = !xText.isEmpty();
        boolean hasZ = !zText.isEmpty();
        if (hasX != hasZ) {
            this.errorMessage = "Enter both X and Z, or leave both empty.";
            return;
        }

        boolean useCenter = hasX;
        int centerX = 0;
        int centerZ = 0;
        if (useCenter) {
            try {
                centerX = Integer.parseInt(xText);
                centerZ = Integer.parseInt(zText);
            } catch (NumberFormatException e) {
                this.errorMessage = "X and Z must be integers.";
                return;
            }
        }

        ModMessages.sendToServer(new WriteJobCardPacket(this.hand, useSeed, seed, useCenter, centerX, centerZ));
        this.onClose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g);

        int panelW = 200;
        int panelH = 148;
        int left = (this.width - panelW) / 2;
        int top = (this.height - panelH) / 2;

        // パネル背景・枠線
        g.fill(left, top, left + panelW, top + panelH, 0xE0181818);
        g.renderOutline(left, top, panelW, panelH, 0xFF555555);

        // タイトル・ラベル
        g.drawCenteredString(this.font, this.title, left + panelW / 2, top + 8, 0xFFFFFF);
        g.drawString(this.font, "Seed (long / text)", left + 16, top + 23, 0xAAAAAA, false);
        g.drawString(this.font, "Center Chunk (X / Z)", left + 16, top + 61, 0xAAAAAA, false);

        if (!this.errorMessage.isEmpty()) {
            g.drawCenteredString(this.font, this.errorMessage, left + panelW / 2, top + 131, 0xFF5555);
        }

        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}