package io.github.sumomonight.vce.menu;

import io.github.sumomonight.vce.block.entity.PrinterBlockEntity;
import io.github.sumomonight.vce.item.JobCardBaseItem;
import io.github.sumomonight.vce.item.JobCardItem;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.SlotItemHandler;
import org.jetbrains.annotations.NotNull;

public class PrinterMenu extends AbstractContainerMenu {

    public static final int BTN_TOGGLE_ENABLED = 0;

    public final PrinterBlockEntity blockEntity;
    private static final int TOTAL_PRINTER_SLOTS = PrinterBlockEntity.TOTAL_SLOTS; // 6

    public PrinterMenu(int id, Inventory inv, FriendlyByteBuf extraData) {
        this(id, inv, inv.player.level().getBlockEntity(extraData.readBlockPos()));
    }

    public PrinterMenu(int id, Inventory inv, BlockEntity entity) {
        super(ModMenuTypes.PRINTER_MENU.get(), id);
        this.blockEntity = (PrinterBlockEntity) entity;

        // 入力 1 スロット
        addSlot(new SlotItemHandler(blockEntity.getInventory(), PrinterBlockEntity.INPUT_SLOT, 148, 28));

        // 出力 4 スロット (2x2) — プレイヤーからは取り出し専用
        for (int row = 0; row < 2; row++) {
            for (int col = 0; col < 2; col++) {
                int slotIdx = PrinterBlockEntity.OUTPUT_START + row * 2 + col;
                addSlot(new SlotItemHandler(blockEntity.getInventory(), slotIdx, 188 + col * 18, 22 + row * 18) {
                    @Override
                    public boolean mayPlace(@NotNull ItemStack stack) {
                        return false;
                    }
                });
            }
        }

        // 参照カード 1 スロット（JobCard / Shredded JobCard）
        addSlot(new SlotItemHandler(blockEntity.getInventory(), PrinterBlockEntity.REF_SLOT, 148, 60) {
            @Override
            public boolean mayPlace(@NotNull ItemStack stack) {
                return stack.getItem() instanceof JobCardBaseItem;
            }

            @Override
            public int getMaxStackSize() {
                return 1;
            }

            @Override
            public int getMaxStackSize(@NotNull ItemStack stack) {
                return 1;
            }
        });

        // プレイヤーインベントリ
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inv, col + row * 9 + 9, 38 + col * 18, 114 + row * 18));
            }
        }
        // ホットバー
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inv, col, 38 + col * 18, 172));
        }
    }

    @Override
    public boolean clickMenuButton(Player player, int buttonId) {
        if (player.level().isClientSide) return false;
        if (buttonId == BTN_TOGGLE_ENABLED) {
            blockEntity.toggleEnabled();
            return true;
        }
        return false;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = this.slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;

        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();

        if (index < TOTAL_PRINTER_SLOTS) {
            if (!moveItemStackTo(stack, TOTAL_PRINTER_SLOTS, this.slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else {
            if (stack.getItem() instanceof JobCardItem) {
                if (!moveItemStackTo(stack, PrinterBlockEntity.INPUT_SLOT, PrinterBlockEntity.INPUT_SLOT + 1, false)) {
                    return ItemStack.EMPTY;
                }
            } else if (stack.getItem() instanceof JobCardBaseItem) {
                if (!moveItemStackTo(stack, PrinterBlockEntity.REF_SLOT, PrinterBlockEntity.REF_SLOT + 1, false)) {
                    return ItemStack.EMPTY;
                }
            } else {
                return ItemStack.EMPTY;
            }
        }

        if (stack.isEmpty()) {
            slot.set(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return copy;
    }

    @Override
    public boolean stillValid(Player player) {
        return !blockEntity.isRemoved()
                && player.distanceToSqr(
                blockEntity.getBlockPos().getX() + 0.5,
                blockEntity.getBlockPos().getY() + 0.5,
                blockEntity.getBlockPos().getZ() + 0.5) <= 64.0;
    }
}
