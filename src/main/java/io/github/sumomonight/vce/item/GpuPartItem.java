package io.github.sumomonight.vce.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

public class GpuPartItem extends PartItem {
    private final int vram;  // MB
    private final int cores;
    private final int mhz;   // MHz
    private final int watt;

    public GpuPartItem(Properties properties, int vram, int cores, int mhz, int watt) {
        super(properties);
        this.vram = vram;
        this.cores = cores;
        this.mhz = mhz;
        this.watt = watt;
    }

    public int getVram() { return vram; }
    public int getCores() { return cores; }
    public int getMhz() { return mhz; }
    public int getWatt() { return watt; }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);

        String vramText = formatMB(vram);
        String clockText = mhz >= 1000
                ? String.format("%.2f GHz", mhz / 1000.0)
                : mhz + " MHz";

        tooltip.add(Component.empty());
        tooltip.add(Component.literal("GPU Specifications")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));

        tooltip.add(Component.literal("VRAM: " + vramText)
                .withStyle(ChatFormatting.GRAY));

        tooltip.add(Component.literal("CUDA Cores: " + cores)
                .withStyle(ChatFormatting.GRAY));

        tooltip.add(Component.literal("Clock: " + clockText)
                .withStyle(ChatFormatting.AQUA));

        tooltip.add(Component.literal("TDP: " + watt + " W")
                .withStyle(ChatFormatting.RED));
    }

    private static String formatMB(int mb) {
        if (mb >= 1024) {
            return (mb % 1024 == 0) ? (mb / 1024) + " GB" : String.format("%.1f GB", mb / 1024.0);
        }
        return mb + " MB";
    }
}