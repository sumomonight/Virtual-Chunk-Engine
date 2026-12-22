package io.github.sumomonight.vce.simulation;

import com.mojang.logging.LogUtils;
import io.github.sumomonight.vce.item.CpuPartItem;
import io.github.sumomonight.vce.item.GpuPartItem;
import io.github.sumomonight.vce.item.ModItems;
import io.github.sumomonight.vce.item.RamPartItem;
import io.github.sumomonight.vce.item.StoragePartItem;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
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
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * TestSimulator とマルチブロック Controller で共有する仮想チャンクシミュレーション本体。
 * <ul>
 *   <li>混在ティアパーツの合算スペック計算（instanceof 判定）</li>
 *   <li>CPU/RAM/頭打ちモード/ワールド共有予約メモリに基づく実行計画</li>
 *   <li>ブロック種別および液体種別ごとのカウント集計</li>
 *   <li>途中キャンセル可能な非同期実行ハンドル</li>
 * </ul>
 */
public final class SimulationEngine {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** 1回のシミュレーションで扱う一辺のチャンク数の上限。T16(32GB)x8 で 128x128 */
    public static final int MAX_SIDE = 128;

    /** 各パーツの最大搭載数（CPU/RAMの「フル構成」の基準にもなる） */
    public static final int MAX_PART_COUNT = 8;

    /** 区画(タイル)の一辺のチャンク数の候補。大きいほどオーバーヘッドが小さいが、並列数・メモリに不利 */
    private static final int[] TILE_CANDIDATES = {16, 12, 8, 6, 4, 3, 2};

    /** 1チャンク分(ProtoChunk + 一時データ)の概算ヒープ使用量(byte) */
    private static final long BYTES_PER_CHUNK = 400_000L;

    /** 集計から除外する「通常は手に入らない」バニラブロックのID */
    private static final Set<String> UNOBTAINABLE = Set.of(
            "bedrock", "budding_amethyst", "reinforced_deepslate",
            "end_portal_frame", "end_portal", "end_gateway", "nether_portal",
            "barrier", "light", "structure_void", "structure_block", "jigsaw",
            "command_block", "chain_command_block", "repeating_command_block",
            "spawner", "petrified_oak_slab", "frosted_ice"
    );

    private SimulationEngine() {}

    public record Specs(
            int cpuCores, int cpuThreads, double maxCpuGhz, double cpuPower,
            int gpuVram, int gpuCores, int maxGpuMhz, double gpuPower,
            int ram, BigInteger storageCap, long storageIo,
            long cpuWatt, long gpuWatt, long ramWatt, long storageWatt, long totalWatt
    ) {
        public static final Specs EMPTY = new Specs(0, 0, 0, 0, 0, 0, 0, 0, 0, BigInteger.ZERO, 0, 0, 0, 0, 0, 0);
    }

    public record Plan(int tileSize, int threads, int wanted, int threadCap, long budgetMb, long bytesPerTile) {}

    public record TileResult(Map<Block, Long> counts, Map<Fluid, Long> fluidCounts, long blocks, long fluids) {}

    public record SimResult(long runId, long elapsedMs, long totalBlocks, long totalFluids,
                            Map<Block, Long> counts, Map<Fluid, Long> fluidCounts,
                            boolean cancelled, @Nullable String error) {
        public static SimResult failure(long runId, long elapsedMs, String error) {
            return new SimResult(runId, elapsedMs, 0L, 0L, new HashMap<>(), new HashMap<>(), false, error);
        }

        public static SimResult cancelled(long runId, long elapsedMs) {
            return new SimResult(runId, elapsedMs, 0L, 0L, new HashMap<>(), new HashMap<>(), true, null);
        }
    }

    /** 実行中ジョブの中断・進捗参照用ハンドル */
    public static final class RunningSimulation {
        private final long runId;
        private final int side;
        private final int totalTiles;
        private final AtomicInteger doneTiles;
        private final AtomicBoolean cancelled;

