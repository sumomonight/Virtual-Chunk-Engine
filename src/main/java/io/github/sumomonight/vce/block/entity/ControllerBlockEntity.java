package io.github.sumomonight.vce.block.entity;

import com.mojang.logging.LogUtils;
import io.github.sumomonight.vce.VCEConfig;
import io.github.sumomonight.vce.block.ControllerBlock;
import io.github.sumomonight.vce.energy.ForgeLongEnergyWrapper;
import io.github.sumomonight.vce.energy.LongEnergyStorage;
import io.github.sumomonight.vce.energy.VceEnergy;
import io.github.sumomonight.vce.item.JobCardBaseItem;
import io.github.sumomonight.vce.item.ModItems;
import io.github.sumomonight.vce.simulation.SimulationEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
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
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

/**
 * マルチブロック仮想チャンクエンジンのコントローラー（E位置）。
 *
 * <h3>構成（正面から見て 横幅3 × 高さ2 × 奥行1）</h3>
 * <pre>
 *   上段: A(PartDrive)  B(Terminal)   C(Terminal)
 *   下段: D(Bus)        E(Controller) F(Bus)
 * </pre>
 * {B, C} には ItemTerminal / ControlTerminal を各1つ（順不同）、
 * {D, F} には JobCardBus / ExportBus を各1つ（順不同）で配置可能。
 * すべての計算・制御・ストレージ・エネルギー（Long.MAX_VALUE FE）をこのクラスに集約する。
 */
public class ControllerBlockEntity extends BlockEntity implements VceTickable {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final int MB_PER_SOURCE = 1000;
    /** 1回の搬出で int オーバーフローさせない最大ソース数 (2,147,483 * 1000 = 2,147,483,000 mB) */
    public static final int MAX_EXPORT_FLUID_SOURCES = Integer.MAX_VALUE / MB_PER_SOURCE;
    public static final long ENERGY_CAPACITY = Long.MAX_VALUE;

    private static final int MAX_SYNC_BLOCKS = 120;
    private static final int MAX_SYNC_FLUIDS = 32;

    public enum SimState {
        IDLE,
        SIMULATING,
        WRITING,
        DONE,
        STOPPED,
        STORAGE_FULL,
        ERROR
    }

    // --- エネルギー（最大 2^63 - 1 FE） ---
    private final LongEnergyStorage energyStorage = new LongEnergyStorage(ENERGY_CAPACITY);
    private final ForgeLongEnergyWrapper energyWrapper = new ForgeLongEnergyWrapper(energyStorage, this::syncLight);
    private LazyOptional<IEnergyStorage> energyCap = LazyOptional.empty();

    // --- マルチブロック構造キャッシュ ---
    private boolean formed = false;
    @Nullable private Direction formedFacing = null;
    private final Set<BlockPos> memberPositions = new HashSet<>();
    @Nullable private BlockPos drivePos;
    @Nullable private BlockPos itemTerminalPos;
    @Nullable private BlockPos controlTerminalPos;
    @Nullable private BlockPos jobCardBusPos;
    @Nullable private BlockPos exportBusPos;

    // --- 実行状態・設定 ---
    private SimState simState = SimState.IDLE;
    private String statusText = "UNFORMED";
    private boolean autoMode = false;
    private long lastElapsedMs = 0L;
    private long activeSeed = 0L;
    private int activeCenterX = 0;
    private int activeCenterZ = 0;
    private boolean hasActiveJobCard = false;
    private long lastUsedSeed = 0L;
    private int lastCenterChunkX = 0;
    private int lastCenterChunkZ = 0;
    private int simSide = 0;
    private int previewSide = 1;
    private int progressPercent = 0;
    private long currentFePerTick = 0L;
    private long previewFePerTick = 0L;
    private long cachedTotalWatt = 0L;
    private boolean storageOverflow = false;
    private BigInteger cachedStorageCap = BigInteger.ZERO;
    private long cachedStorageIo = 0L;

    // --- 非同期シミュレーション管理（多重起動・古い結果混入防止） ---
    private final AtomicLong runSeq = new AtomicLong(0L);
    private long currentRunId = 0L;
    @Nullable
    private volatile SimulationEngine.RunningSimulation runningSim = null;
    private final ConcurrentLinkedQueue<SimulationEngine.SimResult> resultQueue = new ConcurrentLinkedQueue<>();
    private final Deque<ItemStack> pendingShredded = new ArrayDeque<>();

    // --- 書き込み待ちバッファ & 確定保持ストレージ（アイテム・液体ともに BigInteger。液体は 1ソース=1000mB=1block 換算） ---
    private final Map<Block, BigInteger> pendingBlocks = new HashMap<>();
    private final Map<Fluid, BigInteger> pendingFluids = new HashMap<>();
    private final Map<Block, BigInteger> storedBlocks = new HashMap<>();
    private final Map<Fluid, BigInteger> storedFluids = new HashMap<>();

    private BigInteger totalPendingBlocks = BigInteger.ZERO;
    private BigInteger totalPendingFluids = BigInteger.ZERO;
    private BigInteger totalStoredBlocks = BigInteger.ZERO;
    private BigInteger totalStoredFluids = BigInteger.ZERO;

    // ExportBus 参照用ソート済みスナップショット
    private transient List<Map.Entry<Block, BigInteger>> cachedBlockList = List.of();
    private transient List<Map.Entry<Fluid, BigInteger>> cachedFluidList = List.of();
    private transient boolean blockListDirty = true;
    private transient boolean fluidListDirty = true;
    private transient boolean clientCanStart = false;
    private transient boolean lastSyncedCanStart = false;
    private transient long lastTickGameTime = Long.MIN_VALUE;
    private transient long lastSyncGameTime = Long.MIN_VALUE;
    private transient boolean syncPending = false;

