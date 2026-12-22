package io.github.sumomonight.vce.item;

import io.github.sumomonight.vce.VCEMain;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

public class ModItems {
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, VCEMain.MOD_ID);

    public static final List<RegistryObject<Item>> CPU_PARTS = new ArrayList<>();
    public static final List<RegistryObject<Item>> GPU_PARTS = new ArrayList<>();
    public static final List<RegistryObject<Item>> RAM_PARTS = new ArrayList<>();
    public static final List<RegistryObject<Item>> STORAGE_PARTS = new ArrayList<>();

    static {
        for (int tier = 1; tier <= 16; tier++) {
            final int t = tier;

            // --- CPU (Cores / Threads / GHz / W) ---
            final int cpuCores   = 1 << Math.min(t - 1, 10); // 1 〜 1024 core
            final int cpuThreads = cpuCores * 2;
            final double cpuGhz  = 0.5 + (t * 0.5);          // 1.0 〜 8.5 GHz
            final int cpuWatt    = 10 * (1 << Math.min(t - 1, 10));
            CPU_PARTS.add(ITEMS.register("cpu_t" + t,
                    () -> new CpuPartItem(new Item.Properties(), cpuCores, cpuThreads, cpuGhz, cpuWatt)));

            // --- GPU (VRAM-MB / Cores / MHz / W) ---
            // Tier 1 = 1 MB 〜 Tier 16 = 32768 MB (32 GB)
            final int vramMb   = 1 << (t - 1);
            final int gpuCores = 16 << Math.min(t - 1, 12);
            final int gpuMhz   = 100 + (t * 150);
            final int gpuWatt  = 15 * (1 << Math.min(t - 1, 10));
            GPU_PARTS.add(ITEMS.register("gpu_t" + t,
                    () -> new GpuPartItem(new Item.Properties(), vramMb, gpuCores, gpuMhz, gpuWatt)));

            // --- RAM (GB / W) ---
            final int ramGb   = 1 << (t - 1); // 1 GB 〜 32768 GB
            final int ramWatt = 2 * (1 << Math.min(t - 1, 10));
            RAM_PARTS.add(ITEMS.register("ram_t" + t,
                    () -> new RamPartItem(new Item.Properties(), ramGb, ramWatt)));

            // --- Storage (Capacity: BigInteger EB級 / I/O Speed / W) ---
            // 1 GB = 1024^3 換算で T16 1枚 = 3.1 EB (BigInteger 管理で 2^63-1 超えにも対応)
            final BigInteger capacity = BigInteger.valueOf(100_000L)
                    .multiply(BigInteger.valueOf(1L << (t - 1)))
                    .multiply(BigInteger.valueOf(1024L * 1024L * 1024L));
            final long ioSpeed        = 100L * (1L << (t - 1));
            final int storageWatt     = 5 * (1 << Math.min(t - 1, 10));
            STORAGE_PARTS.add(ITEMS.register("storage_t" + t,
                    () -> new StoragePartItem(new Item.Properties(), capacity, ioSpeed, storageWatt)));
        }
    }

    public static final RegistryObject<Item> JOB_CARD = ITEMS.register("job_card",
            () -> new JobCardItem(new Item.Properties()));

    public static final RegistryObject<Item> SHREDDED_JOB_CARD = ITEMS.register("shredded_job_card",
            () -> new JobCardBaseItem(new Item.Properties()));

    public static void register(IEventBus eventBus) {
        ITEMS.register(eventBus);
    }
}
