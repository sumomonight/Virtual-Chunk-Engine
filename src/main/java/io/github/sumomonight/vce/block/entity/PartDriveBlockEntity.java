package io.github.sumomonight.vce.block.entity;

import io.github.sumomonight.vce.item.CpuPartItem;
import io.github.sumomonight.vce.item.GpuPartItem;
import io.github.sumomonight.vce.item.RamPartItem;
import io.github.sumomonight.vce.item.StoragePartItem;
import io.github.sumomonight.vce.menu.PartDriveMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.Containers;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * パーツドライブ（A位置）。
 * CPU / GPU / RAM / Storage を各 8 枚ずつ（計 32 スロット）格納できる。
 * 異ティア混在可（instanceof 判定）。稼働中は Controller の指示でスロットが完全ロックされる。
 */
public class PartDriveBlockEntity extends BlockEntity implements MenuProvider {

    public static final int SLOTS_PER_CATEGORY = 8;
    public static final int TOTAL_SLOTS = SLOTS_PER_CATEGORY * 4; // 0..7=CPU, 8..15=GPU, 16..23=RAM, 24..31=Storage

    private static final int CAT_CPU = 0;
    private static final int CAT_GPU = 1;
    private static final int CAT_RAM = 2;
    private static final int CAT_STORAGE = 3;

    @Nullable
    private BlockPos controllerPos;
    private boolean locked = false;

    private final ItemStackHandler inventory = new ItemStackHandler(TOTAL_SLOTS) {
        @Override
        public int getSlotLimit(int slot) {
            return 1;
        }

        @Override
        public boolean isItemValid(int slot, @NotNull ItemStack stack) {
            return !locked && matchesCategory(slot / SLOTS_PER_CATEGORY, stack.getItem());
        }

        @Override
        protected void onContentsChanged(int slot) {
            if (level != null && !level.isClientSide && controllerPos != null) {
                if (level.getBlockEntity(controllerPos) instanceof ControllerBlockEntity ctrl) {
                    ctrl.onDriveChanged();
                }
            }
            sync();
        }
    };

    private final IItemHandler lockedAwareHandler = new IItemHandler() {
        @Override
        public int getSlots() {
            return inventory.getSlots();
        }

        @Override
        public @NotNull ItemStack getStackInSlot(int slot) {
            return inventory.getStackInSlot(slot);
        }

        @Override
        public @NotNull ItemStack insertItem(int slot, @NotNull ItemStack stack, boolean simulate) {
            if (isLocked()) return stack;
            return inventory.insertItem(slot, stack, simulate);
        }

        @Override
        public @NotNull ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (isLocked()) return ItemStack.EMPTY;
            return inventory.extractItem(slot, amount, simulate);
        }

        @Override
        public int getSlotLimit(int slot) {
            return inventory.getSlotLimit(slot);
        }

        @Override
        public boolean isItemValid(int slot, @NotNull ItemStack stack) {
            return !isLocked() && inventory.isItemValid(slot, stack);
        }
    };

    private LazyOptional<IItemHandler> itemCap = LazyOptional.empty();

    public PartDriveBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.PART_DRIVE.get(), pos, state);
    }

    public static boolean matchesCategory(int category, Item item) {
        return switch (category) {
            case CAT_CPU -> item instanceof CpuPartItem;
            case CAT_GPU -> item instanceof GpuPartItem;
            case CAT_RAM -> item instanceof RamPartItem;
            case CAT_STORAGE -> item instanceof StoragePartItem;
            default -> false;
        };
    }

    public ItemStackHandler getInventory() {
        return inventory;
    }

    public List<ItemStack> getAllParts() {
        List<ItemStack> list = new ArrayList<>(TOTAL_SLOTS);
        for (int i = 0; i < TOTAL_SLOTS; i++) {
            ItemStack s = inventory.getStackInSlot(i);
            if (!s.isEmpty()) {
                list.add(s);
            }
        }
        return list;
    }

    public boolean isLocked() {
        if (locked) return true;
        if (level != null && controllerPos != null && level.getBlockEntity(controllerPos) instanceof ControllerBlockEntity ctrl) {
            return ctrl.isDriveLocked();
        }
        return false;
    }

    public void setLocked(boolean locked) {
        if (this.locked != locked) {
            this.locked = locked;
            sync();
        }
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

    public void notifyControllerRemoved() {
        if (level != null && !level.isClientSide && controllerPos != null) {
            if (level.getBlockEntity(controllerPos) instanceof ControllerBlockEntity ctrl) {
                ctrl.onComponentChanged();
            }
        }
    }

    public void dropContents() {
        if (level == null || level.isClientSide) return;
        for (int i = 0; i < TOTAL_SLOTS; i++) {
            ItemStack stack = inventory.getStackInSlot(i);
            if (!stack.isEmpty()) {
                Containers.dropItemStack(level, worldPosition.getX(), worldPosition.getY(), worldPosition.getZ(), stack);
            }
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        itemCap = LazyOptional.of(() -> lockedAwareHandler);
    }

    @Override
    public void invalidateCaps() {
        super.invalidateCaps();
        itemCap.invalidate();
    }

    @Override
    public @NotNull <T> LazyOptional<T> getCapability(@NotNull Capability<T> cap, @Nullable Direction side) {
        if (cap == ForgeCapabilities.ITEM_HANDLER) {
            return itemCap.cast();
        }
        return super.getCapability(cap, side);
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.virtual_chunk_engine.part_drive");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
        return new PartDriveMenu(id, inv, this);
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
    protected void saveAdditional(@NotNull CompoundTag tag) {
        super.saveAdditional(tag);
        tag.put("Inventory", inventory.serializeNBT());
        tag.putBoolean("Locked", locked);
        if (controllerPos != null) {
            tag.putLong("ControllerPos", controllerPos.asLong());
        }
    }

    @Override
    public void load(@NotNull CompoundTag tag) {
        super.load(tag);
        if (tag.contains("Inventory")) {
            inventory.deserializeNBT(tag.getCompound("Inventory"));
        }
        locked = tag.getBoolean("Locked");
        controllerPos = tag.contains("ControllerPos") ? BlockPos.of(tag.getLong("ControllerPos")) : null;
    }
}
