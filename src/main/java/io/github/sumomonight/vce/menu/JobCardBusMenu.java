package io.github.sumomonight.vce.menu;

import io.github.sumomonight.vce.block.entity.JobCardBusBlockEntity;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.SlotItemHandler;
import org.jetbrains.annotations.NotNull;

public class JobCardBusMenu extends AbstractContainerMenu {

    public final JobCardBusBlockEntity blockEntity;
    private static final int TOTAL_BUS_SLOTS = JobCardBusBlockEntity.TOTAL_SLOTS; // 32

    public JobCardBusMenu(int id, Inventory inv, FriendlyByteBuf extraData) {
        this(id, inv, inv.player.level().getBlockEntity(extraData.readBlockPos()));
    }

    public JobCardBusMenu(int id, Inventory inv, BlockEntity entity) {
        super(ModMenuTypes.JOB_CARD_BUS_MENU.get(), id);
        this.blockEntity = (JobCardBusBlockEntity) entity;

        // 上段: 入力 16 スロット (2行 × 8列)
        for (int row = 0; row < 2; row++) {
            for (int col = 0; col < 8; col++) {
                int slotIdx = row * 8 + col;
                addSlot(new SlotItemHandler(blockEntity.getInventory(), slotIdx, 19 + col * 18, 22 + row * 18));
            }
        }

        // 下段: Shredded 出力 16 スロット (2行 × 8列) — プレイヤーからは取り出し専用
        for (int row = 0; row < 2; row++) {
            for (int col = 0; col < 8; col++) {
                int slotIdx = JobCardBusBlockEntity.INPUT_SLOTS + row * 8 + col;
                addSlot(new SlotItemHandler(blockEntity.getInventory(), slotIdx, 19 + col * 18, 72 + row * 18) {
                    @Override
                    public boolean mayPlace(@NotNull ItemStack stack) {
                        return false;
                    }
                });
            }
        }

        // プレイヤーインベントリ
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inv, col + row * 9 + 9, 10 + col * 18, 120 + row * 18));
            }
        }
        // ホットバー
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inv, col, 10 + col * 18, 178));
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = this.slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;

        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();

        if (index < TOTAL_BUS_SLOTS) {
            if (!moveItemStackTo(stack, TOTAL_BUS_SLOTS, this.slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else {
            if (!moveItemStackTo(stack, 0, JobCardBusBlockEntity.INPUT_SLOTS, false)) {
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
