package io.github.sumomonight.vce.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

// Storage (SSD / HDD): 容量(GB) / I/O速度(MB/s) / W
public class StoragePartItem extends PartItem {
    private static final String[] CAP_UNITS = {"GB", "TB", "PB", "EB"};
    private static final String[] IO_UNITS = {"MB/s", "GB/s", "TB/s", "PB/s", "EB/s"};

    private final long capacity; // GB
    private final long ioSpeed;  // MB/s
    private final int watt;

    public StoragePartItem(Properties properties, long capacity, long ioSpeed, int watt) {
        super(properties);
        this.capacity = capacity;
        this.ioSpeed = ioSpeed;
        this.watt = watt;
    }

    public long getCapacity() { return capacity; }
    public long getIoSpeed() { return ioSpeed; }
    public int getWatt() { return watt; }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);

        String capText = formatUnit(capacity, CAP_UNITS);
        String ioText = formatUnit(ioSpeed, IO_UNITS);

        tooltip.add(Component.empty());
        tooltip.add(Component.literal("Storage Specifications")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));

        tooltip.add(Component.literal("Capacity: " + capText)
                .withStyle(ChatFormatting.AQUA));

        tooltip.add(Component.literal("I/O Speed: " + ioText)
                .withStyle(ChatFormatting.GRAY));

        tooltip.add(Component.literal("Power: " + watt + " W")
                .withStyle(ChatFormatting.RED));
    }

    private static String formatUnit(long value, String[] units) {
        double v = value;
        int unitIdx = 0;
        while (v >= 1024.0 && unitIdx < units.length - 1) {
            v /= 1024.0;
            unitIdx++;
        }
        if (v == (long) v) {
            return (long) v + " " + units[unitIdx];
        }
        return String.format("%.1f %s", v, units[unitIdx]);
    }
}