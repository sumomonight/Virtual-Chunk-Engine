package io.github.sumomonight.vce.energy;

import java.util.ArrayList;
import java.util.List;

public class EnergyNetwork {
    private final List<LongEnergyStorage> storages = new ArrayList<>();

    public void addStorage(LongEnergyStorage storage) {
        if (storage != null && !storages.contains(storage)) {
            storages.add(storage);
        }
    }

    public void removeStorage(LongEnergyStorage storage) {
        storages.remove(storage);
    }

    public long getTotalEnergy() {
        long total = 0;

        for (LongEnergyStorage storage : storages) {
            total = Math.addExact(total, storage.getEnergyStored());
        }

        return total;
    }

    public long getTotalCapacity() {
        long total = 0;

        for (LongEnergyStorage storage : storages) {
            total = Math.addExact(total, storage.getMaxEnergyStored());
        }

        return total;
    }

    public long distributeEnergy(long amount) {
        if (amount <= 0) return 0;

        long remaining = amount;

        for (LongEnergyStorage storage : storages) {
            if (remaining <= 0) break;

            long accepted = storage.receiveEnergy(remaining);
            remaining -= accepted;
        }

        return amount - remaining;
    }

    public long extractEnergy(long amount) {
        if (amount <= 0) return 0;

        long remaining = amount;

        for (LongEnergyStorage storage : storages) {
            if (remaining <= 0) break;

            long extracted = storage.extractEnergy(remaining);
            remaining -= extracted;
        }

        return amount - remaining;
    }

    public boolean consumeEnergy(long amount) {
        if (amount < 0 || getTotalEnergy() < amount) return false;

        return extractEnergy(amount) == amount;
    }

    public int getStorageCount() {
        return storages.size();
    }
}