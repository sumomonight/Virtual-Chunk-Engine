package io.github.sumomonight.vce.energy;

import net.minecraft.nbt.CompoundTag;

public class LongEnergyStorage {
    private static final String TAG_ENERGY = "Energy";

    private long energy;
    private final long capacity;

    public LongEnergyStorage(long capacity) {
        if (capacity < 0L) {
            throw new IllegalArgumentException("Capacity cannot be negative");
        }
        this.capacity = capacity;
    }

    public long receiveEnergy(long amount) {
        if (amount <= 0L) return 0L;

        long accepted = Math.min(amount, capacity - energy);
        energy += accepted;
        return accepted;
    }

    public long extractEnergy(long amount) {
        if (amount <= 0L) return 0L;

        long extracted = Math.min(amount, energy);
        energy -= extracted;
        return extracted;
    }

    public long getEnergyStored() {
        return energy;
    }

    public long getMaxEnergyStored() {
        return capacity;
    }

    public long getRemainingCapacity() {
        return capacity - energy;
    }

    public boolean isEmpty() {
        return energy == 0L;
    }

    public boolean isFull() {
        return energy >= capacity;
    }

    public void setEnergy(long energy) {
        this.energy = Math.max(0L, Math.min(energy, capacity));
    }

    public void save(CompoundTag tag) {
        tag.putLong(TAG_ENERGY, energy);
    }

    public void load(CompoundTag tag) {
        setEnergy(tag.getLong(TAG_ENERGY));
    }
}