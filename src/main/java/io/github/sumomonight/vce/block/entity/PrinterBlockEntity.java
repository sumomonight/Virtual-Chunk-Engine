package io.github.sumomonight.vce.block.entity;

import io.github.sumomonight.vce.block.PrinterBlock;
import io.github.sumomonight.vce.item.JobCardBaseItem;
import io.github.sumomonight.vce.item.JobCardItem;
import io.github.sumomonight.vce.menu.PrinterMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.items.ItemStackHandler;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * JobCard Printer（単一ブロック）。
 * <ul>
 *   <li>前面（FACING）: 搬入専用（外部ケーブル/ホッパーからの insert + 前面コンテナからの自動引き出し）</li>
 *   <li>背面（FACING の逆）: 搬出専用（外部ケーブル/ホッパーからの extract + 背面コンテナへの自動押し出し）</li>
 *   <li>有効時は入ってきた JobCard に設定済みのシード・座標を即座に書き込み、高速で搬出する。</li>
 * </ul>
 */
public class PrinterBlockEntity extends BlockEntity implements MenuProvider, VceTickable {

    public static final int INPUT_SLOT = 0;
    public static final int OUTPUT_START = 1;
    public static final int OUTPUT_SLOTS = 4;
    public static final int REF_SLOT = 5;
    public static final int TOTAL_SLOTS = 1 + OUTPUT_SLOTS + 1;

    private boolean enabled = true;
    private boolean useSeed = false;
    private long seed = 0L;
    private boolean useCenter = false;
    private int centerX = 0;
    private int centerZ = 0;

    private boolean processing = false;
    private transient long lastTickGameTime = Long.MIN_VALUE;

    private final ItemStackHandler inventory = new ItemStackHandler(TOTAL_SLOTS) {
        @Override
        public boolean isItemValid(int slot, @NotNull ItemStack stack) {
            if (slot == REF_SLOT) {
                return stack.getItem() instanceof JobCardBaseItem;
            }
            return stack.getItem() instanceof JobCardItem;
        }

        @Override
        public int getSlotLimit(int slot) {
            return slot == REF_SLOT ? 1 : 64;
        }

        @Override
        protected void onContentsChanged(int slot) {
            if (!processing && level != null && !level.isClientSide) {
                if (slot == REF_SLOT && hasReferenceCard()) {
                    syncFromReferenceCard();
                    if (enabled) {
                        processInputImmediate();
                    }
                } else if (slot == INPUT_SLOT && enabled) {
                    processInputImmediate();
                }
            }
            sync();
        }
    };

    /** 前面用（搬入専用・搬入と同時に即印字） */
    private final IItemHandler frontInputHandler = new IItemHandler() {
        @Override
        public int getSlots() {
            return 1;
        }

        @Override
        public @NotNull ItemStack getStackInSlot(int slot) {
            return slot == 0 ? inventory.getStackInSlot(INPUT_SLOT) : ItemStack.EMPTY;
        }

        @Override
        public @NotNull ItemStack insertItem(int slot, @NotNull ItemStack stack, boolean simulate) {
            if (slot != 0 || stack.isEmpty() || !(stack.getItem() instanceof JobCardItem)) {
                return stack;
            }
            if (!enabled) {
                return stack;
            }
            ItemStack stamped = stack.copy();
            applyConfigToCard(stamped);
            // 1. まず内部出力スロットへ直接印字して格納（外部ケーブル等から即搬出可）
            ItemStack remainder = insertIntoOutputs(stamped, simulate);
            if (!remainder.isEmpty()) {
                // 出力満杯時は入力スロットへ退避
                remainder = inventory.insertItem(INPUT_SLOT, stack.copyWithCount(remainder.getCount()), simulate);
            }
            if (!simulate && remainder.getCount() != stack.getCount()) {
                sync();
            }
            return remainder;
        }

        @Override
        public @NotNull ItemStack extractItem(int slot, int amount, boolean simulate) {
            return ItemStack.EMPTY; // 前面は搬入専用
        }

        @Override
        public int getSlotLimit(int slot) {
            return 64;
        }

        @Override
        public boolean isItemValid(int slot, @NotNull ItemStack stack) {
            return slot == 0 && enabled && stack.getItem() instanceof JobCardItem;
        }
    };