        RunningSimulation(long runId, int side, int totalTiles, AtomicInteger doneTiles, AtomicBoolean cancelled) {
            this.runId = runId;
            this.side = side;
            this.totalTiles = totalTiles;
            this.doneTiles = doneTiles;
            this.cancelled = cancelled;
        }

        public long getRunId() {
            return runId;
        }

        public int getSide() {
            return side;
        }

        public int getTotalTiles() {
            return totalTiles;
        }

        public int getDoneTiles() {
            return doneTiles.get();
        }

        public int getProgressPercent() {
            if (totalTiles <= 0) return 0;
            return (int) Math.min(100L, (long) doneTiles.get() * 100L / totalTiles);
        }

        public void cancel() {
            cancelled.set(true);
        }

        public boolean isCancelled() {
            return cancelled.get();
        }
    }

    /** パーツ一覧（ティア混在可）から instanceof でスペックを合算する */
    public static Specs computeSpecs(Iterable<ItemStack> stacks) {
        int cpuCores = 0, cpuThreads = 0;
        long cpuWatt = 0;
        double maxCpuGhz = 0, cpuPower = 0;

        int gpuVram = 0, gpuCores = 0, maxGpuMhz = 0;
        long gpuWatt = 0;
        double gpuPower = 0;

        int ram = 0;
        long ramWatt = 0;

        BigInteger storageCap = BigInteger.ZERO;
        long storageIo = 0;
        long storageWatt = 0;

        for (ItemStack stack : stacks) {
            if (stack.isEmpty()) continue;
            int n = stack.getCount();
            Item item = stack.getItem();

            if (item instanceof CpuPartItem cpu) {
                cpuCores = safeAddInt(cpuCores, safeMulInt(cpu.getCores(), n));
                cpuThreads = safeAddInt(cpuThreads, safeMulInt(cpu.getThreads(), n));
                maxCpuGhz = Math.max(maxCpuGhz, cpu.getGhz());
                cpuPower += (double) cpu.getThreads() * cpu.getGhz() * n;
                cpuWatt = safeAddLong(cpuWatt, safeMulLong(cpu.getWatt(), n));
            } else if (item instanceof GpuPartItem gpu) {
                gpuVram = safeAddInt(gpuVram, safeMulInt(gpu.getVram(), n));
                gpuCores = safeAddInt(gpuCores, safeMulInt(gpu.getCores(), n));
                maxGpuMhz = Math.max(maxGpuMhz, gpu.getMhz());
                gpuPower += (double) gpu.getCores() * (gpu.getMhz() / 1000.0) * n;
                gpuWatt = safeAddLong(gpuWatt, safeMulLong(gpu.getWatt(), n));
            } else if (item instanceof RamPartItem r) {
                ram = safeAddInt(ram, safeMulInt(r.getRam(), n));
                ramWatt = safeAddLong(ramWatt, safeMulLong(r.getWatt(), n));
            } else if (item instanceof StoragePartItem s) {
                storageCap = storageCap.add(s.getCapacity().multiply(BigInteger.valueOf(n)));
                storageIo = safeAddLong(storageIo, safeMulLong(s.getIoSpeed(), n));
                storageWatt = safeAddLong(storageWatt, safeMulLong(s.getWatt(), n));
            }
        }

        long totalWatt = safeAddLong(safeAddLong(cpuWatt, gpuWatt), safeAddLong(ramWatt, storageWatt));
        return new Specs(cpuCores, cpuThreads, maxCpuGhz, cpuPower,
                gpuVram, gpuCores, maxGpuMhz, gpuPower,
                ram, storageCap, storageIo,
                cpuWatt, gpuWatt, ramWatt, storageWatt, totalWatt);
    }

