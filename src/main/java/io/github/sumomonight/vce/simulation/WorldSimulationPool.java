package io.github.sumomonight.vce.simulation;

import com.mojang.logging.LogUtils;
import io.github.sumomonight.vce.VCEConfig;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * ワールド(MinecraftServer)単位で共有されるシミュレーション実行プール。
 *
 * <ul>
 *   <li>モードに関わらず、ワールド内の全シミュレーターでスレッド数とメモリ予算を共有する。</li>
 *   <li>スレッド頭打ちモード(デフォルト: 1/2スレッド、想定外の値も頭打ちにフォールバック)を適用する。</li>
 *   <li>実行中タイルの推定メモリ使用量を追跡し、ヒープ逼迫時は並列実行数を自動的に絞る。</li>
 *   <li>複数シミュレーション同時稼働時はラウンドロビンで公平にタイルを割り当てる。</li>
 * </ul>
 */
public final class WorldSimulationPool {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** 並列スレッド数の絶対上限 */
    public static final int MAX_THREADS = 256;

    /** 計画時の空きヒープ使用割合(無制限モード / 頭打ちモード) */
    public static final double HEAP_FRACTION_FULL = 0.6;
    public static final double HEAP_FRACTION_CAPPED = 0.4;

    /** ワールド全体で同時に予約してよい最大ヒープ割合(最大ヒープ比) */
    private static final double WORLD_RESERVATION_FRACTION_FULL = 0.55;
    private static final double WORLD_RESERVATION_FRACTION_CAPPED = 0.35;

    /** 実行時に最低限残しておく空きヒープの安全マージン(最大ヒープ比 / 上限256MB) */
    private static final double MIN_FREE_HEAP_RATIO = 0.15;
    private static final long MAX_SAFETY_MARGIN_BYTES = 256L * 1024L * 1024L;

    /** アイドル状態のワーカースレッドを自動回収するまでの秒数 */
    private static final long WORKER_KEEP_ALIVE_SECONDS = 30L;

    private static final Map<MinecraftServer, WorldSimulationPool> POOLS =
            Collections.synchronizedMap(new IdentityHashMap<>());

    private final Object lock = new Object();
    private final Deque<SimulationJob> activeJobs = new ArrayDeque<>();
    private final ThreadPoolExecutor executor;
    private final AtomicInteger threadSeq = new AtomicInteger(1);

    private int activeWorkers = 0;
    private long reservedBytes = 0L;
    private volatile boolean shutdown = false;

    private WorldSimulationPool(MinecraftServer server) {
        int initialThreads = resolveThreadCap(Runtime.getRuntime().availableProcessors(), VCEConfig.threadCapMode());
        this.executor = new ThreadPoolExecutor(
                initialThreads,
                initialThreads,
                WORKER_KEEP_ALIVE_SECONDS,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(),
                r -> {
                    Thread t = new Thread(r, "vce-sim-" + threadSeq.getAndIncrement());
                    t.setDaemon(true);
                    t.setPriority(Thread.MIN_PRIORITY);
                    return t;
                }
        );
        this.executor.allowCoreThreadTimeOut(true);
    }

    /** 指定サーバー(ワールド)用の共有プールを取得する。 */
    public static WorldSimulationPool get(MinecraftServer server) {
        synchronized (POOLS) {
            return POOLS.computeIfAbsent(server, WorldSimulationPool::new);
        }
    }

    /** サーバー停止時に共有プールを安全に終了・破棄する。 */
    public static void shutdown(MinecraftServer server) {
        WorldSimulationPool pool;
        synchronized (POOLS) {
            pool = POOLS.remove(server);
        }
        if (pool != null) {
            pool.shutdownNow();
        }
    }

    /**
     * モードが頭打ち(制限あり)かどうかを返す。
     * 0 のみ無制限、1 および想定外の値はすべて頭打ち扱い。
     */
    public static boolean isCappedMode(int mode) {
        return mode != VCEConfig.THREAD_CAP_MODE_UNLIMITED;
    }

    /**
     * 実コア数とモードから、ワールド全体での最大並列スレッド数を算出する。
     * 0 = 実コア数まで、1 または想定外の値 = 実コア数の 1/2 (最小1)。
     */
    public static int resolveThreadCap(int availableProcessors, int mode) {
        int safeCores = Math.max(1, Math.min(MAX_THREADS, availableProcessors));
        if (!isCappedMode(mode)) {
            return safeCores;
        }
        return Math.max(1, safeCores / 2);
    }

