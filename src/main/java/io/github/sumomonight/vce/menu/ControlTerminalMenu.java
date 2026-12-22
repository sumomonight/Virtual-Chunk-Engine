package io.github.sumomonight.vce.menu;

import io.github.sumomonight.vce.block.entity.ControlTerminalBlockEntity;
import io.github.sumomonight.vce.block.entity.ControllerBlockEntity;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

public class ControlTerminalMenu extends AbstractContainerMenu {

    public static final int BTN_START = 0;
    public static final int BTN_STOP = 1;
    public static final int BTN_TOGGLE_AUTO = 2;

    public final ControlTerminalBlockEntity blockEntity;

    public ControlTerminalMenu(int id, Inventory inv, FriendlyByteBuf extraData) {
        this(id, inv, inv.player.level().getBlockEntity(extraData.readBlockPos()));
    }

    public ControlTerminalMenu(int id, Inventory inv, BlockEntity entity) {
        super(ModMenuTypes.CONTROL_TERMINAL_MENU.get(), id);
        this.blockEntity = (ControlTerminalBlockEntity) entity;
    }

    @Override
    public boolean clickMenuButton(Player player, int buttonId) {
        if (player.level().isClientSide) return false;
        ControllerBlockEntity ctrl = blockEntity.getController();
        if (ctrl == null) return false;

        switch (buttonId) {
            case BTN_START -> ctrl.startSimulation();
            case BTN_STOP -> ctrl.stopSimulation("STOPPED");
            case BTN_TOGGLE_AUTO -> ctrl.toggleAutoMode();
            default -> {
                return false;
            }
        }
        return true;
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