    /** 背面用（搬出専用） */
    private final IItemHandler backOutputHandler = new IItemHandler() {
        @Override
        public int getSlots() {
            return OUTPUT_SLOTS;
        }

        @Override
        public @NotNull ItemStack getStackInSlot(int slot) {
            if (slot < 0 || slot >= OUTPUT_SLOTS) return ItemStack.EMPTY;
            return inventory.getStackInSlot(OUTPUT_START + slot);
        }

        @Override
        public @NotNull ItemStack insertItem(int slot, @NotNull ItemStack stack, boolean simulate) {
            return stack; // 背面は搬出専用
        }

        @Override
        public @NotNull ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (slot < 0 || slot >= OUTPUT_SLOTS || amount <= 0) return ItemStack.EMPTY;
            return inventory.extractItem(OUTPUT_START + slot, amount, simulate);
        }

        @Override
        public int getSlotLimit(int slot) {
            return 64;
        }

        @Override
        public boolean isItemValid(int slot, @NotNull ItemStack stack) {
            return false;
        }
    };

    private LazyOptional<IItemHandler> frontCap = LazyOptional.empty();
    private LazyOptional<IItemHandler> backCap = LazyOptional.empty();

    public PrinterBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.PRINTER.get(), pos, state);
    }

    public ItemStackHandler getInventory() {
        return inventory;
    }

    public boolean isEnabled() { return enabled; }
    public boolean isUseSeed() { return useSeed; }
    public long getSeed() { return seed; }
    public boolean isUseCenter() { return useCenter; }
    public int getCenterX() { return centerX; }
    public int getCenterZ() { return centerZ; }

    public void toggleEnabled() {
        this.enabled = !this.enabled;
        if (this.enabled && level != null && !level.isClientSide) {
            processInputImmediate();
        }
        sync();
    }

    public boolean hasReferenceCard() {
        ItemStack ref = inventory.getStackInSlot(REF_SLOT);
        return !ref.isEmpty() && ref.getItem() instanceof JobCardBaseItem;
    }

    /** 参照スロットにカードが入っている場合、その値で Printer 設定を上書きする */
    public boolean syncFromReferenceCard() {
        ItemStack ref = inventory.getStackInSlot(REF_SLOT);
        if (ref.isEmpty() || !(ref.getItem() instanceof JobCardBaseItem)) return false;

        boolean newUseSeed = JobCardBaseItem.hasSeed(ref);
        long newSeed = newUseSeed ? JobCardBaseItem.getSeed(ref) : 0L;
        boolean newUseCenter = JobCardBaseItem.hasCenter(ref);
        int newCenterX = newUseCenter ? JobCardBaseItem.getCenterX(ref) : 0;
        int newCenterZ = newUseCenter ? JobCardBaseItem.getCenterZ(ref) : 0;

        boolean changed = (useSeed != newUseSeed || seed != newSeed
                || useCenter != newUseCenter || centerX != newCenterX || centerZ != newCenterZ);
        this.useSeed = newUseSeed;
        this.seed = newSeed;
        this.useCenter = newUseCenter;
        this.centerX = newCenterX;
        this.centerZ = newCenterZ;
        return changed;
    }

    public void setConfig(boolean useSeed, long seed, boolean useCenter, int centerX, int centerZ) {
        if (hasReferenceCard()) {
            // 参照カードが入っている間は、入力値を書き換えてもカード側の値に戻す
            syncFromReferenceCard();
        } else {
            this.useSeed = useSeed;
            this.seed = seed;
            this.useCenter = useCenter;
            this.centerX = centerX;
            this.centerZ = centerZ;
        }
        if (this.enabled && level != null && !level.isClientSide) {
            processInputImmediate();
        }
        sync();
    }

    private void applyConfigToCard(ItemStack stack) {
        if (useSeed) {
            JobCardBaseItem.setSeed(stack, seed);
        } else {
            JobCardBaseItem.clearSeed(stack);
        }
        if (useCenter) {
            JobCardBaseItem.setCenter(stack, centerX, centerZ);
        } else {
            JobCardBaseItem.clearCenter(stack);
        }
    }

    private ItemStack insertIntoOutputs(ItemStack stack, boolean simulate) {
        ItemStack remaining = stack;
        for (int i = 0; i < OUTPUT_SLOTS && !remaining.isEmpty(); i++) {
            int slotIdx = OUTPUT_START + i;
            ItemStack existing = inventory.getStackInSlot(slotIdx);
            if (existing.isEmpty()) {
                int max = Math.min(remaining.getMaxStackSize(), 64);
                int toMove = Math.min(remaining.getCount(), max);
                if (!simulate) {
                    inventory.setStackInSlot(slotIdx, remaining.copyWithCount(toMove));
                }
                remaining = remaining.copyWithCount(remaining.getCount() - toMove);
            } else if (ItemStack.isSameItemSameTags(existing, remaining)) {
                int max = Math.min(existing.getMaxStackSize(), 64);
                int space = max - existing.getCount();
                if (space > 0) {
                    int toMove = Math.min(remaining.getCount(), space);
                    if (!simulate) {
                        ItemStack merged = existing.copy();
                        merged.grow(toMove);
                        inventory.setStackInSlot(slotIdx, merged);
                    }
                    remaining = remaining.copyWithCount(remaining.getCount() - toMove);
                }
            }
        }
        return remaining;
    }

    private boolean processInputImmediate() {
        if (processing || !enabled) return false;
        ItemStack in = inventory.getStackInSlot(INPUT_SLOT);
        if (in.isEmpty() || !(in.getItem() instanceof JobCardItem)) return false;

        processing = true;
        try {
            ItemStack stamped = in.copy();
            applyConfigToCard(stamped);
            ItemStack leftover = insertIntoOutputs(stamped, false);
            if (leftover.getCount() != in.getCount()) {
                if (leftover.isEmpty()) {
                    inventory.setStackInSlot(INPUT_SLOT, ItemStack.EMPTY);
                } else {
                    inventory.setStackInSlot(INPUT_SLOT, in.copyWithCount(leftover.getCount()));
                }
                return true;
            }
            return false;
        } finally {
            processing = false;
        }
    }

    @Override
    public void vceServerTick(ServerLevel serverLevel) {
        tick(serverLevel, worldPosition, getBlockState(), this);
    }

    public static void tick(Level level, BlockPos pos, BlockState state, PrinterBlockEntity be) {
        if (level.isClientSide) return;
        // BlockEntity加速系mod（TIAB / ProjectE / Torcherino 等）対策: 1 gameTick に 1 回のみ実行
        long gameTime = level.getGameTime();
        if (be.lastTickGameTime == gameTime) return;
        be.lastTickGameTime = gameTime;
        if (!be.enabled) return;

        Direction facing = state.getValue(PrinterBlock.FACING);
        Direction front = facing;
        Direction back = facing.getOpposite();

        boolean changed = false;

        // 1. まず内部入力スロットに残っているカードを即印字
        changed |= be.processInputImmediate();

        // 2. 前面の隣接コンテナから JobCardItem を一括引き出し → 即印字
        BlockEntity frontBe = level.getBlockEntity(pos.relative(front));
        if (frontBe != null) {
            frontBe.getCapability(ForgeCapabilities.ITEM_HANDLER, front.getOpposite()).ifPresent(source -> {
                be.pullAndStampFrom(source);
            });
        }

        // 3. 背面の隣接コンテナへ出力スロットの全量を一括押し出し
        BlockEntity backBe = level.getBlockEntity(pos.relative(back));
        if (backBe != null) {
            backBe.getCapability(ForgeCapabilities.ITEM_HANDLER, back.getOpposite()).ifPresent(target -> {
                be.pushOutputsTo(target);
            });
        }

        if (changed) {
            be.sync();
        }
    }

    private void pullAndStampFrom(IItemHandler source) {
        boolean changed = false;
        int slots = source.getSlots();
        for (int i = 0; i < slots; i++) {
            ItemStack probe = source.getStackInSlot(i);
            if (probe.isEmpty() || !(probe.getItem() instanceof JobCardItem)) continue;

            ItemStack simExtracted = source.extractItem(i, probe.getCount(), true);
            if (simExtracted.isEmpty()) continue;

            ItemStack stamped = simExtracted.copy();
            applyConfigToCard(stamped);
            ItemStack leftover = insertIntoOutputs(stamped, true);
            int canAccept = simExtracted.getCount() - leftover.getCount();
            if (canAccept <= 0) break; // 出力満杯

            ItemStack extracted = source.extractItem(i, canAccept, false);
            if (!extracted.isEmpty()) {
                applyConfigToCard(extracted);
                ItemStack rest = insertIntoOutputs(extracted, false);
                if (!rest.isEmpty()) {
                    // 念のため残りがあれば入力スロットへ
                    inventory.insertItem(INPUT_SLOT, rest, false);
                }
                changed = true;
            }
        }
        if (changed) {
            sync();
        }
    }

    private void pushOutputsTo(IItemHandler target) {
        boolean changed = false;
        for (int i = 0; i < OUTPUT_SLOTS; i++) {
            int slotIdx = OUTPUT_START + i;
            ItemStack stack = inventory.getStackInSlot(slotIdx);
            if (stack.isEmpty()) continue;

            ItemStack leftover = ItemHandlerHelper.insertItemStacked(target, stack.copy(), true);
            int accepted = stack.getCount() - leftover.getCount();
            if (accepted > 0) {
                ItemStack extracted = inventory.extractItem(slotIdx, accepted, false);
                if (!extracted.isEmpty()) {
                    ItemStack actualLeftover = ItemHandlerHelper.insertItemStacked(target, extracted, false);
                    if (!actualLeftover.isEmpty()) {
                        inventory.insertItem(slotIdx, actualLeftover, false);
                    }
                    changed = true;
                }
            }
        }
        if (changed) {
            sync();
        }
    }

    public void dropContents() {
        if (level == null || level.isClientSide) return;
        for (int i = 0; i < TOTAL_SLOTS; i++) {
            ItemStack s = inventory.getStackInSlot(i);
            if (!s.isEmpty()) {
                Containers.dropItemStack(level, worldPosition.getX(), worldPosition.getY(), worldPosition.getZ(), s);
            }
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        frontCap = LazyOptional.of(() -> frontInputHandler);
        backCap = LazyOptional.of(() -> backOutputHandler);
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
        frontCap.invalidate();
        backCap.invalidate();
    }

    @Override
    public @NotNull <T> LazyOptional<T> getCapability(@NotNull Capability<T> cap, @Nullable Direction side) {
        if (cap == ForgeCapabilities.ITEM_HANDLER && side != null) {
            Direction facing = getBlockState().getValue(PrinterBlock.FACING);
            if (side == facing) {
                return frontCap.cast();
            }
            if (side == facing.getOpposite()) {
                return backCap.cast();
            }
        }
        return super.getCapability(cap, side);
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.virtual_chunk_engine.printer");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
        return new PrinterMenu(id, inv, this);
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
        tag.putBoolean("Enabled", enabled);
        tag.putBoolean("UseSeed", useSeed);
        tag.putLong("Seed", seed);
        tag.putBoolean("UseCenter", useCenter);
        tag.putInt("CenterX", centerX);
        tag.putInt("CenterZ", centerZ);
    }

    @Override
    public void load(@NotNull CompoundTag tag) {
        super.load(tag);
        if (tag.contains("Inventory")) {
            inventory.deserializeNBT(tag.getCompound("Inventory"));
            // 既存ワールドの旧サイズ (5スロット) からの安全な移行
            if (inventory.getSlots() != TOTAL_SLOTS) {
                ItemStack[] saved = new ItemStack[Math.min(inventory.getSlots(), TOTAL_SLOTS)];
                for (int i = 0; i < saved.length; i++) {
                    saved[i] = inventory.getStackInSlot(i).copy();
                }
                inventory.setSize(TOTAL_SLOTS);
                for (int i = 0; i < saved.length; i++) {
                    inventory.setStackInSlot(i, saved[i]);
                }
            }
        }
        enabled = !tag.contains("Enabled") || tag.getBoolean("Enabled");
        useSeed = tag.getBoolean("UseSeed");
        seed = tag.getLong("Seed");
        useCenter = tag.getBoolean("UseCenter");
        centerX = tag.getInt("CenterX");
        centerZ = tag.getInt("CenterZ");
        if (hasReferenceCard()) {
            syncFromReferenceCard();
        }
    }
}
