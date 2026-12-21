package io.github.sumomonight.vce;

import net.minecraftforge.common.ForgeConfigSpec;

public class VCEConfig {

    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.BooleanValue ENERGY_ENABLED;
    public static final ForgeConfigSpec.LongValue FE_PER_WATT;

    private static final boolean DEFAULT_ENERGY_ENABLED = true;
    private static final long DEFAULT_FE_PER_WATT = 1_000L;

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

        SPEC = builder.build();
    }

    public static boolean isEnergyEnabled() {
        return SPEC.isLoaded() ? ENERGY_ENABLED.get() : DEFAULT_ENERGY_ENABLED;
    }

    public static long fePerWatt() {
        return SPEC.isLoaded() ? FE_PER_WATT.get() : DEFAULT_FE_PER_WATT;
    }

    private VCEConfig() {}
}