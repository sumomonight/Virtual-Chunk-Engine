package io.github.sumomonight.vce;

import net.minecraftforge.common.ForgeConfigSpec;

public class VCEConfig {

    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.BooleanValue ENERGY_ENABLED;
    public static final ForgeConfigSpec.LongValue FE_PER_WATT;
    public static final ForgeConfigSpec.IntValue THREAD_CAP_MODE;

    private static final boolean DEFAULT_ENERGY_ENABLED = true;
    private static final long DEFAULT_FE_PER_WATT = 1_000L;
    public static final int THREAD_CAP_MODE_UNLIMITED = 0;
    public static final int THREAD_CAP_MODE_HALF = 1;
    private static final int DEFAULT_THREAD_CAP_MODE = THREAD_CAP_MODE_HALF;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

        builder.comment("VCE Energy Settings").push("energy");

        ENERGY_ENABLED = builder
                .comment(
                        "Enable FE energy consumption.",
                        "If false, calculateConsumption() and toFE() return 0.")
                .define("enabled", DEFAULT_ENERGY_ENABLED);

        FE_PER_WATT = builder
                .comment(
                        "FE consumed per tick per 1 Watt.",
                        "FE/t = total wattage (W) * this value.",
                        "Example: 262144W * 1000 = 262,144,000 FE/t")
                .defineInRange("fePerWatt", DEFAULT_FE_PER_WATT, 1L, 1_000_000_000_000L);

        builder.pop();

        builder.comment("VCE Simulation Settings").push("simulation");

        THREAD_CAP_MODE = builder
                .comment(
                        "Thread cap mode for virtual chunk simulation.",
                        "0: Unlimited (use up to all available CPU threads, higher memory budget)",
                        "1: 1/2 threads cap (default, recommended for low-spec / stable FPS & TPS)",
                        "Any other value falls back to 1 (capped mode).")
                .defineInRange("threadCapMode", DEFAULT_THREAD_CAP_MODE, Integer.MIN_VALUE, Integer.MAX_VALUE);

        builder.pop();

        SPEC = builder.build();
    }

    public static boolean isEnergyEnabled() {
        return SPEC.isLoaded() ? ENERGY_ENABLED.get() : DEFAULT_ENERGY_ENABLED;
    }

    public static long fePerWatt() {
        return SPEC.isLoaded() ? FE_PER_WATT.get() : DEFAULT_FE_PER_WATT;
    }

    /**
     * スレッド頭打ちモードを返す。
     * 0 = 無制限、1 = 1/2頭打ち(デフォルト)。想定外の値が設定された場合も 1(頭打ち) にフォールバックする。
     */
    public static int threadCapMode() {
        int raw = SPEC.isLoaded() ? THREAD_CAP_MODE.get() : DEFAULT_THREAD_CAP_MODE;
        return raw == THREAD_CAP_MODE_UNLIMITED ? THREAD_CAP_MODE_UNLIMITED : THREAD_CAP_MODE_HALF;
    }

    public static boolean isThreadCapped() {
        return threadCapMode() != THREAD_CAP_MODE_UNLIMITED;
    }

    private VCEConfig() {}
}