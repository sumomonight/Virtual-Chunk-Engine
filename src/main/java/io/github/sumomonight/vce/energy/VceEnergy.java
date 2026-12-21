package io.github.sumomonight.vce.energy;

import io.github.sumomonight.vce.VCEConfig;

public final class VceEnergy {

    private VceEnergy() {}

    public static boolean isEnabled() {
        return VCEConfig.isEnergyEnabled();
    }

    public static long fePerWatt() {
        return VCEConfig.fePerWatt();
    }

    public static long toFE(long watt) {
        if (!isEnabled() || watt <= 0L) {
            return 0L;
        }
        long rate = fePerWatt();
        if (rate <= 0L) {
            return 0L;
        }
        try {
            return Math.multiplyExact(watt, rate);
        } catch (ArithmeticException e) {
            return Long.MAX_VALUE;
        }
    }

    public static long calculateConsumption(long... watts) {
        if (!isEnabled()) {
            return 0L;
        }

        long total = 0L;
        for (long watt : watts) {
            if (watt < 0L) {
                throw new IllegalArgumentException("Watt cannot be negative");
            }
            try {
                total = Math.addExact(total, watt);
            } catch (ArithmeticException e) {
                return Long.MAX_VALUE;
            }
        }

        return toFE(total);
    }

    public static boolean canAfford(LongEnergyStorage storage, long amount) {
        if (amount < 0L) return false;
        if (!isEnabled()) return true;
        return storage.getEnergyStored() >= amount;
    }

    public static boolean consume(LongEnergyStorage storage, long amount) {
        if (amount < 0L) return false;
        if (!isEnabled()) return true;
        if (!canAfford(storage, amount)) return false;

        return storage.extractEnergy(amount) == amount;
    }
}