    /** GPU VRAM(MB) からシミュレーション領域の一辺チャンク数を算出する */
    public static int computeSide(Specs specs) {
        int maxChunks = Math.max(1, specs.gpuVram() / 16);
        return Math.min(MAX_SIDE, Math.max(1, (int) Math.floor(Math.sqrt(maxChunks))));
    }

    public static double cpuRatio(Specs specs) {
        double best = 0;
        for (var holder : ModItems.CPU_PARTS) {
            if (holder.get() instanceof CpuPartItem c) {
                best = Math.max(best, c.getThreads() * c.getGhz());
            }
        }
        best *= MAX_PART_COUNT;
        if (best <= 0) return 1.0;
        return Math.max(0.0, Math.min(1.0, specs.cpuPower() / best));
    }

    public static double ramRatio(Specs specs) {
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

    public static Plan plan(int side, double cpuRatio, double ramRatio, WorldSimulationPool pool, int mode) {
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

            smallestFallback = new Plan(ts, 1, wanted, threadCap, budget / (1024 * 1024), perThread);

            if (perThread > budget) {
                continue;
            }

            int byMem = (int) Math.min(Integer.MAX_VALUE, Math.max(1L, budget / perThread));
            int eff = Math.max(1, Math.min(wanted, Math.min(byMem, tiles)));

            double efficiency = (double) (ts * ts) / ((ts + 4.0) * (ts + 4.0));
            double balance = Math.min(1.0, tiles / (eff * 4.0));
            double score = eff * efficiency * balance;

            if (score > bestFittingScore) {
                bestFittingScore = score;
                bestFitting = new Plan(ts, eff, wanted, threadCap, budget / (1024 * 1024), perThread);
            }
        }
        return bestFitting != null ? bestFitting : smallestFallback;
    }

    public static int tilesPerAxis(int side, int ts) {
        return (side + ts - 1) / ts;
    }