    /** モードに応じた計画時の空きヒープ使用割合を返す。 */
    public static double resolveHeapFraction(int mode) {
        return isCappedMode(mode) ? HEAP_FRACTION_CAPPED : HEAP_FRACTION_FULL;
    }

    /** ワールド全体で現在予約されている推定メモリ量(byte)を返す。 */
    public long getReservedBytes() {
        synchronized (lock) {
            return reservedBytes;
        }
    }

    /**
     * 現在のヒープ空き容量から、他シミュレーションが予約中の分を差し引いた
     * 計画用の利用可能メモリ上限(byte)を返す。
     */
    public long getAvailablePlanningHeapBytes(int mode) {
        Runtime rt = Runtime.getRuntime();
        long used = rt.totalMemory() - rt.freeMemory();
        long free = Math.max(0L, rt.maxMemory() - used);
        long effectiveFree = Math.max(0L, free - getReservedBytes());
        return (long) (effectiveFree * resolveHeapFraction(mode));
    }

    /**
     * シミュレーションのタイルタスク群をワールド共有プールに登録し、非同期実行を開始する。
     *
     * @param tasks          各タイルを処理するタスク一覧
     * @param maxConcurrency このシミュレーション単体に許可された最大同時タイル数
     * @param bytesPerTile   1タイルあたりの推定ピークメモリ使用量(byte)
     * @param cancelled      中断条件
     * @param onComplete     全タイル完了(または中断完了)時に1回だけ呼ばれるコールバック
     */
    public void submitSimulation(List<Runnable> tasks, int maxConcurrency, long bytesPerTile,
                                 BooleanSupplier cancelled, Runnable onComplete) {
        if (tasks.isEmpty() || shutdown || cancelled.getAsBoolean()) {
            onComplete.run();
            return;
        }

        SimulationJob job = new SimulationJob(
                tasks,
                Math.max(1, maxConcurrency),
                Math.max(1L, bytesPerTile),
                cancelled,
                onComplete
        );

        synchronized (lock) {
            if (shutdown) {
                // シャットダウン直後なら即終了コールバック
                job.finished = true;
            } else {
                activeJobs.addLast(job);
            }
        }

        if (job.finished) {
            onComplete.run();
            return;
        }

        dispatch();
    }

    private void dispatch() {
        List<Runnable> completions = null;

        synchronized (lock) {
            int mode = VCEConfig.threadCapMode();
            int maxPoolThreads = resolveThreadCap(Runtime.getRuntime().availableProcessors(), mode);
            syncPoolSizeLocked(maxPoolThreads);

            // 1. 中断済み・シャットダウン済みジョブの未着手タスクを回収
            int size = activeJobs.size();
            for (int i = 0; i < size; i++) {
                SimulationJob job = activeJobs.pollFirst();
                if (job == null) break;

                if (shutdown || job.cancelled.getAsBoolean()) {
                    int skipped = job.totalTasks - job.nextIndex;
                    job.nextIndex = job.totalTasks;
                    job.completedTasks += skipped;
                    if (job.inFlight == 0 && !job.finished) {
                        job.finished = true;
                        if (completions == null) completions = new ArrayList<>();
                        completions.add(job.onComplete);
                        continue;
                    }
                }
                activeJobs.addLast(job);
            }

            // 2. スレッド上限とメモリ上限の範囲でラウンドロビンにタイルを投入
            while (!shutdown && activeWorkers < maxPoolThreads && !activeJobs.isEmpty()) {
                boolean dispatchedAny = false;
                int scanCount = activeJobs.size();

                for (int i = 0; i < scanCount; i++) {
                    SimulationJob job = activeJobs.pollFirst();
                    if (job == null) break;

                    if (job.nextIndex < job.totalTasks
                            && job.inFlight < job.maxConcurrency
                            && !job.cancelled.getAsBoolean()
                            && canAllocateMemoryLocked(job.bytesPerTile, mode)) {

                        final Runnable task = job.tasks.get(job.nextIndex++);
                        job.inFlight++;
                        activeWorkers++;
                        reservedBytes += job.bytesPerTile;
                        activeJobs.addLast(job);

                        try {
                            executor.execute(() -> {
                                try {
                                    if (!shutdown && !job.cancelled.getAsBoolean()) {
                                        task.run();
                                    }
                                } finally {
                                    onTaskDone(job);
                                }
                            });
                            dispatchedAny = true;
                            break;
                        } catch (RejectedExecutionException e) {
                            // 競合でシャットダウンされた場合はロールバック
                            activeWorkers = Math.max(0, activeWorkers - 1);
                            reservedBytes = Math.max(0L, reservedBytes - job.bytesPerTile);
                            job.inFlight = Math.max(0, job.inFlight - 1);
                            job.completedTasks++;
                            if (job.completedTasks >= job.totalTasks && job.inFlight == 0 && !job.finished) {
                                job.finished = true;
                                activeJobs.remove(job);
                                if (completions == null) completions = new ArrayList<>();
                                completions.add(job.onComplete);
                            }
                            dispatchedAny = false;
                            break;
                        }
                    } else {
                        activeJobs.addLast(job);
                    }
                }

                if (!dispatchedAny) {
                    break;
                }
            }
        }

        if (completions != null) {
            for (Runnable r : completions) {
                safeRun(r);
            }
        }
    }

