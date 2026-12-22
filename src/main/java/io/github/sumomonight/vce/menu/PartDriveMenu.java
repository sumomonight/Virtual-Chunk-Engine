package io.github.sumomonight.vce.menu;

import io.github.sumomonight.vce.block.entity.PartDriveBlockEntity;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.SlotItemHandler;
import org.jetbrains.annotations.NotNull;

public class PartDriveMenu extends AbstractContainerMenu {

    public final PartDriveBlockEntity blockEntity;
    private static final int DRIVE_SLOTS = PartDriveBlockEntity.TOTAL_SLOTS; // 32

    public PartDriveMenu(int id, Inventory inv, FriendlyByteBuf extraData) {
        this(id, inv, inv.player.level().getBlockEntity(extraData.readBlockPos()));
    }

    public PartDriveMenu(int id, Inventory inv, BlockEntity entity) {
        super(ModMenuTypes.PART_DRIVE_MENU.get(), id);
        this.blockEntity = (PartDriveBlockEntity) entity;

        // 4行(CPU/GPU/RAM/Storage) × 8列
        for (int row = 0; row < 4; row++) {
            for (int col = 0; col < PartDriveBlockEntity.SLOTS_PER_CATEGORY; col++) {
                int slotIdx = row * PartDriveBlockEntity.SLOTS_PER_CATEGORY + col;
                int x = 28 + col * 18;
                int y = 22 + row * 20;
                addSlot(new SlotItemHandler(blockEntity.getInventory(), slotIdx, x, y) {
                    @Override
                    public boolean mayPlace(@NotNull ItemStack stack) {
                        return !blockEntity.isLocked() && super.mayPlace(stack);
                    }

                    @Override
                    public boolean mayPickup(Player playerIn) {
                        return !blockEntity.isLocked() && super.mayPickup(playerIn);
                    }
                });
            }
        }

        // プレイヤーインベントリ
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inv, col + row * 9 + 9, 10 + col * 18, 114 + row * 18));
            }
        }
        // ホットバー
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inv, col, 10 + col * 18, 172));
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (blockEntity.isLocked()) return ItemStack.EMPTY;
        Slot slot = this.slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;

        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();

        if (index < DRIVE_SLOTS) {
            if (!moveItemStackTo(stack, DRIVE_SLOTS, this.slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else {
            if (!moveItemStackTo(stack, 0, DRIVE_SLOTS, false)) {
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
