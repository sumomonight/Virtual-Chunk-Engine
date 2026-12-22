package io.github.sumomonight.vce.compat.jei;

import io.github.sumomonight.vce.block.ModBlocks;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** JEI に表示する VCE マルチブロック構造の定義データ */
public record MultiblockStructureRecipe(List<ItemStack> requiredBlocks) {

    public static MultiblockStructureRecipe createDefault() {
        return new MultiblockStructureRecipe(List.of(
                new ItemStack(ModBlocks.PART_DRIVE.get()),
                new ItemStack(ModBlocks.ITEM_TERMINAL.get()),
                new ItemStack(ModBlocks.CONTROL_TERMINAL.get()),
                new ItemStack(ModBlocks.JOB_CARD_BUS.get()),
                new ItemStack(ModBlocks.CONTROLLER.get()),
                new ItemStack(ModBlocks.EXPORT_BUS.get())
        ));
    }
}