    private void onTaskDone(SimulationJob job) {
        Runnable completion = null;
        synchronized (lock) {
            activeWorkers = Math.max(0, activeWorkers - 1);
            reservedBytes = Math.max(0L, reservedBytes - job.bytesPerTile);
            job.inFlight = Math.max(0, job.inFlight - 1);
            job.completedTasks++;

            if (job.completedTasks >= job.totalTasks && job.inFlight == 0 && !job.finished) {
                job.finished = true;
                activeJobs.remove(job);
                completion = job.onComplete;
            }
        }

        if (completion != null) {
            safeRun(completion);
        }

        dispatch();
    }

    /**
     * 新たに tileBytes 分のタイルを並列開始してよいか判定する。
     * デッドロック防止のため、ワールド全体で実行中タイルが 0 のときは常に許可する。
     */
    private boolean canAllocateMemoryLocked(long tileBytes, int mode) {
        if (activeWorkers == 0) {
            return true;
        }
        Runtime rt = Runtime.getRuntime();
        long maxMem = rt.maxMemory();

        double worldFrac = isCappedMode(mode) ? WORLD_RESERVATION_FRACTION_CAPPED : WORLD_RESERVATION_FRACTION_FULL;
        long worldBudget = (long) (maxMem * worldFrac);
        if (reservedBytes + tileBytes > worldBudget) {
            return false;
        }

        long used = rt.totalMemory() - rt.freeMemory();
        long free = Math.max(0L, maxMem - used);
        long safetyMargin = Math.min(MAX_SAFETY_MARGIN_BYTES, (long) (maxMem * MIN_FREE_HEAP_RATIO));
        return free >= tileBytes + safetyMargin;
    }

    private void syncPoolSizeLocked(int targetThreads) {
        if (targetThreads > executor.getMaximumPoolSize()) {
            executor.setMaximumPoolSize(targetThreads);
            executor.setCorePoolSize(targetThreads);
        } else if (targetThreads < executor.getCorePoolSize()) {
            executor.setCorePoolSize(targetThreads);
            executor.setMaximumPoolSize(targetThreads);
        } else if (targetThreads != executor.getMaximumPoolSize()) {
            executor.setMaximumPoolSize(targetThreads);
        }
    }

    private void shutdownNow() {
        List<Runnable> completions = new ArrayList<>();
        synchronized (lock) {
            shutdown = true;
            int size = activeJobs.size();
            for (int i = 0; i < size; i++) {
                SimulationJob job = activeJobs.pollFirst();
                if (job == null) break;
                int skipped = job.totalTasks - job.nextIndex;
                job.nextIndex = job.totalTasks;
                job.completedTasks += skipped;
                if (job.inFlight == 0 && !job.finished) {
                    job.finished = true;
                    completions.add(job.onComplete);
                } else {
                    activeJobs.addLast(job);
                }
            }
        }

        executor.shutdownNow();

        for (Runnable r : completions) {
            safeRun(r);
        }
    }

    private static void safeRun(Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            LOGGER.error("VCE simulation completion callback failed", t);
        }
    }

    private static final class SimulationJob {
        final List<Runnable> tasks;
        final int totalTasks;
        final int maxConcurrency;
        final long bytesPerTile;
        final BooleanSupplier cancelled;
        final Runnable onComplete;

        int nextIndex = 0;
        int completedTasks = 0;
        int inFlight = 0;
        boolean finished = false;

        SimulationJob(List<Runnable> tasks, int maxConcurrency, long bytesPerTile,
                      BooleanSupplier cancelled, Runnable onComplete) {
            this.tasks = tasks;
            this.totalTasks = tasks.size();
            this.maxConcurrency = maxConcurrency;
            this.bytesPerTile = bytesPerTile;
            this.cancelled = cancelled;
            this.onComplete = onComplete;
        }
    }
}
