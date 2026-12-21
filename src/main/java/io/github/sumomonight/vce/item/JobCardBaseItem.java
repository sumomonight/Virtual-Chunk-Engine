package io.github.sumomonight.vce.item;

import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public class JobCardBaseItem extends Item {

    public static final String TAG_HAS_SEED = "has_seed";
    public static final String TAG_SEED = "seed";
    public static final String TAG_HAS_CENTER = "has_center";
    public static final String TAG_CENTER_X = "center_x";
    public static final String TAG_CENTER_Z = "center_z";

    public JobCardBaseItem(Properties properties) {
        super(properties);
    }

    public static void setSeed(ItemStack stack, long seed) {
        CompoundTag tag = stack.getOrCreateTag();
        tag.putBoolean(TAG_HAS_SEED, true);
        tag.putLong(TAG_SEED, seed);
    }

    public static void setCenter(ItemStack stack, int centerX, int centerZ) {
        CompoundTag tag = stack.getOrCreateTag();
        tag.putBoolean(TAG_HAS_CENTER, true);
        tag.putInt(TAG_CENTER_X, centerX);
        tag.putInt(TAG_CENTER_Z, centerZ);
    }

    public static void clearSeed(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag != null) {
            tag.remove(TAG_HAS_SEED);
            tag.remove(TAG_SEED);
        }
    }

    public static void clearCenter(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag != null) {
            tag.remove(TAG_HAS_CENTER);
            tag.remove(TAG_CENTER_X);
            tag.remove(TAG_CENTER_Z);
        }
    }

    public static boolean hasSeed(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag != null && tag.getBoolean(TAG_HAS_SEED);
    }

    public static boolean hasCenter(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag != null && tag.getBoolean(TAG_HAS_CENTER);
    }

    public static long getSeed(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag != null ? tag.getLong(TAG_SEED) : 0L;
    }

    public static int getCenterX(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag != null ? tag.getInt(TAG_CENTER_X) : 0;
    }

    public static int getCenterZ(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag != null ? tag.getInt(TAG_CENTER_Z) : 0;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);

        if (hasSeed(stack)) {
            tooltip.add(Component.literal("Seed: " + getSeed(stack))
                    .withStyle(ChatFormatting.GRAY));
        } else {
            tooltip.add(Component.literal("Seed: Random")
                    .withStyle(ChatFormatting.DARK_GRAY));
        }

        if (hasCenter(stack)) {
            tooltip.add(Component.literal("Center: (" + getCenterX(stack) + ", " + getCenterZ(stack) + ")")
                    .withStyle(ChatFormatting.GRAY));
        } else {
            tooltip.add(Component.literal("Center: Random")
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
    }
}