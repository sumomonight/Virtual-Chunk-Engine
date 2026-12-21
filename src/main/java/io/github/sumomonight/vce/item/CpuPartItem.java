package io.github.sumomonight.vce.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

public class CpuPartItem extends PartItem {
    private final int cores;
    private final int threads;
    private final double ghz;
    private final int watt;

    public CpuPartItem(Properties properties, int cores, int threads, double ghz, int watt) {
        super(properties);
        this.cores = cores;
        this.threads = threads;
        this.ghz = ghz;
        this.watt = watt;
    }

    public int getCores() { return cores; }
    public int getThreads() { return threads; }
    public double getGhz() { return ghz; }
    public int getWatt() { return watt; }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);

        tooltip.add(Component.empty());
        tooltip.add(Component.literal("CPU Specifications")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));

        tooltip.add(Component.literal("Core: " + cores)
                .withStyle(ChatFormatting.GRAY)
                .append(Component.literal(" / Thread: " + threads)
                        .withStyle(ChatFormatting.WHITE)));

        tooltip.add(Component.literal("Clock: " + ghz + " GHz")
                .withStyle(ChatFormatting.AQUA));

        tooltip.add(Component.literal("TDP: " + watt + " W")
                .withStyle(ChatFormatting.RED));
    }
}