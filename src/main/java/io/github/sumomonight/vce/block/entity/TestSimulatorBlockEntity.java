package io.github.sumomonight.vce.block.entity;

import com.mojang.logging.LogUtils;
import io.github.sumomonight.vce.VCEConfig;
import io.github.sumomonight.vce.energy.LongEnergyStorage;
import io.github.sumomonight.vce.item.CpuPartItem;
import io.github.sumomonight.vce.item.GpuPartItem;
import io.github.sumomonight.vce.item.ModItems;
import io.github.sumomonight.vce.item.RamPartItem;
import io.github.sumomonight.vce.item.StoragePartItem;
import io.github.sumomonight.vce.menu.TestSimulatorMenu;
import io.github.sumomonight.vce.simulation.WorldSimulationPool;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.material.FluidState;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

public class TestSimulatorBlockEntity extends BlockEntity implements MenuProvider {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** 常時満タンを維持するテスト用FEストレージ */
    private static final long ENERGY_CAPACITY = Long.MAX_VALUE;
    private final LongEnergyStorage energyStorage = new LongEnergyStorage(ENERGY_CAPACITY);

    /** 1回のシミュレーションで扱う一辺のチャンク数の上限。T16(32GB)x8 で 128x128 */
    private static final int MAX_SIDE = 128;

    /** 各パーツの最大搭載数(adjustCount の上限。CPU/RAMの「フル構成」の基準にもなる) */
    private static final int MAX_PART_COUNT = 8;

    /** 区画(タイル)の一辺のチャンク数の候補。大きいほどオーバーヘッドが小さいが、並列数・メモリに不利 */
    private static final int[] TILE_CANDIDATES = {16, 12, 8, 6, 4, 3, 2};

    /**
     * 1チャンク分(ProtoChunk + 一時データ)の概算ヒープ使用量(byte)。
     * 区画1つ=(tile+4)^2 チャンク x 並列数 がシミュレーション中のピークメモリ。
     * 実測してズレていたらここを調整する。
     */
    private static final long BYTES_PER_CHUNK = 400_000L;

    /**
     * 集計から除外する「通常は手に入らない」バニラブロックのID(minecraft: の path)。
     * "infested_" で始まるものも除外する。足したいものはここに追加する。
     */
    private static final Set<String> UNOBTAINABLE = Set.of(
            "bedrock", "budding_amethyst", "reinforced_deepslate",
            "end_portal_frame", "end_portal", "end_gateway", "nether_portal",
            "barrier", "light", "structure_void", "structure_block", "jigsaw",
            "command_block", "chain_command_block", "repeating_command_block",
            "spawner", "petrified_oak_slab", "frosted_ice"
    );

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

    private final ConcurrentLinkedQueue<SimResult> resultQueue = new ConcurrentLinkedQueue<>();

    // シミュレーション状態
    private boolean isRunning = false;
    private String statusText = "IDLE";
    private long lastElapsedMs = 0;
    private long lastUsedSeed = 0L;
    private int lastCenterChunkX = 0;
    private int lastCenterChunkZ = 0;

    // 進捗管理(保存しない。サーバー側のみで使う)
    private final AtomicInteger doneTiles = new AtomicInteger();
    private volatile int totalTiles = 0;
    private volatile boolean taskActive = false;
    private int simSide = 0;
    private int lastShownPercent = -1;