    /**
     * ワールド共有プールへシミュレーションを投入し、進捗・中断ハンドルを返す。
     * チャンクジェネレーター非対応時は null を返す。
     */
    @Nullable
    public static RunningSimulation startSimulation(ServerLevel serverLevel,
                                                      long runId,
                                                      Specs specs,
                                                      long seed,
                                                      int centerChunkX,
                                                      int centerChunkZ,
                                                      int capMode,
                                                      BooleanSupplier externalCancelled,
                                                      Consumer<SimResult> onComplete) {
        ChunkGenerator generator = serverLevel.getChunkSource().getGenerator();
        if (!(generator instanceof NoiseBasedChunkGenerator noiseGen)) {
            LOGGER.warn("VCE: unsupported generator: {}", generator.getClass().getName());
            return null;
        }

        int side = computeSide(specs);
        int startChunkX = centerChunkX - (side / 2);
        int startChunkZ = centerChunkZ - (side / 2);

        var registryAccess = serverLevel.registryAccess();
        var noiseParams = registryAccess.registryOrThrow(Registries.NOISE).asLookup();
        RandomState randomState = RandomState.create(
                noiseGen.generatorSettings().value(),
                noiseParams,
                seed
        );
        Registry<Biome> biomeRegistry = registryAccess.registryOrThrow(Registries.BIOME);

        WorldSimulationPool worldPool = WorldSimulationPool.get(serverLevel.getServer());
        double cpuRatio = cpuRatio(specs);
        double ramRatio = ramRatio(specs);
        Plan plan = plan(side, cpuRatio, ramRatio, worldPool, capMode);

        LOGGER.info("VCE: sim {}x{} chunks (runId={}), mode={} (cap {}), tile={}, threads={} (cpu {}% -> wanted {}), mem budget={}MB (ram {}%, world reserved={}MB)",
                side, side, runId, capMode, plan.threadCap(), plan.tileSize(), plan.threads(),
                Math.round(cpuRatio * 100), plan.wanted(), plan.budgetMb(), Math.round(ramRatio * 100),
                worldPool.getReservedBytes() / (1024 * 1024));

        int ts = plan.tileSize();
        int tilesPerAxis = tilesPerAxis(side, ts);
        int totalTiles = tilesPerAxis * tilesPerAxis;

        AtomicInteger doneTiles = new AtomicInteger(0);
        AtomicBoolean localCancel = new AtomicBoolean(false);
        BooleanSupplier cancelled = () -> localCancel.get() || externalCancelled.getAsBoolean();

        long startTime = System.currentTimeMillis();
        Map<Block, Long> counts = new HashMap<>();
        Map<Fluid, Long> fluidCounts = new HashMap<>();
        long[] totals = new long[2];
        int[] failed = new int[1];
        Object lock = new Object();

        List<Runnable> tasks = new ArrayList<>(totalTiles);
        for (int tz = 0; tz < tilesPerAxis; tz++) {
            for (int tx = 0; tx < tilesPerAxis; tx++) {
                int boxMinX = startChunkX + tx * ts;
                int boxMinZ = startChunkZ + tz * ts;
                tasks.add(() -> {
                    try {
                        if (cancelled.getAsBoolean()) return;
                        TileResult r = processTile(serverLevel, noiseGen, randomState, biomeRegistry,
                                boxMinX, boxMinZ, ts, startChunkX, startChunkZ, side);
                        if (cancelled.getAsBoolean()) return;
                        synchronized (lock) {
                            r.counts().forEach((b, c) -> counts.merge(b, c, Long::sum));
                            r.fluidCounts().forEach((f, c) -> fluidCounts.merge(f, c, Long::sum));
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
            if (cancelled.getAsBoolean()) {
                onComplete.accept(SimResult.cancelled(runId, elapsed));
                return;
            }
            int failedCount;
            long totalBlocks;
            long totalFluids;
            Map<Block, Long> finalCounts;
            Map<Fluid, Long> finalFluids;
            synchronized (lock) {
                failedCount = failed[0];
                totalBlocks = totals[0];
                totalFluids = totals[1];
                finalCounts = new HashMap<>(counts);
                finalFluids = new HashMap<>(fluidCounts);
            }

            if (failedCount >= totalTiles) {
                onComplete.accept(SimResult.failure(runId, elapsed, "all tiles failed"));
                return;
            }
            if (failedCount > 0) {
                LOGGER.warn("VCE: {} of {} tiles failed; result is partial", failedCount, totalTiles);
            }
            onComplete.accept(new SimResult(runId, elapsed, totalBlocks, totalFluids, finalCounts, finalFluids, false, null));
        });

        return new RunningSimulation(runId, side, totalTiles, doneTiles, localCancel);
    }

    /**
     * 1区画(ts x ts チャンク)の処理。外周に2周(ノイズ+表層1周、バイオーム2周)を持たせて生成し、
     * 内側のブロック・液体ソースを種別ごとに集計する。
     */
    private static TileResult processTile(ServerLevel serverLevel, NoiseBasedChunkGenerator noiseGen,
                                          RandomState randomState, Registry<Biome> biomeRegistry,
                                          int boxMinX, int boxMinZ, int ts,
                                          int areaMinX, int areaMinZ, int areaSide) {
        final int n = ts + 4;
        final int baseX = boxMinX - 2;
        final int baseZ = boxMinZ - 2;
        final LevelHeightAccessor heightAccessor = serverLevel;

        // 空の ProtoChunk を先に全部作る(StructureManager が参照するので STRUCTURE_REFERENCES 扱いにしておく)
        ProtoChunk[] protos = new ProtoChunk[n * n];
        for (int dz = 0; dz < n; dz++) {
            for (int dx = 0; dx < n; dx++) {
                ProtoChunk p = new ProtoChunk(new ChunkPos(baseX + dx, baseZ + dz),
                        UpgradeData.EMPTY, heightAccessor, biomeRegistry, null);
                p.setStatus(ChunkStatus.STRUCTURE_REFERENCES);
                protos[dz * n + dx] = p;
            }
        }

        List<ChunkAccess> cache = new ArrayList<>(Arrays.asList(protos));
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

        // 6. 集計(全体範囲に入っているチャンクのみ) — ブロックと液体を種別ごとにカウント
        Map<Block, Long> counts = new HashMap<>();
        Map<Fluid, Long> fluidCounts = new HashMap<>();
        Map<Block, Boolean> skipCache = new HashMap<>();
        long totalBlocks = 0;
        long totalFluids = 0;

        for (int dz = 2; dz < 2 + ts; dz++) {
            for (int dx = 2; dx < 2 + ts; dx++) {
                ProtoChunk p = protos[dz * n + dx];
                if (!inArea(p.getPos(), areaMinX, areaMinZ, areaSide)) continue;
                for (LevelChunkSection section : p.getSections()) {
                    if (section == null || section.hasOnlyAir()) continue;
                    for (int y = 0; y < 16; y++) {
                        for (int z = 0; z < 16; z++) {
                            for (int x = 0; x < 16; x++) {
                                BlockState state = section.getBlockState(x, y, z);
                                if (state.isAir()) continue;
                                FluidState fluid = state.getFluidState();

                                // 水・溶岩そのもの
                                if (state.getBlock() instanceof LiquidBlock) {
                                    if (fluid.isSource()) {
                                        fluidCounts.merge(fluid.getType(), 1L, Long::sum);
                                        totalFluids++;
                                    }
                                    continue;
                                }

                                // 通常ブロック(BE持ち・入手不可ブロック・BlockItemなしブロックは除外)
                                if (!state.hasBlockEntity() && !isUnobtainable(state.getBlock(), skipCache)) {
                                    counts.merge(state.getBlock(), 1L, Long::sum);
                                    totalBlocks++;
                                }

                                // 水没ブロック(昆布・海草・水没ハーフなど)は水源も1つ数える
                                if (!fluid.isEmpty() && fluid.isSource()) {
                                    fluidCounts.merge(fluid.getType(), 1L, Long::sum);
                                    totalFluids++;
                                }
                            }
                        }
                    }
                }
            }
        }

        return new TileResult(counts, fluidCounts, totalBlocks, totalFluids);
    }

    private static boolean inArea(ChunkPos pos, int areaMinX, int areaMinZ, int areaSide) {
        return pos.x >= areaMinX && pos.x < areaMinX + areaSide
                && pos.z >= areaMinZ && pos.z < areaMinZ + areaSide;
    }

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

    private static int safeAddInt(int a, int b) {
        long sum = (long) a + b;
        return sum > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sum;
    }

    private static int safeMulInt(int a, int b) {
        long prod = (long) a * b;
        return prod > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) prod;
    }

    private static long safeAddLong(long a, long b) {
        long sum = a + b;
        return sum < 0 ? Long.MAX_VALUE : sum;
    }

    private static long safeMulLong(long a, long b) {
        if (a <= 0 || b <= 0) return 0L;
        if (a > Long.MAX_VALUE / b) return Long.MAX_VALUE;
        return a * b;
    }

    private static final String[] BIG_UNITS = {"", "K", "M", "G", "T", "P", "E", "Z", "Y"};
    private static final BigDecimal KIB = BigDecimal.valueOf(1024);

    /** BigInteger を 1024 進の短縮表記（例: 3.1E, 24.4E）へ変換する */
    public static String formatBigCompact(BigInteger value) {
        if (value == null || value.signum() <= 0) return "0";
        BigDecimal v = new BigDecimal(value);
        int idx = 0;
        while (v.compareTo(KIB) >= 0 && idx < BIG_UNITS.length - 1) {
            v = v.divide(KIB, 4, RoundingMode.HALF_UP);
            idx++;
        }
        if (idx == 0) return value.toString();
        return v.setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + BIG_UNITS[idx];
    }
}
