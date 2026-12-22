package io.github.sumomonight.vce.client.screen;

import io.github.sumomonight.vce.block.entity.ControllerBlockEntity;
import io.github.sumomonight.vce.menu.ItemTerminalMenu;
import io.github.sumomonight.vce.simulation.SimulationEngine;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;
import net.minecraftforge.registries.ForgeRegistries;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Item Terminal — 表示専用（取り出し不可） */
public class ItemTerminalScreen extends AbstractContainerScreen<ItemTerminalMenu> {

    private static final int COLS = 8;
    private static final int ROWS = 6;
    private static final int SLOT_SIZE = 18;
    private static final int GRID_X = 21;
    private static final int GRID_Y = 44;

    private record Entry(boolean isFluid, Block block, Fluid fluid, BigInteger amount) {}

    private int scrollRow = 0;

    public ItemTerminalScreen(ItemTerminalMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 186;
        this.imageHeight = 202;
    }

    private List<Entry> collectEntries(ControllerBlockEntity ctrl) {
        List<Entry> list = new ArrayList<>();
        ctrl.getStoredBlocks().entrySet().stream()
                .filter(e -> e.getValue().signum() > 0)
                .sorted(Comparator.<Map.Entry<Block, BigInteger>, BigInteger>comparing(Map.Entry::getValue).reversed())
                .forEach(e -> list.add(new Entry(false, e.getKey(), null, e.getValue())));
        ctrl.getStoredFluids().entrySet().stream()
                .filter(e -> e.getValue().signum() > 0)
                .sorted(Comparator.<Map.Entry<Fluid, BigInteger>, BigInteger>comparing(Map.Entry::getValue).reversed())
                .forEach(e -> list.add(new Entry(true, null, e.getKey(), e.getValue())));
        return list;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        ControllerBlockEntity ctrl = menu.blockEntity.getController();
        if (ctrl != null) {
            int total = collectEntries(ctrl).size();
            int maxRows = Math.max(0, (total + COLS - 1) / COLS - ROWS);
            if (delta < 0) scrollRow = Math.min(maxRows, scrollRow + 1);
            else if (delta > 0) scrollRow = Math.max(0, scrollRow - 1);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;

        g.fill(x, y, x + imageWidth, y + imageHeight, 0xFF2B2B2B);
        g.fill(x + 2, y + 2, x + imageWidth - 2, y + imageHeight - 2, 0xFF3C3F41);

        // グリッド枠（他BlockEntityScreenと同じ 18x18 外枠 + 16x16 内側）
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                int sx = x + GRID_X + c * SLOT_SIZE;
                int sy = y + GRID_Y + r * SLOT_SIZE;
                g.fill(sx, sy, sx + 18, sy + 18, 0xFF141517);
                g.fill(sx + 1, sy + 1, sx + 17, sy + 17, 0xFF202224);
            }
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(this.font, "Item Terminal (Read-Only)", 8, 6, 0xFFE0E0E0, false);

        ControllerBlockEntity ctrl = menu.blockEntity.getController();
        if (ctrl == null || !ctrl.isFormed()) {
            g.drawString(this.font, "UNFORMED MULTIBLOCK", 12, 22, 0xFFFF6666, false);
            return;
        }

        g.drawString(this.font, "Items: " + SimulationEngine.formatBigCompact(ctrl.getTotalStoredBlocks())
                + " | Fluids: " + SimulationEngine.formatBigCompact(ctrl.getTotalStoredFluids()) + "B", 12, 18, 0xFFCCCCCC, false);
        g.drawString(this.font, "Cap: " + SimulationEngine.formatBigCompact(ctrl.totalStoredUnits())
                + " / " + SimulationEngine.formatBigCompact(ctrl.getCachedStorageCap()), 12, 29, 0xFFAAAAAA, false);

        List<Entry> entries = collectEntries(ctrl);
        int start = scrollRow * COLS;
        Entry hovered = null;

        for (int i = 0; i < ROWS * COLS; i++) {
            int idx = start + i;
            if (idx >= entries.size()) break;
            Entry e = entries.get(idx);
            int c = i % COLS;
            int r = i / COLS;
            int sx = GRID_X + c * SLOT_SIZE + 1;
            int sy = GRID_Y + r * SLOT_SIZE + 1;

            int mx = mouseX - leftPos;
            int my = mouseY - topPos;
            if (mx >= sx && mx < sx + 16 && my >= sy && my < sy + 16) {
                g.fill(sx, sy, sx + 16, sy + 16, 0xFF3A3E44);
                hovered = e;
            }

            if (!e.isFluid()) {
                Item item = e.block().asItem();
                if (item != Items.AIR) {
                    g.renderItem(new ItemStack(item), sx, sy);
                }
            } else {
                Item bucket = e.fluid().getBucket();
                if (bucket != Items.AIR) {
                    g.renderItem(new ItemStack(bucket), sx, sy);
                } else {
                    g.fill(sx, sy, sx + 16, sy + 16, 0xFF3377CC);
                }
            }

            // 件数ミニラベル（液体は 1ソース = 1B = 1000mB）
            String label = e.isFluid()
                    ? SimulationEngine.formatBigCompact(e.amount()) + "B"
                    : SimulationEngine.formatBigCompact(e.amount());
            g.pose().pushPose();
            g.pose().translate(sx + 16, sy + 10, 200);
            g.pose().scale(0.55f, 0.55f, 1.0f);
            g.drawString(this.font, label, -this.font.width(label), 0, 0xFFFFFFFF, true);
            g.pose().popPose();
        }

        if (hovered != null) {
            List<Component> tip = new ArrayList<>();
            if (!hovered.isFluid()) {
                tip.add(hovered.block().getName());
                tip.add(Component.literal("Count: " + hovered.amount()));
            } else {
                ResourceLocation key = ForgeRegistries.FLUIDS.getKey(hovered.fluid());
                tip.add(Component.literal(key != null ? key.toString() : "Fluid"));
                BigInteger mb = hovered.amount().multiply(BigInteger.valueOf(ControllerBlockEntity.MB_PER_SOURCE));
                tip.add(Component.literal(hovered.amount() + " B (" + mb + " mB)"));
            }
            g.renderTooltip(this.font, tip, Optional.empty(), mouseX - leftPos, mouseY - topPos);
        }

        g.drawString(this.font, "Scroll to browse (" + (scrollRow + 1) + ")", 21, 166, 0xFFAAAAAA, false);
        g.drawString(this.font, "Status: " + ctrl.getStatusText(), 21, 179, 0xFFCCCCCC, false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        super.render(g, mouseX, mouseY, partialTick);
    }
}
