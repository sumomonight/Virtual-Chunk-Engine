package io.github.sumomonight.vce.block.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;

/**
 * Export Bus（F/D/C 位置）。
 * 取り出し専用で、アイテムは最大 Integer.MAX_VALUE、液体は 1000mB 区切り（最大 2,147,483,000 mB）で搬出する。
 * 隣接する外部コンテナ（IItemHandler / IFluidHandler）への自動押し出しにも対応（右クリックで ON/OFF 可）。
 */
public class ExportBusBlockEntity extends BlockEntity implements VceTickable {

    private static final BigInteger INT_MAX_BIG = BigInteger.valueOf(Integer.MAX_VALUE);
    private static final BigInteger MAX_FLUID_SOURCES_BIG = BigInteger.valueOf(ControllerBlockEntity.MAX_EXPORT_FLUID_SOURCES);

    @Nullable
    private BlockPos controllerPos;
    private boolean autoPush = true;
    private transient long lastTickGameTime = Long.MIN_VALUE;

    private final IItemHandler exportItemHandler = new IItemHandler() {
        @Override
        public int getSlots() {
            ControllerBlockEntity ctrl = getController();
            return ctrl != null ? Math.max(1, ctrl.getStoredBlockList().size()) : 0;
        }

        @Override
        public @NotNull ItemStack getStackInSlot(int slot) {
            ControllerBlockEntity ctrl = getController();
            if (ctrl == null) return ItemStack.EMPTY;
            List<Map.Entry<Block, BigInteger>> entries = ctrl.getStoredBlockList();
            if (slot < 0 || slot >= entries.size()) return ItemStack.EMPTY;
            Map.Entry<Block, BigInteger> e = entries.get(slot);
            Item item = e.getKey().asItem();
            if (item == Items.AIR) return ItemStack.EMPTY;
            int count = e.getValue().min(INT_MAX_BIG).intValue();
            return count > 0 ? new ItemStack(item, count) : ItemStack.EMPTY;
        }

        @Override
        public @NotNull ItemStack insertItem(int slot, @NotNull ItemStack stack, boolean simulate) {
            return stack; // 取り出し専用
        }

        @Override
        public @NotNull ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (amount <= 0) return ItemStack.EMPTY;
            ControllerBlockEntity ctrl = getController();
            if (ctrl == null) return ItemStack.EMPTY;
            List<Map.Entry<Block, BigInteger>> entries = ctrl.getStoredBlockList();
            if (slot < 0 || slot >= entries.size()) return ItemStack.EMPTY;
            Block block = entries.get(slot).getKey();
            return ctrl.extractBlock(block, amount, simulate);
        }

        @Override
        public int getSlotLimit(int slot) {
            return Integer.MAX_VALUE;
        }

