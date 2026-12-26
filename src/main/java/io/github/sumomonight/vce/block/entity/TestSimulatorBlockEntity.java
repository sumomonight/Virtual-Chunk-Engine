package io.github.sumomonight.vce.block.entity;

import io.github.sumomonight.vce.VCEConfig;
import io.github.sumomonight.vce.energy.LongEnergyStorage;
import io.github.sumomonight.vce.item.ModItems;
import io.github.sumomonight.vce.menu.TestSimulatorMenu;
import io.github.sumomonight.vce.simulation.SimulationEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

public class TestSimulatorBlockEntity extends BlockEntity implements MenuProvider, VceTickable {

    /** 常時満タンを維持するテスト用FEストレージ */
    private static final long ENERGY_CAPACITY = Long.MAX_VALUE;
    private final LongEnergyStorage energyStorage = new LongEnergyStorage(ENERGY_CAPACITY);

    /** 各パーツの最大搭載数(adjustCount の上限) */
    private static final int MAX_PART_COUNT = SimulationEngine.MAX_PART_COUNT;

    // 選択中のインデックス (0〜15 = Tier 1〜16) と 個数 (0〜8)
    // [0]=CPU, [1]=GPU, [2]=RAM, [3]=Storage
    private final int[] selectedTierIdx = new int[]{0, 0, 0, 0};
    private final int[] selectedCount = new int[]{1, 1, 1, 1};

    // --- シミュレーション用シード・中央座標設定 ---
    private boolean useCustomSeed = false;
    private long customSeed = 0L;
    private boolean useCustomCenter = false;
    private int centerChunkX = 0;
    private int centerChunkZ = 0;

    private final ConcurrentLinkedQueue<SimulationEngine.SimResult> resultQueue = new ConcurrentLinkedQueue<>();

    // シミュレーション状態
    private boolean isRunning = false;
    private String statusText = "IDLE";
    private long lastElapsedMs = 0;
    private long lastUsedSeed = 0L;
    private int lastCenterChunkX = 0;
    private int lastCenterChunkZ = 0;

    // 進捗管理(保存しない。サーバー側のみで使う)
    private final AtomicLong runSeq = new AtomicLong(0);
    @Nullable
    private volatile SimulationEngine.RunningSimulation runningSim = null;
    private int lastShownPercent = -1;
    private transient long lastTickGameTime = Long.MIN_VALUE;

    // Storage 仮想バッファ & I/O 転送用（BigInteger 管理）
    private final Map<Block, BigInteger> pendingBuffer = new HashMap<>(); // 解析済み・Storage書き込み待ち
    private final Map<Block, BigInteger> storedCounts = new HashMap<>();  // Storageに書き込み済み
    private BigInteger totalPending = BigInteger.ZERO;
    private BigInteger totalStored = BigInteger.ZERO;
    private BigInteger totalFluidsStored = BigInteger.ZERO;
    private BigInteger pendingFluids = BigInteger.ZERO;
    private boolean storageOverflow = false;

