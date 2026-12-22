package io.github.sumomonight.vce.menu;

import io.github.sumomonight.vce.block.entity.ItemTerminalBlockEntity;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

/** 表示専用・取り出し不可 */
public class ItemTerminalMenu extends AbstractContainerMenu {

    public final ItemTerminalBlockEntity blockEntity;

    public ItemTerminalMenu(int id, Inventory inv, FriendlyByteBuf extraData) {
        this(id, inv, inv.player.level().getBlockEntity(extraData.readBlockPos()));
    }

    public ItemTerminalMenu(int id, Inventory inv, BlockEntity entity) {
        super(ModMenuTypes.ITEM_TERMINAL_MENU.get(), id);
        this.blockEntity = (ItemTerminalBlockEntity) entity;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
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
