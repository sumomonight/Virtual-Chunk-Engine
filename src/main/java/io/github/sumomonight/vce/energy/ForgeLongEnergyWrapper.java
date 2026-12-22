package io.github.sumomonight.vce.energy;

import net.minecraftforge.energy.IEnergyStorage;

/**
 * {@link LongEnergyStorage} を Forge 標準 {@link IEnergyStorage} として公開するためのラッパー。
 * 内部は long（最大 2^63 - 1 FE）で保持し、外部からは充電専用として扱う。
 */
public class ForgeLongEnergyWrapper implements IEnergyStorage {

    private final LongEnergyStorage storage;
    private final Runnable onChanged;

    public ForgeLongEnergyWrapper(LongEnergyStorage storage, Runnable onChanged) {
        this.storage = storage;
        this.onChanged = onChanged;
    }

    @Override
    public int receiveEnergy(int maxReceive, boolean simulate) {
        if (maxReceive <= 0) return 0;
        long accepted = Math.min(maxReceive, storage.getRemainingCapacity());
        if (accepted <= 0L) return 0;
        if (!simulate) {
            storage.receiveEnergy(accepted);
            onChanged.run();
        }
        return (int) accepted;
    }

    @Override
    public int extractEnergy(int maxExtract, boolean simulate) {
        return 0;
    }

    @Override
    public int getEnergyStored() {
        return (int) Math.min(Integer.MAX_VALUE, storage.getEnergyStored());
    }

    @Override
    public int getMaxEnergyStored() {
        return (int) Math.min(Integer.MAX_VALUE, storage.getMaxEnergyStored());
    }

    @Override
    public boolean canExtract() {
        return false;
    }

    @Override
    public boolean canReceive() {
        return storage.getRemainingCapacity() > 0L;
    }
}
