package io.github.sumomonight.vce.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

// RAM: GB / W
public class RamPartItem extends PartItem {
    private final int ram; // GB
    private final int watt;

    public RamPartItem(Properties properties, int ram, int watt) {
        super(properties);
        this.ram = ram;
        this.watt = watt;
    }

    public int getRam() { return ram; }
    public int getWatt() { return watt; }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);

        String ramText = ram >= 1024
                ? ((ram % 1024 == 0) ? (ram / 1024) + " TB" : String.format("%.1f TB", ram / 1024.0))
                : ram + " GB";

        tooltip.add(Component.empty());
        tooltip.add(Component.literal("RAM Specifications")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));

        tooltip.add(Component.literal("Capacity: " + ramText)
                .withStyle(ChatFormatting.AQUA));

        tooltip.add(Component.literal("Power: " + watt + " W")
                .withStyle(ChatFormatting.RED));
    }
}