    public ControllerBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.CONTROLLER.get(), pos, state);
    }

    // --- 構造検証 ---

    /** Block 側の近傍変化通知などから即時再検証させる */
    public void onComponentChanged() {
        if (level == null || level.isClientSide) return;
        revalidateStructure();
    }

    /** PartDrive の中身が変更されたときに範囲・容量・予定消費電力を再計算して同期する */
    public void onDriveChanged() {
        if (level == null || level.isClientSide) return;
        refreshPreviewSpecs();
        sync();
    }

    private void refreshPreviewSpecs() {
        PartDriveBlockEntity drive = getDrive();
        if (drive == null) {
            previewSide = 1;
            previewFePerTick = 0L;
            cachedStorageCap = BigInteger.ZERO;
            cachedStorageIo = 0L;
            return;
        }
        SimulationEngine.Specs specs = SimulationEngine.computeSpecs(drive.getAllParts());
        previewSide = SimulationEngine.computeSide(specs);
        previewFePerTick = VceEnergy.calculateConsumption(specs.totalWatt());
        cachedStorageCap = specs.storageCap();
        cachedStorageIo = specs.storageIo();
    }

    private void revalidateStructure() {
        if (level == null || level.isClientSide) return;

        Direction facing = getBlockState().getValue(ControllerBlock.FACING);
        // NSWE 水平4方向のみ許可（上下方向は不可）
        if (!facing.getAxis().isHorizontal()) {
            if (formed) {
                handleStructureBroken();
            } else {
                statusText = "UNFORMED";
            }
            return;
        }

        // Controller の向き(N/S/W/E)に応じた固定ワールド位置
        Direction left = facing.getClockWise();
        Direction right = facing.getCounterClockWise();

        BlockPos posA = worldPosition.relative(left).above();
        BlockPos posB = worldPosition.above();
        BlockPos posC = worldPosition.relative(right).above();
        BlockPos posD = worldPosition.relative(left);
        BlockPos posF = worldPosition.relative(right);

        // 構造ブロックの共有を一切禁止するため、他 Controller に所属済みのブロックは除外する
        boolean okA = level.getBlockEntity(posA) instanceof PartDriveBlockEntity d && d.canBindTo(worldPosition);

        // 上段 B/C: ItemTerminal と ControlTerminal を各1つ（順不同）
        BlockPos foundItemTerm = null;
        BlockPos foundControl = null;
        for (BlockPos candidate : new BlockPos[]{posB, posC}) {
            BlockEntity be = level.getBlockEntity(candidate);
            if (be instanceof ItemTerminalBlockEntity it && it.canBindTo(worldPosition) && foundItemTerm == null) {
                foundItemTerm = candidate;
            } else if (be instanceof ControlTerminalBlockEntity ct && ct.canBindTo(worldPosition) && foundControl == null) {
                foundControl = candidate;
            }
        }

        // 下段 D/F: JobCardBus と ExportBus を各1つ（順不同）
        BlockPos foundJobBus = null;
        BlockPos foundExport = null;
        for (BlockPos candidate : new BlockPos[]{posD, posF}) {
            BlockEntity be = level.getBlockEntity(candidate);
            if (be instanceof JobCardBusBlockEntity jb && jb.canBindTo(worldPosition) && foundJobBus == null) {
                foundJobBus = candidate;
            } else if (be instanceof ExportBusBlockEntity eb && eb.canBindTo(worldPosition) && foundExport == null) {
                foundExport = candidate;
            }
        }

        boolean nowFormed = okA && foundItemTerm != null && foundControl != null && foundJobBus != null && foundExport != null;

        if (!nowFormed) {
            if (formed) {
                handleStructureBroken();
            } else {
                statusText = "UNFORMED";
            }
            return;
        }

        boolean membershipChanged = !formed
                || facing != formedFacing
                || !posA.equals(drivePos)
                || !foundItemTerm.equals(itemTerminalPos)
                || !foundControl.equals(controlTerminalPos)
                || !foundJobBus.equals(jobCardBusPos)
                || !foundExport.equals(exportBusPos);

        if (membershipChanged) {
            // 向き変更・構成ブロック入れ替え・再形成を検知したら、稼働中なら途中停止してから再紐付けする
            if (formed && isBusy()) {
                stopSimulation("STRUCT CHANGED");
            }
            unbindAllMembers();
            formed = true;
            formedFacing = facing;
            drivePos = posA;
            itemTerminalPos = foundItemTerm;
            controlTerminalPos = foundControl;
            jobCardBusPos = foundJobBus;
            exportBusPos = foundExport;

            memberPositions.clear();
            memberPositions.add(worldPosition);
            memberPositions.add(drivePos);
            memberPositions.add(itemTerminalPos);
            memberPositions.add(controlTerminalPos);
            memberPositions.add(jobCardBusPos);
            memberPositions.add(exportBusPos);

            bindAllMembers();
            refreshPreviewSpecs();
            updateDriveLock();
            if (!isBusy() && "UNFORMED".equals(statusText)) {
                statusText = "IDLE";
            }
            sync();
        }
    }

    private void handleStructureBroken() {
        if (isBusy()) {
            stopSimulation("STRUCT BROKEN");
        }
        unbindAllMembers();
        formed = false;
        formedFacing = null;
        memberPositions.clear();
        drivePos = null;
        itemTerminalPos = null;
        controlTerminalPos = null;
        jobCardBusPos = null;
        exportBusPos = null;
        statusText = "UNFORMED";
        sync();
    }

    private void bindAllMembers() {
        if (level == null) return;
        if (drivePos != null && level.getBlockEntity(drivePos) instanceof PartDriveBlockEntity d && d.canBindTo(worldPosition)) {
            d.bindController(worldPosition);
        }
        if (itemTerminalPos != null && level.getBlockEntity(itemTerminalPos) instanceof ItemTerminalBlockEntity it && it.canBindTo(worldPosition)) {
            it.bindController(worldPosition);
        }
        if (controlTerminalPos != null && level.getBlockEntity(controlTerminalPos) instanceof ControlTerminalBlockEntity ct && ct.canBindTo(worldPosition)) {
            ct.bindController(worldPosition);
        }
        if (jobCardBusPos != null && level.getBlockEntity(jobCardBusPos) instanceof JobCardBusBlockEntity jb && jb.canBindTo(worldPosition)) {
            jb.bindController(worldPosition);
        }
        if (exportBusPos != null && level.getBlockEntity(exportBusPos) instanceof ExportBusBlockEntity eb && eb.canBindTo(worldPosition)) {
            eb.bindController(worldPosition);
        }
    }

    private void unbindAllMembers() {
        if (level == null) return;
        if (drivePos != null && level.getBlockEntity(drivePos) instanceof PartDriveBlockEntity d
                && worldPosition.equals(d.getControllerPos())) {
            d.setLocked(false);
            d.bindController(null);
        }
        if (itemTerminalPos != null && level.getBlockEntity(itemTerminalPos) instanceof ItemTerminalBlockEntity it
                && worldPosition.equals(it.getControllerPos())) {
            it.bindController(null);
        }
        if (controlTerminalPos != null && level.getBlockEntity(controlTerminalPos) instanceof ControlTerminalBlockEntity ct
                && worldPosition.equals(ct.getControllerPos())) {
            ct.bindController(null);
        }
        if (jobCardBusPos != null && level.getBlockEntity(jobCardBusPos) instanceof JobCardBusBlockEntity jb
                && worldPosition.equals(jb.getControllerPos())) {
            jb.bindController(null);
        }
        if (exportBusPos != null && level.getBlockEntity(exportBusPos) instanceof ExportBusBlockEntity eb
                && worldPosition.equals(eb.getControllerPos())) {
            eb.bindController(null);
        }
    }

    public boolean isPartOfMultiblock(BlockPos pos) {
        return memberPositions.contains(pos);
    }

    @Nullable
    private PartDriveBlockEntity getDrive() {
        if (level == null || drivePos == null) return null;
        return level.getBlockEntity(drivePos) instanceof PartDriveBlockEntity d ? d : null;
    }

    @Nullable
    private JobCardBusBlockEntity getJobCardBus() {
        if (level == null || jobCardBusPos == null) return null;
        return level.getBlockEntity(jobCardBusPos) instanceof JobCardBusBlockEntity j ? j : null;
    }

    // --- 稼働制御 ---

    public boolean isFormed() {
        return formed;
    }

    public boolean isBusy() {
        return simState == SimState.SIMULATING || simState == SimState.WRITING || runningSim != null;
    }

    public boolean isDriveLocked() {
        return isBusy();
    }

    public boolean canStartSimulation() {
        if (level != null && level.isClientSide) {
            return clientCanStart;
        }
        if (!formed || isBusy()) return false;
        JobCardBusBlockEntity bus = getJobCardBus();
        if (bus == null || !bus.hasInputCard()) return false;
        return bus.hasOutputSpace() && pendingShredded.isEmpty();
    }

    public void toggleAutoMode() {
        if (level == null || level.isClientSide) return;
        autoMode = !autoMode;
        sync();
    }

    public void startSimulation() {
        if (level == null || level.isClientSide || !(level instanceof ServerLevel serverLevel)) return;
        if (!canStartSimulation()) return;

        PartDriveBlockEntity drive = getDrive();
        JobCardBusBlockEntity bus = getJobCardBus();
        if (drive == null || bus == null) return;

        SimulationEngine.Specs specs = SimulationEngine.computeSpecs(drive.getAllParts());
        long totalWatt = specs.totalWatt();
        long fePerTick = VceEnergy.calculateConsumption(totalWatt);
        if (!VceEnergy.canAfford(energyStorage, fePerTick)) {
            statusText = "NO POWER";
            sync();
            return;
        }

        ItemStack inputCard = bus.extractFirstInputCard();
        if (inputCard.isEmpty()) return;

        Random rng = new Random();
        long seed = JobCardBaseItem.hasSeed(inputCard) ? JobCardBaseItem.getSeed(inputCard) : rng.nextLong();
        int cX = JobCardBaseItem.hasCenter(inputCard) ? JobCardBaseItem.getCenterX(inputCard) : (rng.nextInt(200_000) - 100_000);
        int cZ = JobCardBaseItem.hasCenter(inputCard) ? JobCardBaseItem.getCenterZ(inputCard) : (rng.nextInt(200_000) - 100_000);

        activeSeed = seed;
        activeCenterX = cX;
        activeCenterZ = cZ;
        hasActiveJobCard = true;
        lastUsedSeed = seed;
        lastCenterChunkX = cX;
        lastCenterChunkZ = cZ;
        cachedStorageCap = specs.storageCap();
        cachedStorageIo = specs.storageIo();
        cachedTotalWatt = totalWatt;
        currentFePerTick = fePerTick;
        storageOverflow = false;
        progressPercent = 0;

        long runId = runSeq.incrementAndGet();
        currentRunId = runId;

        SimulationEngine.RunningSimulation sim = SimulationEngine.startSimulation(
                serverLevel,
                runId,
                specs,
                seed,
                cX,
                cZ,
                VCEConfig.threadCapMode(),
                () -> this.isRemoved() || !serverLevel.getServer().isRunning(),
                resultQueue::add
        );

        if (sim == null) {
            returnActiveCardAsShredded();
            simState = SimState.ERROR;
            statusText = "UNSUPPORTED GEN";
            cachedTotalWatt = 0L;
            currentFePerTick = 0L;
            updateDriveLock();
            sync();
            return;
        }

        runningSim = sim;
        simSide = sim.getSide();
        simState = SimState.SIMULATING;
        statusText = "SIM 0% " + simSide + "x" + simSide;
        updateDriveLock();
        sync();
    }

    /** 途中停止：途中結果をすべて破棄し、使用中の JobCard を Shredded にして返し、Drive ロックを解除する */
    public void stopSimulation(String reason) {
        if (level == null || level.isClientSide) return;
        boolean wasActive = isBusy() || hasActiveJobCard;
        if (!wasActive) return;

        currentRunId = runSeq.incrementAndGet(); // 以前に投げたタスクの結果を確実に無視
        SimulationEngine.RunningSimulation sim = runningSim;
        runningSim = null;
        if (sim != null) {
            sim.cancel();
        }
        resultQueue.clear();

        // 途中結果をすべて破棄
        pendingBlocks.clear();
        pendingFluids.clear();
        totalPendingBlocks = BigInteger.ZERO;
        totalPendingFluids = BigInteger.ZERO;

        returnActiveCardAsShredded();

        simState = SimState.STOPPED;
        progressPercent = 0;
        cachedTotalWatt = 0L;
        currentFePerTick = 0L;
        statusText = reason != null && !reason.isEmpty() ? reason : "STOPPED";
        updateDriveLock();
        sync();
    }

    private void returnActiveCardAsShredded() {
        if (!hasActiveJobCard) return;
        ItemStack shredded = new ItemStack(ModItems.SHREDDED_JOB_CARD.get(), 1);
        JobCardBaseItem.setSeed(shredded, activeSeed);
        JobCardBaseItem.setCenter(shredded, activeCenterX, activeCenterZ);
        hasActiveJobCard = false;

        JobCardBusBlockEntity bus = getJobCardBus();
        if (bus != null && bus.insertShredded(shredded)) {
            return;
        }
        pendingShredded.addLast(shredded);
    }

    private void flushPendingShredded() {
        if (pendingShredded.isEmpty()) return;
        JobCardBusBlockEntity bus = getJobCardBus();
        if (bus == null) return;
        while (!pendingShredded.isEmpty()) {
            ItemStack next = pendingShredded.peekFirst();
            if (bus.insertShredded(next)) {
                pendingShredded.pollFirst();
                setChanged();
            } else {
                break;
            }
        }
    }

    private void updateDriveLock() {
        PartDriveBlockEntity drive = getDrive();
        if (drive != null) {
            drive.setLocked(isDriveLocked());
        }
    }

    public void dropPendingShredded() {
        if (level == null || level.isClientSide) return;
        while (!pendingShredded.isEmpty()) {
            ItemStack stack = pendingShredded.pollFirst();
            if (!stack.isEmpty()) {
                Containers.dropItemStack(level, worldPosition.getX(), worldPosition.getY(), worldPosition.getZ(), stack);
            }
        }
    }

    // --- 毎Tick ---

    @Override
    public void vceServerTick(ServerLevel serverLevel) {
        tick(serverLevel, worldPosition, getBlockState(), this);
    }

    public static void tick(Level level, BlockPos pos, BlockState state, ControllerBlockEntity be) {
        if (level.isClientSide) return;
        // BlockEntity加速系mod（TIAB / ProjectE / Torcherino 等）対策: 1 gameTick に 1 回のみ実行
        long gameTime = level.getGameTime();
        if (be.lastTickGameTime == gameTime) return;
        be.lastTickGameTime = gameTime;

        be.revalidateStructure();
        be.flushPendingShredded();

        boolean changed = be.syncPending;

        // 1. 結果回収
        SimulationEngine.SimResult result;
        while ((result = be.resultQueue.poll()) != null) {
            if (result.runId() != be.currentRunId) {
                continue; // 停止・再起動済みの古い結果を破棄
            }
            be.runningSim = null;
            be.lastElapsedMs = result.elapsedMs();
            if (result.cancelled()) {
                be.pendingBlocks.clear();
                be.pendingFluids.clear();
                be.totalPendingBlocks = BigInteger.ZERO;
                be.totalPendingFluids = BigInteger.ZERO;
                be.returnActiveCardAsShredded();
                be.simState = SimState.STOPPED;
                be.cachedTotalWatt = 0L;
                be.currentFePerTick = 0L;
                be.statusText = "STOPPED";
                be.updateDriveLock();
                changed = true;
                continue;
            }
            if (result.error() != null) {
                be.returnActiveCardAsShredded();
                be.simState = SimState.ERROR;
                be.cachedTotalWatt = 0L;
                be.currentFePerTick = 0L;
                be.statusText = "SIM ERROR";
                be.updateDriveLock();
                changed = true;
                continue;
            }

            result.counts().forEach((b, cnt) -> be.pendingBlocks.merge(b, BigInteger.valueOf(cnt), BigInteger::add));
            result.fluidCounts().forEach((f, sources) -> be.pendingFluids.merge(f, BigInteger.valueOf(sources), BigInteger::add));
            be.totalPendingBlocks = sumValues(be.pendingBlocks);
            be.totalPendingFluids = sumValues(be.pendingFluids);

            if (be.totalPendingBlocks.signum() == 0 && be.totalPendingFluids.signum() == 0) {
                be.finishWritingPhase(SimState.DONE, "DONE (" + be.lastElapsedMs + "ms)");
            } else {
                be.simState = SimState.WRITING;
                be.progressPercent = 100;
                be.statusText = "WRITING...";
            }
            changed = true;
        }

        // 1.5 再読込等で非同期タスクが消失していたら安全停止
        if (be.simState == SimState.SIMULATING && be.runningSim == null) {
            be.stopSimulation("INTERRUPTED");
            return;
        }

        // 2. 稼働中の FE 消費（Config の fePerWatt 比率を W/t で毎Tick適用）
        if (be.isBusy()) {
            long fePerTick = VceEnergy.calculateConsumption(be.cachedTotalWatt);
            if (fePerTick != be.currentFePerTick) {
                be.currentFePerTick = fePerTick;
                changed = true;
            }
            if (fePerTick > 0L && VCEConfig.isEnergyEnabled()) {
                if (!VceEnergy.consume(be.energyStorage, fePerTick)) {
                    be.stopSimulation("NO POWER");
                    return;
                }
            }
        }

        // 3. シミュレーション進捗更新
        SimulationEngine.RunningSimulation sim = be.runningSim;
        if (be.simState == SimState.SIMULATING && sim != null) {
            int pct = sim.getProgressPercent();
            if (pct != be.progressPercent) {
                be.progressPercent = pct;
                be.statusText = "SIM " + pct + "% " + sim.getSide() + "x" + sim.getSide();
                changed = true;
            }
        }

        // 4. pending -> stored への書き込み（Storage 容量・I/O 速度に従う）
        if (be.simState == SimState.WRITING) {
            changed |= be.tickWritingPhase();
        }

        // 5. 自動モード: 待機中に JobCard が入っていたら自動起動
        boolean nowCanStart = be.canStartSimulation();
        if (be.autoMode && nowCanStart) {
            be.startSimulation();
            return;
        }
        if (nowCanStart != be.lastSyncedCanStart) {
            be.lastSyncedCanStart = nowCanStart;
            changed = true;
        }

        if (changed) {
            be.sync();
        }
    }

    private boolean tickWritingPhase() {
        PartDriveBlockEntity drive = getDrive();
        if (drive != null) {
            SimulationEngine.Specs specs = SimulationEngine.computeSpecs(drive.getAllParts());
            cachedStorageCap = specs.storageCap();
            cachedStorageIo = specs.storageIo();
        }

        long ioBudget = Math.max(0L, cachedStorageIo);
        BigInteger cap = cachedStorageCap.signum() > 0 ? cachedStorageCap : BigInteger.ZERO;
        BigInteger currentUnits = totalStoredUnits();

        if (cap.signum() <= 0 || currentUnits.compareTo(cap) >= 0) {
            storageOverflow = true;
            pendingBlocks.clear();
            pendingFluids.clear();
            totalPendingBlocks = BigInteger.ZERO;
            totalPendingFluids = BigInteger.ZERO;
            finishWritingPhase(SimState.STORAGE_FULL, "STORAGE FULL");
            return true;
        }

        if (ioBudget <= 0L) {
            storageOverflow = true;
            pendingBlocks.clear();
            pendingFluids.clear();
            totalPendingBlocks = BigInteger.ZERO;
            totalPendingFluids = BigInteger.ZERO;
            finishWritingPhase(SimState.STORAGE_FULL, "NO STORAGE IO");
            return true;
        }

        BigInteger remainingCap = cap.subtract(currentUnits);
        BigInteger budget = remainingCap.min(BigInteger.valueOf(ioBudget));

        // ブロックを転送
        Iterator<Map.Entry<Block, BigInteger>> blockIt = pendingBlocks.entrySet().iterator();
        while (blockIt.hasNext() && budget.signum() > 0) {
            Map.Entry<Block, BigInteger> entry = blockIt.next();
            BigInteger move = entry.getValue().min(budget);
            if (move.signum() <= 0) continue;
            storedBlocks.merge(entry.getKey(), move, BigInteger::add);
            totalStoredBlocks = totalStoredBlocks.add(move);
            totalPendingBlocks = totalPendingBlocks.subtract(move).max(BigInteger.ZERO);
            budget = budget.subtract(move);
            blockListDirty = true;
            if (move.compareTo(entry.getValue()) >= 0) {
                blockIt.remove();
            } else {
                entry.setValue(entry.getValue().subtract(move));
            }
        }

        // 液体を転送（1ソース = 1000mB = 1block 換算）
        if (budget.signum() > 0 && !pendingFluids.isEmpty()) {
            Iterator<Map.Entry<Fluid, BigInteger>> fluidIt = pendingFluids.entrySet().iterator();
            while (fluidIt.hasNext() && budget.signum() > 0) {
                Map.Entry<Fluid, BigInteger> entry = fluidIt.next();
                BigInteger move = entry.getValue().min(budget);
                if (move.signum() <= 0) continue;
                storedFluids.merge(entry.getKey(), move, BigInteger::add);
                totalStoredFluids = totalStoredFluids.add(move);
                totalPendingFluids = totalPendingFluids.subtract(move).max(BigInteger.ZERO);
                budget = budget.subtract(move);
                fluidListDirty = true;
                if (move.compareTo(entry.getValue()) >= 0) {
                    fluidIt.remove();
                } else {
                    entry.setValue(entry.getValue().subtract(move));
                }
            }
        }

        if (pendingBlocks.isEmpty() && pendingFluids.isEmpty()) {
            totalPendingBlocks = BigInteger.ZERO;
            totalPendingFluids = BigInteger.ZERO;
            finishWritingPhase(SimState.DONE, "DONE (" + lastElapsedMs + "ms)");
            return true;
        }
        if (totalStoredUnits().compareTo(cap) >= 0) {
            storageOverflow = true;
            pendingBlocks.clear();
            pendingFluids.clear();
            totalPendingBlocks = BigInteger.ZERO;
            totalPendingFluids = BigInteger.ZERO;
            finishWritingPhase(SimState.STORAGE_FULL, "STORAGE FULL");
            return true;
        }
        return true;
    }

    private void finishWritingPhase(SimState endState, String text) {
        returnActiveCardAsShredded();
        simState = endState;
        cachedTotalWatt = 0L;
        currentFePerTick = 0L;
        statusText = text;
        updateDriveLock();
    }

    // --- ExportBus からの取り出し（BigInteger -> int、液体は 1000mB 区切り） ---

    public boolean hasStoredOutput() {
        return totalStoredBlocks.signum() > 0 || totalStoredFluids.signum() > 0;
    }

    public List<Map.Entry<Block, BigInteger>> getStoredBlockList() {
        if (blockListDirty) {
            cachedBlockList = storedBlocks.entrySet().stream()
                    .filter(e -> e.getValue().signum() > 0)
                    .sorted((a, b) -> b.getValue().compareTo(a.getValue()))
                    .toList();
            blockListDirty = false;
        }
        return cachedBlockList;
    }

    public List<Map.Entry<Fluid, BigInteger>> getStoredFluidList() {
        if (fluidListDirty) {
            cachedFluidList = storedFluids.entrySet().stream()
                    .filter(e -> e.getValue().signum() > 0)
                    .sorted((a, b) -> b.getValue().compareTo(a.getValue()))
                    .toList();
            fluidListDirty = false;
        }
        return cachedFluidList;
    }

    public ItemStack extractBlock(Block block, int maxAmount, boolean simulate) {
        if (maxAmount <= 0) return ItemStack.EMPTY;
        BigInteger stored = storedBlocks.getOrDefault(block, BigInteger.ZERO);
        if (stored.signum() <= 0) return ItemStack.EMPTY;
        Item item = block.asItem();
        if (item == Items.AIR) return ItemStack.EMPTY;

        int extract = stored.min(BigInteger.valueOf(maxAmount)).intValue();
        if (extract <= 0) return ItemStack.EMPTY;
        if (!simulate) {
            BigInteger remain = stored.subtract(BigInteger.valueOf(extract));
            if (remain.signum() <= 0) {
                storedBlocks.remove(block);
            } else {
                storedBlocks.put(block, remain);
            }
            totalStoredBlocks = totalStoredBlocks.subtract(BigInteger.valueOf(extract)).max(BigInteger.ZERO);
            blockListDirty = true;
            requestThrottledSync();
        }
        return new ItemStack(item, extract);
    }

    /**
     * 液体を 1000mB 区切りでのみ取り出す（1000mB 未満の要求は無駄にソースを消費しないよう EMPTY を返す）。
     */
    public FluidStack extractFluid(Fluid fluid, int maxMb, boolean simulate) {
        if (maxMb < MB_PER_SOURCE) return FluidStack.EMPTY;
        BigInteger storedSources = storedFluids.getOrDefault(fluid, BigInteger.ZERO);
        if (storedSources.signum() <= 0) return FluidStack.EMPTY;

        int maxSources = Math.min(maxMb / MB_PER_SOURCE, MAX_EXPORT_FLUID_SOURCES);
        int extractSources = storedSources.min(BigInteger.valueOf(maxSources)).intValue();
        if (extractSources <= 0) return FluidStack.EMPTY;

        if (!simulate) {
            BigInteger remain = storedSources.subtract(BigInteger.valueOf(extractSources));
            if (remain.signum() <= 0) {
                storedFluids.remove(fluid);
            } else {
                storedFluids.put(fluid, remain);
            }
            totalStoredFluids = totalStoredFluids.subtract(BigInteger.valueOf(extractSources)).max(BigInteger.ZERO);
            fluidListDirty = true;
            requestThrottledSync();
        }
        return new FluidStack(fluid, extractSources * MB_PER_SOURCE);
    }

    // --- ゲッター（UI / 表示用） ---

    public SimState getSimState() { return simState; }
    public String getStatusText() { return statusText; }
    public boolean isAutoMode() { return autoMode; }
    public long getLastElapsedMs() { return lastElapsedMs; }
    public long getLastUsedSeed() { return lastUsedSeed; }
    public int getLastCenterChunkX() { return lastCenterChunkX; }
    public int getLastCenterChunkZ() { return lastCenterChunkZ; }
    public int getSimSide() { return simSide; }
    public int getPreviewSide() { return previewSide; }
    public int getProgressPercent() { return progressPercent; }
    public long getCurrentFePerTick() { return currentFePerTick; }
    public long getPreviewFePerTick() { return previewFePerTick; }
    public boolean isStorageOverflow() { return storageOverflow; }
    public BigInteger getCachedStorageCap() { return cachedStorageCap; }
    public BigInteger getTotalStoredBlocks() { return totalStoredBlocks; }
    public BigInteger getTotalStoredFluids() { return totalStoredFluids; }
    public BigInteger getTotalPendingBlocks() { return totalPendingBlocks; }
    public BigInteger getTotalPendingFluids() { return totalPendingFluids; }
    public long getEnergyStored() { return energyStorage.getEnergyStored(); }
    public long getMaxEnergyStored() { return energyStorage.getMaxEnergyStored(); }
    public void setEnergyFull() {
        energyStorage.setEnergy(ENERGY_CAPACITY);
        sync();
    }
    public Map<Block, BigInteger> getStoredBlocks() { return storedBlocks; }
    public Map<Fluid, BigInteger> getStoredFluids() { return storedFluids; }

    public BigInteger totalStoredUnits() {
        return totalStoredBlocks.add(totalStoredFluids);
    }

    // --- Capability（Forge Energy: 充電専用、内部 Long.MAX_VALUE） ---

    @Override
    public void onLoad() {
        super.onLoad();
        energyCap = LazyOptional.of(() -> energyWrapper);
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
    public void invalidateCaps() {
        super.invalidateCaps();
        energyCap.invalidate();
    }

    @Override
    public void setRemoved() {
        if (level instanceof ServerLevel serverLevel) {
            VceTickManager.unregister(serverLevel, this);
        }
        if (level != null && !level.isClientSide && formed) {
            handleStructureBroken();
        }
        super.setRemoved();
    }

    @Override
    public @NotNull <T> LazyOptional<T> getCapability(@NotNull Capability<T> cap, @Nullable Direction side) {
        if (cap == ForgeCapabilities.ENERGY) {
            return energyCap.cast();
        }
        return super.getCapability(cap, side);
    }

    // --- 同期 & NBT永続化（サーバーは全件保存、クライアント同期は上位のみ） ---

    private void syncLight() {
        setChanged();
    }

    private void requestThrottledSync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            if (lastSyncGameTime != level.getGameTime()) {
                sync();
            } else {
                syncPending = true;
            }
        }
    }

    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            lastSyncGameTime = level.getGameTime();
            syncPending = false;
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    private void writeCommonState(CompoundTag tag) {
        tag.putBoolean("Formed", formed);
        tag.putString("SimState", simState.name());
        tag.putString("Status", statusText);
        tag.putBoolean("AutoMode", autoMode);
        tag.putLong("Elapsed", lastElapsedMs);
        tag.putLong("ActiveSeed", activeSeed);
        tag.putInt("ActiveCenterX", activeCenterX);
        tag.putInt("ActiveCenterZ", activeCenterZ);
        tag.putBoolean("HasActiveCard", hasActiveJobCard);
        tag.putLong("LastUsedSeed", lastUsedSeed);
        tag.putInt("LastCenterX", lastCenterChunkX);
        tag.putInt("LastCenterZ", lastCenterChunkZ);
        tag.putInt("SimSide", simSide);
        tag.putInt("PreviewSide", previewSide);
        tag.putInt("Progress", progressPercent);
        tag.putLong("FePerTick", currentFePerTick);
        tag.putLong("PreviewFePerTick", previewFePerTick);
        tag.putLong("TotalWatt", cachedTotalWatt);
        tag.putBoolean("Overflow", storageOverflow);
        tag.putString("StorageCap", cachedStorageCap.toString());
        tag.putLong("StorageIo", cachedStorageIo);
        tag.putString("TotalStoredBlocks", totalStoredBlocks.toString());
        tag.putString("TotalStoredFluids", totalStoredFluids.toString());
        tag.putString("TotalPendingBlocks", totalPendingBlocks.toString());
        tag.putString("TotalPendingFluids", totalPendingFluids.toString());
        tag.putBoolean("FluidsAsSources", true);
        energyStorage.save(tag);
    }

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        writeCommonState(tag);
        tag.putBoolean("CanStart", canStartSimulation());

        CompoundTag topBlocks = new CompoundTag();
        storedBlocks.entrySet().stream()
                .filter(e -> e.getValue().signum() > 0)
                .sorted((a, b) -> b.getValue().compareTo(a.getValue()))
                .limit(MAX_SYNC_BLOCKS)
                .forEach(e -> {
                    ResourceLocation key = ForgeRegistries.BLOCKS.getKey(e.getKey());
                    if (key != null) topBlocks.putString(key.toString(), e.getValue().toString());
                });
        tag.put("TopStored", topBlocks);

        CompoundTag topFluids = new CompoundTag();
        storedFluids.entrySet().stream()
                .filter(e -> e.getValue().signum() > 0)
                .sorted((a, b) -> b.getValue().compareTo(a.getValue()))
                .limit(MAX_SYNC_FLUIDS)
                .forEach(e -> {
                    ResourceLocation key = ForgeRegistries.FLUIDS.getKey(e.getKey());
                    if (key != null) topFluids.putString(key.toString(), e.getValue().toString());
                });
        tag.put("TopFluids", topFluids);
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
        writeCommonState(tag);

        tag.put("StoredBlocks", serializeBlockMap(storedBlocks));
        tag.put("StoredFluids", serializeFluidMap(storedFluids));
        tag.put("PendingBlocks", serializeBlockMap(pendingBlocks));
        tag.put("PendingFluids", serializeFluidMap(pendingFluids));

        ListTag shreddedList = new ListTag();
        for (ItemStack s : pendingShredded) {
            shreddedList.add(s.save(new CompoundTag()));
        }
        tag.put("PendingShredded", shreddedList);
    }

    @Override
    public void load(@NotNull CompoundTag tag) {
        super.load(tag);
        formed = tag.getBoolean("Formed");
        try {
            simState = SimState.valueOf(tag.getString("SimState"));
        } catch (IllegalArgumentException e) {
            simState = SimState.IDLE;
        }
        statusText = tag.getString("Status");
        autoMode = tag.getBoolean("AutoMode");
        lastElapsedMs = tag.getLong("Elapsed");
        activeSeed = tag.getLong("ActiveSeed");
        activeCenterX = tag.getInt("ActiveCenterX");
        activeCenterZ = tag.getInt("ActiveCenterZ");
        hasActiveJobCard = tag.getBoolean("HasActiveCard");
        lastUsedSeed = tag.getLong("LastUsedSeed");
        lastCenterChunkX = tag.getInt("LastCenterX");
        lastCenterChunkZ = tag.getInt("LastCenterZ");
        simSide = tag.getInt("SimSide");
        previewSide = tag.contains("PreviewSide") ? Math.max(1, tag.getInt("PreviewSide")) : 1;
        progressPercent = tag.getInt("Progress");
        currentFePerTick = tag.getLong("FePerTick");
        previewFePerTick = tag.getLong("PreviewFePerTick");
        cachedTotalWatt = tag.getLong("TotalWatt");
        storageOverflow = tag.getBoolean("Overflow");
        if (tag.contains("StorageCap", Tag.TAG_STRING)) {
            try {
                cachedStorageCap = new BigInteger(tag.getString("StorageCap"));
            } catch (NumberFormatException e) {
                cachedStorageCap = BigInteger.ZERO;
            }
        } else {
            cachedStorageCap = BigInteger.valueOf(Math.max(0L, tag.getLong("StorageCap")));
        }
        cachedStorageIo = tag.getLong("StorageIo");
        boolean fluidsAsSources = tag.getBoolean("FluidsAsSources");
        totalStoredBlocks = readBigInt(tag, "TotalStoredBlocks");
        totalStoredFluids = fluidsAsSources
                ? readBigInt(tag, "TotalStoredFluids")
                : readBigInt(tag, "TotalStoredFluidsMb").divide(BigInteger.valueOf(MB_PER_SOURCE));
        totalPendingBlocks = readBigInt(tag, "TotalPendingBlocks");
        totalPendingFluids = fluidsAsSources
                ? readBigInt(tag, "TotalPendingFluids")
                : readBigInt(tag, "TotalPendingFluidsMb").divide(BigInteger.valueOf(MB_PER_SOURCE));
        energyStorage.load(tag);

        if (tag.contains("CanStart")) {
            clientCanStart = tag.getBoolean("CanStart");
        }

        if (tag.contains("StoredBlocks")) {
            storedBlocks.clear();
            deserializeBlockMap(tag.getCompound("StoredBlocks"), storedBlocks);
            totalStoredBlocks = sumValues(storedBlocks);
            blockListDirty = true;
        } else if (tag.contains("TopStored")) {
            storedBlocks.clear();
            deserializeBlockMap(tag.getCompound("TopStored"), storedBlocks);
            blockListDirty = true;
        }

        if (tag.contains("StoredFluids")) {
            storedFluids.clear();
            deserializeFluidMap(tag.getCompound("StoredFluids"), storedFluids, fluidsAsSources);
            totalStoredFluids = sumValues(storedFluids);
            fluidListDirty = true;
        } else if (tag.contains("TopFluids")) {
            storedFluids.clear();
            deserializeFluidMap(tag.getCompound("TopFluids"), storedFluids, fluidsAsSources);
            fluidListDirty = true;
        }

        if (tag.contains("PendingBlocks")) {
            pendingBlocks.clear();
            deserializeBlockMap(tag.getCompound("PendingBlocks"), pendingBlocks);
            totalPendingBlocks = sumValues(pendingBlocks);
        }

        if (tag.contains("PendingFluids")) {
            pendingFluids.clear();
            deserializeFluidMap(tag.getCompound("PendingFluids"), pendingFluids, fluidsAsSources);
            totalPendingFluids = sumValues(pendingFluids);
        }

        if (tag.contains("PendingShredded")) {
            pendingShredded.clear();
            ListTag list = tag.getList("PendingShredded", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                ItemStack s = ItemStack.of(list.getCompound(i));
                if (!s.isEmpty()) pendingShredded.addLast(s);
            }
        }
    }

    private static BigInteger readBigInt(CompoundTag tag, String key) {
        if (!tag.contains(key)) return BigInteger.ZERO;
        if (tag.getTagType(key) == Tag.TAG_STRING) {
            try {
                BigInteger v = new BigInteger(tag.getString(key));
                return v.signum() > 0 ? v : BigInteger.ZERO;
            } catch (NumberFormatException e) {
                return BigInteger.ZERO;
            }
        }
        return BigInteger.valueOf(Math.max(0L, tag.getLong(key)));
    }

    private static BigInteger readBigIntEntry(CompoundTag in, String key) {
        if (in.getTagType(key) == Tag.TAG_STRING) {
            try {
                BigInteger v = new BigInteger(in.getString(key));
                return v.signum() > 0 ? v : BigInteger.ZERO;
            } catch (NumberFormatException e) {
                return BigInteger.ZERO;
            }
        }
        return BigInteger.valueOf(Math.max(0L, in.getLong(key)));
    }

    private static CompoundTag serializeBlockMap(Map<Block, BigInteger> map) {
        CompoundTag out = new CompoundTag();
        for (Map.Entry<Block, BigInteger> e : map.entrySet()) {
            if (e.getValue().signum() <= 0) continue;
            ResourceLocation key = ForgeRegistries.BLOCKS.getKey(e.getKey());
            if (key != null) out.putString(key.toString(), e.getValue().toString());
        }
        return out;
    }

    private static void deserializeBlockMap(CompoundTag in, Map<Block, BigInteger> out) {
        for (String key : in.getAllKeys()) {
            ResourceLocation rl = ResourceLocation.tryParse(key);
            Block b = rl != null ? ForgeRegistries.BLOCKS.getValue(rl) : null;
            if (b != null) {
                BigInteger v = readBigIntEntry(in, key);
                if (v.signum() > 0) out.put(b, v);
            }
        }
    }

    private static CompoundTag serializeFluidMap(Map<Fluid, BigInteger> map) {
        CompoundTag out = new CompoundTag();
        for (Map.Entry<Fluid, BigInteger> e : map.entrySet()) {
            if (e.getValue().signum() <= 0) continue;
            ResourceLocation key = ForgeRegistries.FLUIDS.getKey(e.getKey());
            if (key != null) out.putString(key.toString(), e.getValue().toString());
        }
        return out;
    }

    private static void deserializeFluidMap(CompoundTag in, Map<Fluid, BigInteger> out, boolean asSources) {
        BigInteger div = BigInteger.valueOf(MB_PER_SOURCE);
        for (String key : in.getAllKeys()) {
            ResourceLocation rl = ResourceLocation.tryParse(key);
            Fluid f = rl != null ? ForgeRegistries.FLUIDS.getValue(rl) : null;
            if (f != null) {
                BigInteger v = readBigIntEntry(in, key);
                if (!asSources) {
                    v = v.divide(div);
                }
                if (v.signum() > 0) out.put(f, v);
            }
        }
    }

    private static BigInteger sumValues(Map<?, BigInteger> map) {
        BigInteger total = BigInteger.ZERO;
        for (BigInteger v : map.values()) {
            if (v != null && v.signum() > 0) {
                total = total.add(v);
            }
        }
        return total;
    }
}
