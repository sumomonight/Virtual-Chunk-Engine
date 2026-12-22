package io.github.sumomonight.vce.block.entity;

import io.github.sumomonight.vce.menu.ControlTerminalMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Control Terminal（C/D/F 位置）。
 * Controller に対して START / STOP（途中停止） / 自動モード切替を送る窓口。
 */
public class ControlTerminalBlockEntity extends BlockEntity implements MenuProvider {

    @Nullable
    private BlockPos controllerPos;

    public ControlTerminalBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.CONTROL_TERMINAL.get(), pos, state);
    }

    public boolean canBindTo(BlockPos ctrlPos) {
        if (controllerPos == null || controllerPos.equals(ctrlPos)) return true;
        if (level == null) return false;
        if (!(level.getBlockEntity(controllerPos) instanceof ControllerBlockEntity other)) return true;
        return !other.isFormed() || !other.isPartOfMultiblock(worldPosition);
    }

    public void bindController(@Nullable BlockPos pos) {
        if ((this.controllerPos == null && pos != null)
                || (this.controllerPos != null && !this.controllerPos.equals(pos))) {
            this.controllerPos = pos;
            sync();
        }
    }

    @Nullable
    public BlockPos getControllerPos() {
        return controllerPos;
    }

    @Nullable
    public ControllerBlockEntity getController() {
        if (level == null || controllerPos == null) return null;
        return level.getBlockEntity(controllerPos) instanceof ControllerBlockEntity c ? c : null;
    }

    public void notifyControllerRemoved() {
        if (level != null && !level.isClientSide) {
            ControllerBlockEntity ctrl = getController();
            if (ctrl != null) {
                ctrl.onComponentChanged();
            }
        }
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.virtual_chunk_engine.control_terminal");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
        return new ControlTerminalMenu(id, inv, this);
    }

    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag);
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (controllerPos != null) {
            tag.putLong("ControllerPos", controllerPos.asLong());
        }
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        controllerPos = tag.contains("ControllerPos") ? BlockPos.of(tag.getLong("ControllerPos")) : null;
    }
}