    // Storage 仮想バッファ & I/O 転送用
    private final Map<Block, Long> pendingBuffer = new HashMap<>(); // 解析済み・Storage書き込み待ち
    private final Map<Block, Long> storedCounts = new HashMap<>();  // Storageに書き込み済み
    private long totalPending = 0;
    private long totalStored = 0;
    private long totalFluidsStored = 0;
    private long pendingFluids = 0;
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
    public long getTotalStored() { return totalStored; }
    public long getTotalPending() { return totalPending; }
    public long getTotalFluidsStored() { return totalFluidsStored; }
    public long getLastElapsedMs() { return lastElapsedMs; }
    public boolean isStorageOverflow() { return storageOverflow; }
    public Map<Block, Long> getStoredCounts() { return storedCounts; }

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
        totalPending = 0;
        totalStored = 0;
        pendingFluids = 0;
        totalFluidsStored = 0;
        storageOverflow = false;
        statusText = "CLEARED";
        sync();
    }

    // --- 選択中パーツからスペック計算 ---
    public Specs calculateSpecs() {
        int cpuCores = 0, cpuThreads = 0;
        long cpuWatt = 0;
        double maxCpuGhz = 0, cpuPower = 0;
        if (selectedCount[0] > 0 && selectedTierIdx[0] < ModItems.CPU_PARTS.size()) {
            Item item = ModItems.CPU_PARTS.get(selectedTierIdx[0]).get();
            if (item instanceof CpuPartItem cpu) {
                int n = selectedCount[0];
                cpuCores = cpu.getCores() * n;
                cpuThreads = cpu.getThreads() * n;
                maxCpuGhz = cpu.getGhz();
                cpuPower = cpuThreads * maxCpuGhz;
                cpuWatt = (long) cpu.getWatt() * n;
            }
        }

        int gpuVram = 0, gpuCores = 0, maxGpuMhz = 0;
        long gpuWatt = 0;
        double gpuPower = 0;
        if (selectedCount[1] > 0 && selectedTierIdx[1] < ModItems.GPU_PARTS.size()) {
            Item item = ModItems.GPU_PARTS.get(selectedTierIdx[1]).get();
            if (item instanceof GpuPartItem gpu) {
                int n = selectedCount[1];
                gpuVram = gpu.getVram() * n;
                gpuCores = gpu.getCores() * n;
                maxGpuMhz = gpu.getMhz();
                gpuPower = gpuCores * (maxGpuMhz / 1000.0);
                gpuWatt = (long) gpu.getWatt() * n;
            }
        }

        int ram = 0;
        long ramWatt = 0;
        if (selectedCount[2] > 0 && selectedTierIdx[2] < ModItems.RAM_PARTS.size()) {
            Item item = ModItems.RAM_PARTS.get(selectedTierIdx[2]).get();
            if (item instanceof RamPartItem r) {
                int n = selectedCount[2];
                ram = r.getRam() * n;
                ramWatt = (long) r.getWatt() * n;
            }
        }

        long storageCap = 0, storageIo = 0;
        long storageWatt = 0;
        if (selectedCount[3] > 0 && selectedTierIdx[3] < ModItems.STORAGE_PARTS.size()) {
            Item item = ModItems.STORAGE_PARTS.get(selectedTierIdx[3]).get();
            if (item instanceof StoragePartItem s) {
                int n = selectedCount[3];
                storageCap = s.getCapacity() * n;
                storageIo = s.getIoSpeed() * n;
                storageWatt = (long) s.getWatt() * n;
            }
        }

        long totalWatt = Math.addExact(
                Math.addExact(cpuWatt, gpuWatt),
                Math.addExact(ramWatt, storageWatt));
        return new Specs(cpuCores, cpuThreads, maxCpuGhz, cpuPower,
                gpuVram, gpuCores, maxGpuMhz, gpuPower,
                ram, storageCap, storageIo,
                cpuWatt, gpuWatt, ramWatt, storageWatt, totalWatt);
    }

    // --- CPU / RAM パーツ → 実行リソースへの変換 ---

    /**
     * CPUパーツの強さ(threads x GHz)を、「最強パーツ x 最大個数」を 1.0 とした比率にする。
     * フル構成なら 1.0 = 実CPUの全コアを使う。CPUが無ければ 0(最小の1スレッド)。
     */
    private static double cpuRatio(Specs specs) {
        double best = 0;
        for (var holder : ModItems.CPU_PARTS) {
            if (holder.get() instanceof CpuPartItem c) {
                best = Math.max(best, c.getThreads() * c.getGhz());
            }
        }
        best *= MAX_PART_COUNT;
        if (best <= 0) return 1.0; // 基準が取れない場合は制限しない
        return Math.max(0.0, Math.min(1.0, specs.cpuPower() / best));
    }

    /**
     * RAMパーツの容量を、「最大容量パーツ x 最大個数」を 1.0 とした比率にする。
     * フル構成なら 1.0 = 空きヒープの HEAP_FRACTION までを使う。RAMが無ければ 0。
     */
    private static double ramRatio(Specs specs) {
        double best = 0;
        for (var holder : ModItems.RAM_PARTS) {
            if (holder.get() instanceof RamPartItem r) {
                best = Math.max(best, r.getRam());
            }
        }
        best *= MAX_PART_COUNT;
        if (best <= 0) return 1.0;
        return Math.max(0.0, Math.min(1.0, specs.ram() / best));
    }

    /**
     * 実行計画。
     * @param tileSize     区画の一辺のチャンク数
     * @param threads      並列スレッド数
     * @param wanted       CPUパーツと頭打ちモードから決まった希望スレッド数(メモリ等で削られる前)
     * @param threadCap    現在の頭打ちモードにおけるワールド上限スレッド数
     * @param budgetMb     RAMパーツと他シミュレーション予約量から決まったメモリ予算(MB)
     * @param bytesPerTile 1タイルあたりの推定ピークメモリ使用量(byte)
     */
    private record Plan(int tileSize, int threads, int wanted, int threadCap, long budgetMb, long bytesPerTile) {}

    /**
     * CPUパーツ比率＋スレッド頭打ちモード → 並列数の上限
     * RAMパーツ比率＋ワールド空きヒープ(他シミュレーション予約分控除) → メモリ予算
     * の制約の下で、(スレッド数 x タイルの効率 x 負荷分散) が最大になるタイルサイズを選ぶ。
     * 予算内に収まる候補が存在する場合は必ずその中から選び、いずれも収まらない低メモリ環境では
     * 最小タイルサイズ(1スレッド)にフォールバックする。
     */
    private static Plan plan(int side, double cpuRatio, double ramRatio, WorldSimulationPool pool, int mode) {
        Runtime rt = Runtime.getRuntime();
        int cores = Math.max(1, Math.min(WorldSimulationPool.MAX_THREADS, rt.availableProcessors()));
        int threadCap = WorldSimulationPool.resolveThreadCap(cores, mode);
        int wanted = (int) Math.max(1, Math.min(threadCap, Math.round(cores * cpuRatio)));

        long availableHeap = pool.getAvailablePlanningHeapBytes(mode);
        long budget = (long) (availableHeap * ramRatio);

        Plan bestFitting = null;
        double bestFittingScore = -1;
        Plan smallestFallback = null;
        int prev = -1;
        for (int cand : TILE_CANDIDATES) {
            int ts = Math.min(cand, side);
            if (ts == prev) continue;
            prev = ts;

            int perAxis = tilesPerAxis(side, ts);
            int tiles = perAxis * perAxis;
            long perThread = (long) (ts + 4) * (ts + 4) * BYTES_PER_CHUNK;

            // どの候補も予算に収まらない低メモリ時用の最小タイルフォールバック
            smallestFallback = new Plan(ts, 1, wanted, threadCap, budget / (1024 * 1024), perThread);

            if (perThread > budget) {
                continue;
            }

            int byMem = (int) Math.min(Integer.MAX_VALUE, Math.max(1L, budget / perThread));
            int eff = Math.max(1, Math.min(wanted, Math.min(byMem, tiles)));

            // 外周4チャンク分の重複計算の無駄が少ないほど高い
            double efficiency = (double) (ts * ts) / ((ts + 4.0) * (ts + 4.0));
            // 1スレッドあたり4タイル以上あれば負荷が偏らない
            double balance = Math.min(1.0, tiles / (eff * 4.0));
            double score = eff * efficiency * balance;

            // 候補は大きい順なので、同点なら大きいタイルが残る
            if (score > bestFittingScore) {
                bestFittingScore = score;
                bestFitting = new Plan(ts, eff, wanted, threadCap, budget / (1024 * 1024), perThread);
            }
        }
        return bestFitting != null ? bestFitting : smallestFallback;
    }

    private static int tilesPerAxis(int side, int ts) {
        return (side + ts - 1) / ts;
    }

    // --- シミュレーション開始（地形+表層+鉱石/フィーチャー。構造物・モブ・BEは対象外） ---
    public void startSimulation() {
        if (isRunning || !(this.level instanceof ServerLevel serverLevel)) return;

        Specs specs = calculateSpecs();
        int maxChunks = Math.max(1, specs.gpuVram() / 16); // VRAM(MB) / 16MB = チャンク数
        int side = Math.min(MAX_SIDE, Math.max(1, (int) Math.floor(Math.sqrt(maxChunks))));

        Random rng = new Random();
        final long seed = useCustomSeed ? customSeed : rng.nextLong();
        final int cX = useCustomCenter ? centerChunkX : (rng.nextInt(200_000) - 100_000);
        final int cZ = useCustomCenter ? centerChunkZ : (rng.nextInt(200_000) - 100_000);

        lastUsedSeed = seed;
        lastCenterChunkX = cX;
        lastCenterChunkZ = cZ;

        // 中央座標(cX, cZ)を中心に side x side の開始チャンクを算出
        final int startChunkX = cX - (side / 2);
        final int startChunkZ = cZ - (side / 2);

        ChunkGenerator generator = serverLevel.getChunkSource().getGenerator();
        if (!(generator instanceof NoiseBasedChunkGenerator noiseGen)) {
            LOGGER.warn("VCE: unsupported generator: {}", generator.getClass().getName());
            statusText = "UNSUPPORTED GEN";
            sync();
            return;
        }

        // 指定シードから独立した RandomState を作成
        var registryAccess = serverLevel.registryAccess();
        var noiseParams = registryAccess.registryOrThrow(Registries.NOISE).asLookup();
        final RandomState randomState = RandomState.create(
                noiseGen.generatorSettings().value(),
                noiseParams,
                seed
        );
        final Registry<Biome> biomeRegistry = registryAccess.registryOrThrow(Registries.BIOME);

        // CPU/RAMパーツ＋ワールド共有プール状態＋頭打ちモード → 並列数・タイルサイズ・メモリ予算
        final WorldSimulationPool worldPool = WorldSimulationPool.get(serverLevel.getServer());
        final int capMode = VCEConfig.threadCapMode();
        final double cpuRatio = cpuRatio(specs);
        final double ramRatio = ramRatio(specs);
        final Plan plan = plan(side, cpuRatio, ramRatio, worldPool, capMode);
        LOGGER.info("VCE: sim {}x{} chunks, mode={} (cap {}), tile={}, threads={} (cpu {}% -> wanted {}), mem budget={}MB (ram {}%, world reserved={}MB)",
                side, side, capMode, plan.threadCap(), plan.tileSize(), plan.threads(),
                Math.round(cpuRatio * 100), plan.wanted(), plan.budgetMb(), Math.round(ramRatio * 100),
                worldPool.getReservedBytes() / (1024 * 1024));

        // 進捗の初期化
        final int tilesPerAxis = tilesPerAxis(side, plan.tileSize());
        doneTiles.set(0);
        totalTiles = tilesPerAxis * tilesPerAxis;
        simSide = side;
        lastShownPercent = 0;
        taskActive = true;

        isRunning = true;
        storageOverflow = false;
        statusText = "SIM 0% " + side + "x" + side;
        sync();

        final long startTime = System.currentTimeMillis();
        final BooleanSupplier cancelled = () -> this.isRemoved() || !serverLevel.getServer().isRunning();

        submitToWorldPool(worldPool, serverLevel, noiseGen, randomState, biomeRegistry,
                startChunkX, startChunkZ, side, startTime, doneTiles, cancelled, plan, resultQueue);
    }

    /**
     * 全体を tileSize x tileSize チャンクの区画に分け、ワールド共有プールへ投入する。
     * スレッド数とメモリ予算はワールド内の全シミュレーターで共有・制御される。
     */
    private static void submitToWorldPool(WorldSimulationPool worldPool,
                                          ServerLevel serverLevel, NoiseBasedChunkGenerator noiseGen,
                                          RandomState randomState, Registry<Biome> biomeRegistry,
                                          int startChunkX, int startChunkZ, int side, long startTime,
                                          AtomicInteger doneTiles, BooleanSupplier cancelled,
                                          Plan plan, ConcurrentLinkedQueue<SimResult> resultQueue) {
        final int ts = plan.tileSize();
        final int tilesPerAxis = tilesPerAxis(side, ts);
        final int totalTiles = tilesPerAxis * tilesPerAxis;

        final Map<Block, Long> counts = new HashMap<>();
        final long[] totals = new long[2]; // [0]=ブロック, [1]=液体
        final int[] failed = new int[1];
        final Object lock = new Object();

        List<Runnable> tasks = new ArrayList<>(totalTiles);
        for (int tz = 0; tz < tilesPerAxis; tz++) {
            for (int tx = 0; tx < tilesPerAxis; tx++) {
                final int boxMinX = startChunkX + tx * ts;
                final int boxMinZ = startChunkZ + tz * ts;
                tasks.add(() -> {
                    try {
                        if (cancelled.getAsBoolean()) return;
                        TileResult r = processTile(serverLevel, noiseGen, randomState, biomeRegistry,
                                boxMinX, boxMinZ, ts, startChunkX, startChunkZ, side);
                        synchronized (lock) {
                            r.counts().forEach((b, c) -> counts.merge(b, c, Long::sum));
                            totals[0] += r.blocks();
                            totals[1] += r.fluids();
                        }
                    } catch (Throwable e) {
                        LOGGER.warn("VCE tile failed at chunk ({}, {})", boxMinX, boxMinZ, e);
                        synchronized (lock) {
                            failed[0]++;
                        }
                    } finally {
                        doneTiles.incrementAndGet();
                    }
                });
            }
        }

        worldPool.submitSimulation(tasks, plan.threads(), plan.bytesPerTile(), cancelled, () -> {
            long elapsed = System.currentTimeMillis() - startTime;
            int failedCount;
            long totalBlocks;
            long totalFluids;
            Map<Block, Long> finalCounts;
            synchronized (lock) {
                failedCount = failed[0];
                totalBlocks = totals[0];
                totalFluids = totals[1];
                finalCounts = new HashMap<>(counts);
            }

            if (failedCount >= totalTiles) {
                resultQueue.add(SimResult.failure(elapsed, "all tiles failed"));
                return;
            }
            if (failedCount > 0) {
                LOGGER.warn("VCE: {} of {} tiles failed; result is partial", failedCount, totalTiles);
            }
            resultQueue.add(new SimResult(elapsed, totalBlocks, totalFluids, finalCounts, null));
        });
    }

    /**
     * 1区画(ts x ts チャンク)の処理。
     * その外側に
     *   1周: ノイズ+表層 (フィーチャーが隣接チャンクに触るため)
     *   2周: バイオームのみ (表層ルールの群系ブレンドのため)
     * を足した (ts+4)^2 チャンクを1つの WorldGenRegion にまとめて処理する。
     * 集計・装飾は全体範囲(areaMin 〜 areaMin+areaSide)に入っているチャンクだけ。
     */
    private static TileResult processTile(ServerLevel serverLevel, NoiseBasedChunkGenerator noiseGen,
                                          RandomState randomState, Registry<Biome> biomeRegistry,
                                          int boxMinX, int boxMinZ, int ts,
                                          int areaMinX, int areaMinZ, int areaSide) {
        final int n = ts + 4;
        final int minX = boxMinX - 2;
        final int minZ = boxMinZ - 2;
        final LevelHeightAccessor heightAccessor = serverLevel;

        // 空の ProtoChunk を先に全部作る(StructureManager が参照するので STRUCTURE_REFERENCES 扱いにしておく)
        ProtoChunk[] protos = new ProtoChunk[n * n];
        for (int dz = 0; dz < n; dz++) {
            for (int dx = 0; dx < n; dx++) {
                ProtoChunk p = new ProtoChunk(new ChunkPos(minX + dx, minZ + dz),
                        UpgradeData.EMPTY, heightAccessor, biomeRegistry, null);
                p.setStatus(ChunkStatus.STRUCTURE_REFERENCES);
                protos[dz * n + dx] = p;
            }
        }

        // 全チャンクを書き込み可能にした1つのリージョン。
        // ProtoChunk の参照先は空なので、構造物は一切配置されず、実ワールドのチャンクも読み込まれない。
        List<ChunkAccess> cache = new ArrayList<ChunkAccess>(Arrays.asList(protos));
        WorldGenRegion region = new WorldGenRegion(serverLevel, cache, ChunkStatus.FEATURES, n);
        StructureManager sm = serverLevel.structureManager().forWorldGenRegion(region);
        WorldGenerationContext genCtx = new WorldGenerationContext(noiseGen, heightAccessor);
        BiomeManager biomeManager = region.getBiomeManager();

        // 1. バイオーム(全チャンク)
        for (ProtoChunk p : protos) {
            noiseGen.createBiomes(Runnable::run, randomState, Blender.empty(), sm, p).join();
            p.setStatus(ChunkStatus.BIOMES);
        }

        // 2. 地形ノイズ(内側+1周)
        for (int dz = 0; dz < n; dz++) {
            for (int dx = 0; dx < n; dx++) {
                if (Math.max(ringDist(dx, ts), ringDist(dz, ts)) > 1) continue;
                ProtoChunk p = protos[dz * n + dx];
                noiseGen.fillFromNoise(Runnable::run, Blender.empty(), randomState, sm, p).join();
                p.setStatus(ChunkStatus.NOISE);
            }
        }

        // 3. 表層(草・土・砂・岩盤・深層岩など)
        for (int dz = 0; dz < n; dz++) {
            for (int dx = 0; dx < n; dx++) {
                if (Math.max(ringDist(dx, ts), ringDist(dz, ts)) > 1) continue;
                ProtoChunk p = protos[dz * n + dx];
                noiseGen.buildSurface(p, genCtx, randomState, sm, biomeManager, biomeRegistry, Blender.empty());
                p.setStatus(ChunkStatus.SURFACE);
            }
        }

        // 4. フィーチャー用のハイトマップ準備(バニラの FEATURES ステータス直前と同じ状態にする)
        for (int dz = 0; dz < n; dz++) {
            for (int dx = 0; dx < n; dx++) {
                if (Math.max(ringDist(dx, ts), ringDist(dz, ts)) > 1) continue;
                ProtoChunk p = protos[dz * n + dx];
                p.setStatus(ChunkStatus.CARVERS);
                Heightmap.primeHeightmaps(p, EnumSet.of(
                        Heightmap.Types.MOTION_BLOCKING,
                        Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        Heightmap.Types.OCEAN_FLOOR,
                        Heightmap.Types.WORLD_SURFACE));
            }
        }

        // 5. 鉱石・木・草・地下フィーチャー・ディメンション固有の装飾(全体範囲に入っているチャンクのみ)
        for (int dz = 2; dz < 2 + ts; dz++) {
            for (int dx = 2; dx < 2 + ts; dx++) {
                ProtoChunk p = protos[dz * n + dx];
                if (!inArea(p.getPos(), areaMinX, areaMinZ, areaSide)) continue;
                try {
                    noiseGen.applyBiomeDecoration(region, p, sm);
                } catch (Exception e) {
                    LOGGER.warn("VCE decoration failed at chunk {}", p.getPos(), e);
                }
            }
        }

        // 6. 集計(全体範囲に入っているチャンクのみ)
        Map<Block, Long> counts = new HashMap<>();
        Map<Block, Boolean> skipCache = new HashMap<>();
        long totalBlocks = 0;
        long totalFluids = 0;

        for (int dz = 2; dz < 2 + ts; dz++) {
            for (int dx = 2; dx < 2 + ts; dx++) {
                ProtoChunk p = protos[dz * n + dx];
                if (!inArea(p.getPos(), areaMinX, areaMinZ, areaSide)) continue;
                for (LevelChunkSection section : p.getSections()) {
                    if (section.hasOnlyAir()) continue;
                    for (int y = 0; y < 16; y++) {
                        for (int z = 0; z < 16; z++) {
                            for (int x = 0; x < 16; x++) {
                                BlockState state = section.getBlockState(x, y, z);
                                if (state.isAir()) continue;
                                FluidState fluid = state.getFluidState();

                                // 水・溶岩そのもの
                                if (state.getBlock() instanceof LiquidBlock) {
                                    if (fluid.isSource()) totalFluids++;
                                    continue;
                                }

                                // 通常ブロック(BE持ち・入手不可ブロック・BlockItemなしブロックは除外)
                                if (!state.hasBlockEntity() && !isUnobtainable(state.getBlock(), skipCache)) {
                                    counts.merge(state.getBlock(), 1L, Long::sum);
                                    totalBlocks++;
                                }

                                // 水没ブロック(昆布・海草・水没ハーフなど)は水源も1つ数える
                                if (!fluid.isEmpty() && fluid.isSource()) totalFluids++;
                            }
                        }
                    }
                }
            }
        }

        return new TileResult(counts, totalBlocks, totalFluids);
    }

    private static boolean inArea(ChunkPos pos, int areaMinX, int areaMinZ, int areaSide) {
        return pos.x >= areaMinX && pos.x < areaMinX + areaSide
                && pos.z >= areaMinZ && pos.z < areaMinZ + areaSide;
    }

    /** チャンク座標(配列内インデックス d)が内側 ts x ts からどれだけ離れているか(1軸分) */
    private static int ringDist(int d, int ts) {
        return Math.max(Math.max(2 - d, 0), d - (ts + 1));
    }

    private static boolean isUnobtainable(Block block, Map<Block, Boolean> cache) {
        return cache.computeIfAbsent(block, b -> {
            if (b.asItem() == Items.AIR) return true;
            ResourceLocation key = ForgeRegistries.BLOCKS.getKey(b);
            if (key == null || !"minecraft".equals(key.getNamespace())) return false;
            String path = key.getPath();
            return UNOBTAINABLE.contains(path) || path.startsWith("infested_");
        });
    }

    // --- 毎Tick：進捗反映 & 結果回収 & Storage の I/O 速度で流し込み ---
    public static void tick(Level level, BlockPos pos, BlockState state, TestSimulatorBlockEntity be) {
        if (level.isClientSide) return;

        be.restoreInfiniteEnergy();
        boolean changed = false;

        // 1. 非同期スキャン結果の回収 -> pendingBuffer へ
        SimResult result;
        while ((result = be.resultQueue.poll()) != null) {
            be.taskActive = false;
            be.isRunning = false;
            be.lastElapsedMs = result.elapsedMs();
            if (result.error() != null) {
                be.statusText = "SIM ERROR (see log)";
                changed = true;
                continue;
            }
            result.counts().forEach((b, cnt) -> be.pendingBuffer.merge(b, cnt, Long::sum));
            be.totalPending += result.totalBlocks();
            be.pendingFluids += result.totalFluids();
            be.statusText = "WRITING TO STORAGE...";
            changed = true;
        }

        // 1.5 ワールド再読込などでタスクが消えたまま isRunning が残っていたら戻す
        if (be.isRunning && !be.taskActive) {
            be.isRunning = false;
            be.statusText = "IDLE";
            changed = true;
        }

        // 1.6 実行中は進捗(%)をステータスに反映(%が変わったときだけ同期)
        if (be.isRunning && be.taskActive && be.totalTiles > 0) {
            int pct = (int) ((long) be.doneTiles.get() * 100L / be.totalTiles);
            if (pct != be.lastShownPercent) {
                be.lastShownPercent = pct;
                be.statusText = "SIM " + pct + "% " + be.simSide + "x" + be.simSide;
                changed = true;
            }
        }

        // 2. Storage の ioSpeed と capacity に従って流し込み
        if (be.totalPending > 0 || be.pendingFluids > 0) {
            Specs specs = be.calculateSpecs();
            long ioBudget = Math.max(0, specs.storageIo());
            long cap = specs.storageCap();

            if (cap <= 0 || (be.totalStored + be.totalFluidsStored) >= cap) {
                be.storageOverflow = true;
                be.statusText = "STORAGE FULL";
                changed = true;
            } else if (ioBudget > 0) {
                long remainingCap = cap - (be.totalStored + be.totalFluidsStored);
                long budget = Math.min(ioBudget, remainingCap);

                // ブロックを I/O 枠の分だけ転送
                var it = be.pendingBuffer.entrySet().iterator();
                while (it.hasNext() && budget > 0) {
                    var entry = it.next();
                    long move = Math.min(entry.getValue(), budget);
                    be.storedCounts.merge(entry.getKey(), move, Long::sum);
                    be.totalStored += move;
                    be.totalPending -= move;
                    budget -= move;
                    if (move >= entry.getValue()) {
                        it.remove();
                    } else {
                        entry.setValue(entry.getValue() - move);
                    }
                }

                // 液体ソースも残りの枠で転送
                if (budget > 0 && be.pendingFluids > 0) {
                    long moveF = Math.min(be.pendingFluids, budget);
                    be.totalFluidsStored += moveF;
                    be.pendingFluids -= moveF;
                }

                if (be.totalPending == 0 && be.pendingFluids == 0) {
                    be.statusText = "DONE (" + be.lastElapsedMs + "ms)";
                } else if (be.totalStored + be.totalFluidsStored >= cap) {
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
        tag.putLong("TotalStored", totalStored);
        tag.putLong("TotalPending", totalPending);
        tag.putLong("FluidsStored", totalFluidsStored);
        tag.putBoolean("Overflow", storageOverflow);
        energyStorage.save(tag);

        // 上位120件まで同期（MEターミナルのスクロール確認用）
        CompoundTag topTag = new CompoundTag();
        storedCounts.entrySet().stream()
                .sorted((a, b) -> Long.compare(b.getValue(), a.getValue()))
                .limit(120)
                .forEach(e -> {
                    ResourceLocation key = ForgeRegistries.BLOCKS.getKey(e.getKey());
                    if (key != null) topTag.putLong(key.toString(), e.getValue());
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
        totalStored = tag.getLong("TotalStored");
        totalPending = tag.getLong("TotalPending");
        totalFluidsStored = tag.getLong("FluidsStored");
        storageOverflow = tag.getBoolean("Overflow");

        if (level != null && level.isClientSide && tag.contains("TopStored")) {
            storedCounts.clear();
            CompoundTag topTag = tag.getCompound("TopStored");
            for (String key : topTag.getAllKeys()) {
                ResourceLocation rl = ResourceLocation.tryParse(key);
                Block b = (rl != null) ? ForgeRegistries.BLOCKS.getValue(rl) : null;
                if (b != null) {
                    storedCounts.put(b, topTag.getLong(key));
                }
            }
        }
    }

    public record Specs(
            int cpuCores, int cpuThreads, double maxCpuGhz, double cpuPower,
            int gpuVram, int gpuCores, int maxGpuMhz, double gpuPower,
            int ram, long storageCap, long storageIo,
            long cpuWatt, long gpuWatt, long ramWatt, long storageWatt, long totalWatt
    ) {}

    private record TileResult(Map<Block, Long> counts, long blocks, long fluids) {}

    private record SimResult(long elapsedMs, long totalBlocks, long totalFluids,
                             Map<Block, Long> counts, @Nullable String error) {
        static SimResult failure(long elapsedMs, String error) {
            return new SimResult(elapsedMs, 0L, 0L, new HashMap<>(), error);
        }
    }
}