    public TestSimulatorBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.TEST_SIMULATOR.get(), pos, state);
        energyStorage.setEnergy(Long.MAX_VALUE);
    }

    @Override
    public Component getDisplayName() {
        return Component.literal("VCE Test Terminal");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
        return new TestSimulatorMenu(id, inv, this);
    }

    // --- シード・中央座標のセッター / ゲッター ---
    public void setCustomSeed(@Nullable Long seed) {
        if (seed == null) {
            this.useCustomSeed = false;
            this.customSeed = 0L;
        } else {
            this.useCustomSeed = true;
            this.customSeed = seed;
        }
        sync();
    }

    public void setCustomCenter(@Nullable Integer chunkX, @Nullable Integer chunkZ) {
        if (chunkX == null || chunkZ == null) {
            this.useCustomCenter = false;
            this.centerChunkX = 0;
            this.centerChunkZ = 0;
        } else {
            this.useCustomCenter = true;
            this.centerChunkX = chunkX;
            this.centerChunkZ = chunkZ;
        }
        sync();
    }

    public boolean isUseCustomSeed() { return useCustomSeed; }
    public long getCustomSeed() { return customSeed; }
    public boolean isUseCustomCenter() { return useCustomCenter; }
    public int getCenterChunkX() { return centerChunkX; }
    public int getCenterChunkZ() { return centerChunkZ; }
    public long getLastUsedSeed() { return lastUsedSeed; }
    public int getLastCenterChunkX() { return lastCenterChunkX; }
    public int getLastCenterChunkZ() { return lastCenterChunkZ; }

    // --- GUIボタンからの操作受け口 ---
    public void adjustTier(int category, int delta) {
        int max = 16; // 16ティア固定
        selectedTierIdx[category] = Math.floorMod(selectedTierIdx[category] + delta, max);
        sync();
    }

    public void adjustCount(int category, int delta) {
        selectedCount[category] = Math.max(0, Math.min(MAX_PART_COUNT, selectedCount[category] + delta));
        sync();
    }

    public int getTierIdx(int category) { return selectedTierIdx[category]; }
    public int getCount(int category) { return selectedCount[category]; }
    public boolean isRunning() { return isRunning; }
    public String getStatusText() { return statusText; }
    public BigInteger getTotalStored() { return totalStored; }
    public BigInteger getTotalPending() { return totalPending; }
    public BigInteger getTotalFluidsStored() { return totalFluidsStored; }
    public long getLastElapsedMs() { return lastElapsedMs; }
    public boolean isStorageOverflow() { return storageOverflow; }
    public Map<Block, BigInteger> getStoredCounts() { return storedCounts; }

    // --- Long FE (常時 Long.MAX_VALUE を保持) ---
    public long getEnergyStored() {
        return energyStorage.getEnergyStored();
    }

    public long getMaxEnergyStored() {
        return energyStorage.getMaxEnergyStored();
    }

    public long getRemainingEnergyCapacity() {
        return energyStorage.getRemainingCapacity();
    }

    /** 外部からの充電は受け付けない。常時満タンのため不要。 */
    public long receiveEnergy(long amount) {
        return 0L;
    }

    /**
     * FEを消費した扱いにするが、テスト端末は無限電源なので残量は減らさない。
     * Long.MAX_VALUE を超える値は long では表現できないため、負数は拒否する。
     */
    public long extractEnergy(long amount) {
        return amount > 0 ? amount : 0L;
    }

    public boolean consumeEnergy(long amount) {
        return amount >= 0;
    }

    private void restoreInfiniteEnergy() {
        if (energyStorage.getEnergyStored() != Long.MAX_VALUE) {
            energyStorage.setEnergy(Long.MAX_VALUE);
        }
    }

    public void clearStorage() {
        pendingBuffer.clear();
        storedCounts.clear();
        totalPending = BigInteger.ZERO;
        totalStored = BigInteger.ZERO;
        pendingFluids = BigInteger.ZERO;
        totalFluidsStored = BigInteger.ZERO;
        storageOverflow = false;
        statusText = "CLEARED";
        sync();
    }

    // --- 選択中パーツからスペック計算（SimulationEngine へ委譲） ---
    public Specs calculateSpecs() {
        List<ItemStack> stacks = new ArrayList<>();
        if (selectedCount[0] > 0 && selectedTierIdx[0] < ModItems.CPU_PARTS.size()) {
            stacks.add(new ItemStack(ModItems.CPU_PARTS.get(selectedTierIdx[0]).get(), selectedCount[0]));
        }
        if (selectedCount[1] > 0 && selectedTierIdx[1] < ModItems.GPU_PARTS.size()) {
            stacks.add(new ItemStack(ModItems.GPU_PARTS.get(selectedTierIdx[1]).get(), selectedCount[1]));
        }
        if (selectedCount[2] > 0 && selectedTierIdx[2] < ModItems.RAM_PARTS.size()) {
            stacks.add(new ItemStack(ModItems.RAM_PARTS.get(selectedTierIdx[2]).get(), selectedCount[2]));
        }
        if (selectedCount[3] > 0 && selectedTierIdx[3] < ModItems.STORAGE_PARTS.size()) {
            stacks.add(new ItemStack(ModItems.STORAGE_PARTS.get(selectedTierIdx[3]).get(), selectedCount[3]));
        }
        SimulationEngine.Specs s = SimulationEngine.computeSpecs(stacks);
        return new Specs(s.cpuCores(), s.cpuThreads(), s.maxCpuGhz(), s.cpuPower(),
                s.gpuVram(), s.gpuCores(), s.maxGpuMhz(), s.gpuPower(),
                s.ram(), s.storageCap(), s.storageIo(),
                s.cpuWatt(), s.gpuWatt(), s.ramWatt(), s.storageWatt(), s.totalWatt());
    }

    private SimulationEngine.Specs calculateEngineSpecs() {
        List<ItemStack> stacks = new ArrayList<>();
        if (selectedCount[0] > 0 && selectedTierIdx[0] < ModItems.CPU_PARTS.size()) {
            stacks.add(new ItemStack(ModItems.CPU_PARTS.get(selectedTierIdx[0]).get(), selectedCount[0]));
        }
        if (selectedCount[1] > 0 && selectedTierIdx[1] < ModItems.GPU_PARTS.size()) {
            stacks.add(new ItemStack(ModItems.GPU_PARTS.get(selectedTierIdx[1]).get(), selectedCount[1]));
        }
        if (selectedCount[2] > 0 && selectedTierIdx[2] < ModItems.RAM_PARTS.size()) {
            stacks.add(new ItemStack(ModItems.RAM_PARTS.get(selectedTierIdx[2]).get(), selectedCount[2]));
        }
        if (selectedCount[3] > 0 && selectedTierIdx[3] < ModItems.STORAGE_PARTS.size()) {
            stacks.add(new ItemStack(ModItems.STORAGE_PARTS.get(selectedTierIdx[3]).get(), selectedCount[3]));
        }
        return SimulationEngine.computeSpecs(stacks);
    }

    // --- シミュレーション開始（SimulationEngine 経由でワールド共有プールに投入） ---
    public void startSimulation() {
        if (isRunning || runningSim != null || !(this.level instanceof ServerLevel serverLevel)) return;

        SimulationEngine.Specs specs = calculateEngineSpecs();
        int side = SimulationEngine.computeSide(specs);

        Random rng = new Random();
        final long seed = useCustomSeed ? customSeed : rng.nextLong();
        final int cX = useCustomCenter ? centerChunkX : (rng.nextInt(200_000) - 100_000);
        final int cZ = useCustomCenter ? centerChunkZ : (rng.nextInt(200_000) - 100_000);

        lastUsedSeed = seed;
        lastCenterChunkX = cX;
        lastCenterChunkZ = cZ;

        long runId = runSeq.incrementAndGet();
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
            statusText = "UNSUPPORTED GEN";
            sync();
            return;
        }

        runningSim = sim;
        lastShownPercent = 0;
        isRunning = true;
        storageOverflow = false;
        statusText = "SIM 0% " + side + "x" + side;
        sync();
    }

    @Override
    public void vceServerTick(ServerLevel serverLevel) {
        tick(serverLevel, worldPosition, getBlockState(), this);
    }

    @Override
    public void onLoad() {
        super.onLoad();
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

    // --- 毎Tick：進捗反映 & 結果回収 & Storage の I/O 速度で流し込み ---
    public static void tick(Level level, BlockPos pos, BlockState state, TestSimulatorBlockEntity be) {
        if (level.isClientSide) return;
        // BlockEntity加速系mod（TIAB / ProjectE / Torcherino 等）対策: 1 gameTick に 1 回のみ実行
        long gameTime = level.getGameTime();
        if (be.lastTickGameTime == gameTime) return;
        be.lastTickGameTime = gameTime;

        be.restoreInfiniteEnergy();
        boolean changed = false;

        // 1. 非同期スキャン結果の回収 -> pendingBuffer へ
        SimulationEngine.SimResult result;
        while ((result = be.resultQueue.poll()) != null) {
            be.runningSim = null;
            be.isRunning = false;
            be.lastElapsedMs = result.elapsedMs();
            if (result.cancelled()) {
                be.statusText = "STOPPED";
                changed = true;
                continue;
            }
            if (result.error() != null) {
                be.statusText = "SIM ERROR (see log)";
                changed = true;
                continue;
            }
            result.counts().forEach((b, cnt) -> be.pendingBuffer.merge(b, BigInteger.valueOf(cnt), BigInteger::add));
            be.totalPending = be.totalPending.add(BigInteger.valueOf(result.totalBlocks()));
            be.pendingFluids = be.pendingFluids.add(BigInteger.valueOf(result.totalFluids()));
            be.statusText = "WRITING TO STORAGE...";
            changed = true;
        }

        // 1.5 ワールド再読込などでタスクが消えたまま isRunning が残っていたら戻す
        if (be.isRunning && be.runningSim == null) {
            be.isRunning = false;
            be.statusText = "IDLE";
            changed = true;
        }

        // 1.6 実行中は進捗(%)をステータスに反映(%が変わったときだけ同期)
        SimulationEngine.RunningSimulation sim = be.runningSim;
        if (be.isRunning && sim != null) {
            int pct = sim.getProgressPercent();
            if (pct != be.lastShownPercent) {
                be.lastShownPercent = pct;
                be.statusText = "SIM " + pct + "% " + sim.getSide() + "x" + sim.getSide();
                changed = true;
            }
        }

        // 2. Storage の ioSpeed と capacity に従って流し込み
        if (be.totalPending.signum() > 0 || be.pendingFluids.signum() > 0) {
            Specs specs = be.calculateSpecs();
            long ioBudget = Math.max(0, specs.storageIo());
            BigInteger cap = specs.storageCap();
            BigInteger used = be.totalStored.add(be.totalFluidsStored);

            if (cap.signum() <= 0 || used.compareTo(cap) >= 0) {
                be.storageOverflow = true;
                be.statusText = "STORAGE FULL";
                changed = true;
            } else if (ioBudget > 0) {
                BigInteger remainingCap = cap.subtract(used);
                BigInteger budget = remainingCap.min(BigInteger.valueOf(ioBudget));

                // ブロックを I/O 枠の分だけ転送
                var it = be.pendingBuffer.entrySet().iterator();
                while (it.hasNext() && budget.signum() > 0) {
                    var entry = it.next();
                    BigInteger move = entry.getValue().min(budget);
                    be.storedCounts.merge(entry.getKey(), move, BigInteger::add);
                    be.totalStored = be.totalStored.add(move);
                    be.totalPending = be.totalPending.subtract(move).max(BigInteger.ZERO);
                    budget = budget.subtract(move);
                    if (move.compareTo(entry.getValue()) >= 0) {
                        it.remove();
                    } else {
                        entry.setValue(entry.getValue().subtract(move));
                    }
                }

                // 液体ソースも残りの枠で転送
                if (budget.signum() > 0 && be.pendingFluids.signum() > 0) {
                    BigInteger moveF = be.pendingFluids.min(budget);
                    be.totalFluidsStored = be.totalFluidsStored.add(moveF);
                    be.pendingFluids = be.pendingFluids.subtract(moveF).max(BigInteger.ZERO);
                }

                if (be.totalPending.signum() == 0 && be.pendingFluids.signum() == 0) {
                    be.statusText = "DONE (" + be.lastElapsedMs + "ms)";
                } else if (be.totalStored.add(be.totalFluidsStored).compareTo(cap) >= 0) {
                    be.storageOverflow = true;
                    be.statusText = "STORAGE FULL";
                }
                changed = true;
            }
        }

        if (changed) {
            be.sync();
        }
    }

    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    // --- 同期パケット ---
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

    // --- NBT保存 / 同期データ ---
    @Override
    protected void saveAdditional(@NotNull CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putIntArray("TierIdx", selectedTierIdx);
        tag.putIntArray("Count", selectedCount);
        tag.putBoolean("UseCustomSeed", useCustomSeed);
        tag.putLong("CustomSeed", customSeed);
        tag.putBoolean("UseCustomCenter", useCustomCenter);
        tag.putInt("CenterChunkX", centerChunkX);
        tag.putInt("CenterChunkZ", centerChunkZ);
        tag.putLong("LastUsedSeed", lastUsedSeed);
        tag.putInt("LastCenterX", lastCenterChunkX);
        tag.putInt("LastCenterZ", lastCenterChunkZ);

        tag.putBoolean("Running", isRunning);
        tag.putString("Status", statusText);
        tag.putLong("Elapsed", lastElapsedMs);
        tag.putString("TotalStored", totalStored.toString());
        tag.putString("TotalPending", totalPending.toString());
        tag.putString("FluidsStored", totalFluidsStored.toString());
        tag.putBoolean("Overflow", storageOverflow);
        energyStorage.save(tag);

        // 上位120件まで同期（MEターミナルのスクロール確認用）
        CompoundTag topTag = new CompoundTag();
        storedCounts.entrySet().stream()
                .sorted((a, b) -> b.getValue().compareTo(a.getValue()))
                .limit(120)
                .forEach(e -> {
                    ResourceLocation key = ForgeRegistries.BLOCKS.getKey(e.getKey());
                    if (key != null) topTag.putString(key.toString(), e.getValue().toString());
                });
        tag.put("TopStored", topTag);
    }

    @Override
    public void load(@NotNull CompoundTag tag) {
        super.load(tag);
        energyStorage.load(tag);
        energyStorage.setEnergy(Long.MAX_VALUE);
        if (tag.contains("TierIdx")) {
            int[] arr = tag.getIntArray("TierIdx");
            System.arraycopy(arr, 0, selectedTierIdx, 0, Math.min(4, arr.length));
        }
        if (tag.contains("Count")) {
            int[] arr = tag.getIntArray("Count");
            System.arraycopy(arr, 0, selectedCount, 0, Math.min(4, arr.length));
        }
        useCustomSeed = tag.getBoolean("UseCustomSeed");
        customSeed = tag.getLong("CustomSeed");
        useCustomCenter = tag.getBoolean("UseCustomCenter");
        centerChunkX = tag.getInt("CenterChunkX");
        centerChunkZ = tag.getInt("CenterChunkZ");
        lastUsedSeed = tag.getLong("LastUsedSeed");
        lastCenterChunkX = tag.getInt("LastCenterX");
        lastCenterChunkZ = tag.getInt("LastCenterZ");

        isRunning = tag.getBoolean("Running");
        statusText = tag.getString("Status");
        lastElapsedMs = tag.getLong("Elapsed");
        totalStored = readBigInt(tag, "TotalStored");
        totalPending = readBigInt(tag, "TotalPending");
        totalFluidsStored = readBigInt(tag, "FluidsStored");
        storageOverflow = tag.getBoolean("Overflow");

        if (level != null && level.isClientSide && tag.contains("TopStored")) {
            storedCounts.clear();
            CompoundTag topTag = tag.getCompound("TopStored");
            for (String key : topTag.getAllKeys()) {
                ResourceLocation rl = ResourceLocation.tryParse(key);
                Block b = (rl != null) ? ForgeRegistries.BLOCKS.getValue(rl) : null;
                if (b != null) {
                    BigInteger v = readBigInt(topTag, key);
                    if (v.signum() > 0) storedCounts.put(b, v);
                }
            }
        }
    }

    private static BigInteger readBigInt(CompoundTag tag, String key) {
        if (!tag.contains(key)) return BigInteger.ZERO;
        if (tag.getTagType(key) == net.minecraft.nbt.Tag.TAG_STRING) {
            try {
                BigInteger v = new BigInteger(tag.getString(key));
                return v.signum() > 0 ? v : BigInteger.ZERO;
            } catch (NumberFormatException e) {
                return BigInteger.ZERO;
            }
        }
        return BigInteger.valueOf(Math.max(0L, tag.getLong(key)));
    }

    public record Specs(
            int cpuCores, int cpuThreads, double maxCpuGhz, double cpuPower,
            int gpuVram, int gpuCores, int maxGpuMhz, double gpuPower,
            int ram, BigInteger storageCap, long storageIo,
            long cpuWatt, long gpuWatt, long ramWatt, long storageWatt, long totalWatt
    ) {}
}