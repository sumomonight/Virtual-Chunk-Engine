package io.github.sumomonight.vce.client.screen;

import io.github.sumomonight.vce.block.entity.TestSimulatorBlockEntity;
import io.github.sumomonight.vce.menu.TestSimulatorMenu;
import io.github.sumomonight.vce.network.ModMessages;
import io.github.sumomonight.vce.network.SetSimConfigPacket;
import io.github.sumomonight.vce.simulation.SimulationEngine;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

import java.math.BigInteger;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class TestSimulatorScreen extends AbstractContainerScreen<TestSimulatorMenu> {
    private static final String[] LABELS = {"CPU", "GPU", "RAM", "STR"};

    // MEターミナル風グリッド設定 (6列 x 6行 = 36表示)
    private static final int GRID_COLS = 6;
    private static final int GRID_ROWS = 6;
    private static final int SLOT_SIZE = 20;
    private static final int GRID_X_OFFSET = 172;
    private static final int GRID_Y_OFFSET = 64;

    private record BlockEntry(Block block, BigInteger count) {}

    private int scrollRow = 0;

    private EditBox seedBox;
    private EditBox chunkXBox;
    private EditBox chunkZBox;

    public TestSimulatorScreen(TestSimulatorMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 310;
        this.imageHeight = 232;
    }

    private void sendBtn(int id) {
        if (this.minecraft != null && this.minecraft.gameMode != null) {
            this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, id);
        }
    }

    private void sendConfigPacket() {
        TestSimulatorBlockEntity be = this.menu.blockEntity;

        boolean useSeed = false;
        long seed = 0L;
        String seedText = seedBox.getValue().trim();
        if (!seedText.isEmpty()) {
            try {
                seed = Long.parseLong(seedText);
                useSeed = true;
            } catch (NumberFormatException ignored) {
                // 数値以外はランダム扱い
            }
        }

        boolean useCenter = false;
        int cx = 0;
        int cz = 0;
        String xText = chunkXBox.getValue().trim();
        String zText = chunkZBox.getValue().trim();
        if (!xText.isEmpty() && !zText.isEmpty()) {
            try {
                cx = Integer.parseInt(xText);
                cz = Integer.parseInt(zText);
                useCenter = true;
            } catch (NumberFormatException ignored) {
                // 数値以外はランダム扱い
            }
        }

        ModMessages.INSTANCE.sendToServer(
                new SetSimConfigPacket(be.getBlockPos(), useSeed, seed, useCenter, cx, cz)
        );
    }

    @Override
    protected void init() {
        super.init();
        int x = this.leftPos;
        int y = this.topPos;
        TestSimulatorBlockEntity be = this.menu.blockEntity;

        for (int i = 0; i < 4; i++) {
            final int cat = i;
            int rowY = y + 26 + i * 24;
            // Tier - / +
            addRenderableWidget(Button.builder(Component.literal("<"), b -> sendBtn(cat))
                    .bounds(x + 36, rowY, 16, 18).build());
            addRenderableWidget(Button.builder(Component.literal(">"), b -> sendBtn(4 + cat))
                    .bounds(x + 82, rowY, 16, 18).build());
            // Count - / +
            addRenderableWidget(Button.builder(Component.literal("-"), b -> sendBtn(8 + cat))
                    .bounds(x + 104, rowY, 16, 18).build());
            addRenderableWidget(Button.builder(Component.literal("+"), b -> sendBtn(12 + cat))
                    .bounds(x + 140, rowY, 16, 18).build());
        }

        // Seed / Chunk X / Chunk Z 入力欄（空欄でランダム）
        seedBox = new EditBox(this.font, x + 42, y + 128, 114, 14, Component.literal("Seed"));
        seedBox.setMaxLength(20);
        if (be.isUseCustomSeed()) {
            seedBox.setValue(String.valueOf(be.getCustomSeed()));
        }
        seedBox.setHint(Component.literal("Random"));
        addRenderableWidget(seedBox);

        chunkXBox = new EditBox(this.font, x + 42, y + 146, 52, 14, Component.literal("Chunk X"));
        chunkXBox.setMaxLength(9);
        if (be.isUseCustomCenter()) {
            chunkXBox.setValue(String.valueOf(be.getCenterChunkX()));
        }
        chunkXBox.setHint(Component.literal("Rand X"));
        addRenderableWidget(chunkXBox);

        chunkZBox = new EditBox(this.font, x + 104, y + 146, 52, 14, Component.literal("Chunk Z"));
        chunkZBox.setMaxLength(9);
        if (be.isUseCustomCenter()) {
            chunkZBox.setValue(String.valueOf(be.getCenterChunkZ()));
        }
        chunkZBox.setHint(Component.literal("Rand Z"));
        addRenderableWidget(chunkZBox);

        // APPLY ボタン
        addRenderableWidget(Button.builder(Component.literal("APPLY"), b -> sendConfigPacket())
                .bounds(x + 10, y + 166, 146, 16).build());

        // START / CLEAR ボタン（START時にも入力値を自動反映）
        addRenderableWidget(Button.builder(Component.literal("START SIM"), b -> {
            sendConfigPacket();
            sendBtn(16);
        }).bounds(x + 10, y + 186, 86, 20).build());

        addRenderableWidget(Button.builder(Component.literal("CLEAR"), b -> {
            scrollRow = 0;
            sendBtn(17);
        }).bounds(x + 100, y + 186, 56, 20).build());
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // EditBox入力中に E キー等でインベントリが閉じないようにする
        if (this.seedBox.isFocused() || this.chunkXBox.isFocused() || this.chunkZBox.isFocused()) {
            if (keyCode == 256) { // ESC
                return super.keyPressed(keyCode, scanCode, modifiers);
            }
            return this.seedBox.keyPressed(keyCode, scanCode, modifiers)
                    || this.chunkXBox.keyPressed(keyCode, scanCode, modifiers)
                    || this.chunkZBox.keyPressed(keyCode, scanCode, modifiers);
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private List<BlockEntry> getSortedEntries() {
        return this.menu.blockEntity.getStoredCounts().entrySet().stream()
                .sorted(Map.Entry.comparingByValue(Comparator.reverseOrder()))
                .map(e -> new BlockEntry(e.getKey(), e.getValue()))
                .toList();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        int totalRows = (int) Math.ceil(getSortedEntries().size() / (double) GRID_COLS);
        int maxScroll = Math.max(0, totalRows - GRID_ROWS);
        if (maxScroll > 0) {
            scrollRow = Math.max(0, Math.min(maxScroll, scrollRow - (int) Math.signum(delta)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = this.leftPos;
        int y = this.topPos;

        // ベース背景
        g.fill(x, y, x + imageWidth, y + imageHeight, 0xFFC6C6C6);
        g.renderOutline(x, y, imageWidth, imageHeight, 0xFF373737);

        // 左側：操作パネル背景
        g.fill(x + 6, y + 20, x + 162, y + 226, 0xFFAFAFAF);
        g.renderOutline(x + 6, y + 20, 156, 206, 0xFF555555);

        // 右側：MEターミナル表示エリア背景
        int gx = x + GRID_X_OFFSET;
        int gy = y + GRID_Y_OFFSET;
        g.fill(gx - 4, y + 18, gx + GRID_COLS * SLOT_SIZE + 10, y + 226, 0xFF8B8B8B);
        g.renderOutline(gx - 4, y + 18, GRID_COLS * SLOT_SIZE + 14, 208, 0xFF373737);

        // 6x6 のスロット枠を描画
        for (int row = 0; row < GRID_ROWS; row++) {
            for (int col = 0; col < GRID_COLS; col++) {
                int sx = gx + col * SLOT_SIZE;
                int sy = gy + row * SLOT_SIZE;
                g.fill(sx, sy, sx + 18, sy + 18, 0xFF707070);
                g.renderOutline(sx, sy, 18, 18, 0xFF444444);
            }
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        TestSimulatorBlockEntity be = this.menu.blockEntity;
        TestSimulatorBlockEntity.Specs specs = be.calculateSpecs();

        g.drawString(this.font, "VCE ME Test Terminal", 10, 6, 0x404040, false);

        // 左側：各パーツ Tier / 個数
        for (int i = 0; i < 4; i++) {
            int rowY = 31 + i * 24;
            g.drawString(this.font, LABELS[i], 10, rowY, 0x202020, false);
            g.drawString(this.font, "T" + (be.getTierIdx(i) + 1), 58, rowY, 0x006622, false);
            g.drawString(this.font, "x" + be.getCount(i), 124, rowY, 0x444400, false);
        }

        // 入力欄ラベル
        g.drawString(this.font, "Seed", 10, 131, 0x202020, false);
        g.drawString(this.font, "XZ", 10, 149, 0x202020, false);

        // 左下：消費電力
        g.drawString(this.font, "Power: " + specs.totalWatt() + " W", 10, 212, 0x884400, false);

        // 右上：ステータス & ストレージ容量サマリー
        int tx = GRID_X_OFFSET;
        g.drawString(this.font, be.getStatusText(), tx, 22, 0xFFFFFF, false);

        g.pose().pushPose();
        g.pose().translate(tx, 33, 0);
        g.pose().scale(0.8f, 0.8f, 1.0f);
        g.drawString(this.font, "Stored: " + SimulationEngine.formatBigCompact(be.getTotalStored()) + " / " + SimulationEngine.formatBigCompact(specs.storageCap()), 0, 0, 0xDDDDDD, false);
        g.drawString(this.font, "IO: " + formatCompact(specs.storageIo()) + "/t  Fluid: " + SimulationEngine.formatBigCompact(be.getTotalFluidsStored()), 0, 10, 0xAADDFF, false);
        g.drawString(this.font, "Seed: " + be.getLastUsedSeed() + "  C(" + be.getLastCenterChunkX() + "," + be.getLastCenterChunkZ() + ")", 0, 20, 0xFFE699, false);
        g.pose().popPose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g);
        super.render(g, mouseX, mouseY, partialTick);

        // MEグリッドのアイテムアイコン & 数量
        List<BlockEntry> entries = getSortedEntries();
        int startIdx = scrollRow * GRID_COLS;

        for (int i = 0; i < GRID_COLS * GRID_ROWS; i++) {
            int idx = startIdx + i;
            if (idx >= entries.size()) break;

            BlockEntry entry = entries.get(idx);
            int col = i % GRID_COLS;
            int row = i / GRID_COLS;
            int sx = this.leftPos + GRID_X_OFFSET + col * SLOT_SIZE + 1;
            int sy = this.topPos + GRID_Y_OFFSET + row * SLOT_SIZE + 1;

            Item item = entry.block().asItem();
            if (item != Items.AIR) {
                g.renderItem(new ItemStack(item), sx, sy);
            }

            String qty = SimulationEngine.formatBigCompact(entry.count());
            g.pose().pushPose();
            g.pose().translate(sx + 16, sy + 11, 200);
            g.pose().scale(0.6f, 0.6f, 1.0f);
            int textW = this.font.width(qty);
            g.drawString(this.font, qty, -textW, 0, 0xFFFFFF, true);
            g.pose().popPose();
        }

        // ツールチップ
        for (int i = 0; i < GRID_COLS * GRID_ROWS; i++) {
            int idx = startIdx + i;
            if (idx >= entries.size()) break;

            int col = i % GRID_COLS;
            int row = i / GRID_COLS;
            int sx = this.leftPos + GRID_X_OFFSET + col * SLOT_SIZE;
            int sy = this.topPos + GRID_Y_OFFSET + row * SLOT_SIZE;

            if (mouseX >= sx && mouseX < sx + 18 && mouseY >= sy && mouseY < sy + 18) {
                BlockEntry entry = entries.get(idx);
                Component name = entry.block().getName();
                Component countLine = Component.literal(entry.count().toString());
                g.renderTooltip(this.font, List.of(name, countLine), Optional.empty(), mouseX, mouseY);
                return;
            }
        }
        this.renderTooltip(g, mouseX, mouseY);
    }

    private static String formatCompact(long value) {
        if (value >= 1_000_000_000L) return String.format("%.1fB", value / 1_000_000_000.0);
        if (value >= 1_000_000L)     return String.format("%.1fM", value / 1_000_000.0);
        if (value >= 1_000L)         return String.format("%.1fk", value / 1_000.0);
        return String.valueOf(value);
    }
}