        @Override
        public boolean isItemValid(int slot, @NotNull ItemStack stack) {
            return false;
        }
    };

    private final IFluidHandler exportFluidHandler = new IFluidHandler() {
        @Override
        public int getTanks() {
            ControllerBlockEntity ctrl = getController();
            return ctrl != null ? Math.max(1, ctrl.getStoredFluidList().size()) : 0;
        }

        @Override
        public @NotNull FluidStack getFluidInTank(int tank) {
            ControllerBlockEntity ctrl = getController();
            if (ctrl == null) return FluidStack.EMPTY;
            List<Map.Entry<Fluid, BigInteger>> entries = ctrl.getStoredFluidList();
            if (tank < 0 || tank >= entries.size()) return FluidStack.EMPTY;
            Map.Entry<Fluid, BigInteger> e = entries.get(tank);
            int sources = e.getValue().min(MAX_FLUID_SOURCES_BIG).intValue();
            return sources > 0 ? new FluidStack(e.getKey(), sources * ControllerBlockEntity.MB_PER_SOURCE) : FluidStack.EMPTY;
        }

        @Override
        public int getTankCapacity(int tank) {
            return ControllerBlockEntity.MAX_EXPORT_FLUID_SOURCES * ControllerBlockEntity.MB_PER_SOURCE;
        }

        @Override
        public boolean isFluidValid(int tank, @NotNull FluidStack stack) {
            return false;
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            return 0; // 取り出し専用
        }

        @Override
        public @NotNull FluidStack drain(FluidStack resource, FluidAction action) {
            if (resource.isEmpty()) return FluidStack.EMPTY;
            ControllerBlockEntity ctrl = getController();
            if (ctrl == null) return FluidStack.EMPTY;
            return ctrl.extractFluid(resource.getFluid(), resource.getAmount(), action.simulate());
        }

        @Override
        public @NotNull FluidStack drain(int maxDrain, FluidAction action) {
            if (maxDrain < ControllerBlockEntity.MB_PER_SOURCE) return FluidStack.EMPTY;
            ControllerBlockEntity ctrl = getController();
            if (ctrl == null) return FluidStack.EMPTY;
            List<Map.Entry<Fluid, BigInteger>> entries = ctrl.getStoredFluidList();
            if (entries.isEmpty()) return FluidStack.EMPTY;
            return ctrl.extractFluid(entries.get(0).getKey(), maxDrain, action.simulate());
        }
    };

    private LazyOptional<IItemHandler> itemCap = LazyOptional.empty();
    private LazyOptional<IFluidHandler> fluidCap = LazyOptional.empty();

    public ExportBusBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.EXPORT_BUS.get(), pos, state);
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
            setChanged();
        }
    }

    @Nullable
    public BlockPos getControllerPos() {
        return controllerPos;
    }

    @Nullable
    public ControllerBlockEntity getController() {
        if (level == null || controllerPos == null) return null;
        return level.getBlockEntity(controllerPos) instanceof ControllerBlockEntity c && c.isFormed() ? c : null;
    }

    public boolean isAutoPush() {
        return autoPush;
    }

    public boolean toggleAutoPush() {
        autoPush = !autoPush;
        setChanged();
        return autoPush;
    }

    public void notifyControllerRemoved() {
        if (level != null && !level.isClientSide && controllerPos != null) {
            if (level.getBlockEntity(controllerPos) instanceof ControllerBlockEntity ctrl) {
                ctrl.onComponentChanged();
            }
        }
    }

    @Override
    public void vceServerTick(ServerLevel serverLevel) {
        tick(serverLevel, worldPosition, getBlockState(), this);
    }

    public static void tick(Level level, BlockPos pos, BlockState state, ExportBusBlockEntity be) {
        if (level.isClientSide) return;
        // BlockEntity加速系mod（TIAB / ProjectE / Torcherino 等）対策: 1 gameTick に 1 回のみ実行
        long gameTime = level.getGameTime();
        if (be.lastTickGameTime == gameTime) return;
        be.lastTickGameTime = gameTime;
        if (!be.autoPush) return;
        ControllerBlockEntity ctrl = be.getController();
        if (ctrl == null) return;
        if (!ctrl.hasStoredOutput()) return;

        for (Direction dir : Direction.values()) {
            BlockPos neighborPos = pos.relative(dir);
            BlockEntity neighbor = level.getBlockEntity(neighborPos);
            if (neighbor == null || ctrl.isPartOfMultiblock(neighborPos)) continue;

            // アイテム押し出し（最大 Integer.MAX_VALUE）
            if (!ctrl.getStoredBlockList().isEmpty()) {
                neighbor.getCapability(ForgeCapabilities.ITEM_HANDLER, dir.getOpposite()).ifPresent(handler -> {
                    be.pushItemsTo(ctrl, handler);
                });
            }

            // 液体押し出し（1000mB 区切りで最大 2,147,483,000 mB）
            if (!ctrl.getStoredFluidList().isEmpty()) {
                neighbor.getCapability(ForgeCapabilities.FLUID_HANDLER, dir.getOpposite()).ifPresent(handler -> {
                    be.pushFluidsTo(ctrl, handler);
                });
            }
        }
    }

    private void pushItemsTo(ControllerBlockEntity ctrl, IItemHandler target) {
        List<Map.Entry<Block, BigInteger>> entries = ctrl.getStoredBlockList();
        for (Map.Entry<Block, BigInteger> e : entries) {
            Block block = e.getKey();
            BigInteger available = e.getValue();
            if (available.signum() <= 0) continue;
            Item item = block.asItem();
            if (item == Items.AIR) continue;

            int toTry = available.min(INT_MAX_BIG).intValue();
            ItemStack simStack = new ItemStack(item, toTry);
            ItemStack leftover = ItemHandlerHelper.insertItemStacked(target, simStack, true);
            int accepted = toTry - leftover.getCount();
            if (accepted > 0) {
                ItemStack extracted = ctrl.extractBlock(block, accepted, false);
                if (!extracted.isEmpty()) {
                    ItemHandlerHelper.insertItemStacked(target, extracted, false);
                }
            }
        }
    }

    private void pushFluidsTo(ControllerBlockEntity ctrl, IFluidHandler target) {
        List<Map.Entry<Fluid, BigInteger>> entries = ctrl.getStoredFluidList();
        for (Map.Entry<Fluid, BigInteger> e : entries) {
            Fluid fluid = e.getKey();
            BigInteger availableSources = e.getValue();
            if (availableSources.signum() <= 0) continue;

            int trySources = availableSources.min(MAX_FLUID_SOURCES_BIG).intValue();
            int tryMb = trySources * ControllerBlockEntity.MB_PER_SOURCE;
            FluidStack probe = new FluidStack(fluid, tryMb);
            int acceptedMb = target.fill(probe, IFluidHandler.FluidAction.SIMULATE);
            // 1000mB 区切りでぴったり入る分のみ搬出して、端数ロスを完全に防ぐ
            int acceptedSources = acceptedMb / ControllerBlockEntity.MB_PER_SOURCE;
            if (acceptedSources > 0) {
                FluidStack drained = ctrl.extractFluid(fluid, acceptedSources * ControllerBlockEntity.MB_PER_SOURCE, false);
                if (!drained.isEmpty()) {
                    target.fill(drained, IFluidHandler.FluidAction.EXECUTE);
                }
            }
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        itemCap = LazyOptional.of(() -> exportItemHandler);
        fluidCap = LazyOptional.of(() -> exportFluidHandler);
        if (level instanceof ServerLevel serverLevel) {
            VceTickManager.register(serverLevel, this);
        }
    }

    @Override
    public void onChunkUnloaded() {
        if (level instanceof ServerLevel serverLevel) {
            VceTickManager.unregister(serverLevel, this);
        }
        super.onChunkUnloaded();
    }

    @Override
    public void setRemoved() {
        if (level instanceof ServerLevel serverLevel) {
            VceTickManager.unregister(serverLevel, this);
        }
        super.setRemoved();
    }

    @Override
    public void invalidateCaps() {
        super.invalidateCaps();
        itemCap.invalidate();
        fluidCap.invalidate();
    }

    @Override
    public @NotNull <T> LazyOptional<T> getCapability(@NotNull Capability<T> cap, @Nullable Direction side) {
        if (cap == ForgeCapabilities.ITEM_HANDLER) {
            return itemCap.cast();
        }
        if (cap == ForgeCapabilities.FLUID_HANDLER) {
            return fluidCap.cast();
        }
        return super.getCapability(cap, side);
    }

    @Override
    protected void saveAdditional(@NotNull CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putBoolean("AutoPush", autoPush);
        if (controllerPos != null) {
            tag.putLong("ControllerPos", controllerPos.asLong());
        }
    }

    @Override
    public void load(@NotNull CompoundTag tag) {
        super.load(tag);
        autoPush = !tag.contains("AutoPush") || tag.getBoolean("AutoPush");
        controllerPos = tag.contains("ControllerPos") ? BlockPos.of(tag.getLong("ControllerPos")) : null;
    }
}
