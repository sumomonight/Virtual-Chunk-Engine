package io.github.sumomonight.vce.menu;

import io.github.sumomonight.vce.block.entity.TestSimulatorBlockEntity;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

public class TestSimulatorMenu extends AbstractContainerMenu {
    public final TestSimulatorBlockEntity blockEntity;

    public TestSimulatorMenu(int id, Inventory inv, FriendlyByteBuf extraData) {
        this(id, inv, inv.player.level().getBlockEntity(extraData.readBlockPos()));
    }

    public TestSimulatorMenu(int id, Inventory inv, BlockEntity entity) {
        super(ModMenuTypes.TEST_SIMULATOR_MENU.get(), id);
        this.blockEntity = (TestSimulatorBlockEntity) entity;
    }

    @Override
    public boolean clickMenuButton(Player player, int buttonId) {
        if (player.level().isClientSide) return false;
        // 0..3: Tier- | 4..7: Tier+ | 8..11: Count- | 12..15: Count+ | 16: START | 17: CLEAR
        if (buttonId >= 0 && buttonId < 4) {
            blockEntity.adjustTier(buttonId, -1);
        } else if (buttonId >= 4 && buttonId < 8) {
            blockEntity.adjustTier(buttonId - 4, 1);
        } else if (buttonId >= 8 && buttonId < 12) {
            blockEntity.adjustCount(buttonId - 8, -1);
        } else if (buttonId >= 12 && buttonId < 16) {
            blockEntity.adjustCount(buttonId - 12, 1);
        } else if (buttonId == 16) {
            blockEntity.startSimulation();
        } else if (buttonId == 17) {
            blockEntity.clearStorage();
        }
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }
}