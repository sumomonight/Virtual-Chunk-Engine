package io.github.sumomonight.vce.compat.jei;

import io.github.sumomonight.vce.block.ModBlocks;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** JEI に表示する VCE マルチブロック構造の定義データ */
public record MultiblockStructureRecipe(
        List<ItemStack> slotA,
        List<ItemStack> slotB,
        List<ItemStack> slotC,
        List<ItemStack> slotD,
        List<ItemStack> slotE,
        List<ItemStack> slotF
) {
    public static MultiblockStructureRecipe createDefault() {
        ItemStack drive = new ItemStack(ModBlocks.PART_DRIVE.get());
        ItemStack itemTerm = new ItemStack(ModBlocks.ITEM_TERMINAL.get());
        ItemStack controller = new ItemStack(ModBlocks.CONTROLLER.get());
        ItemStack controlTerm = new ItemStack(ModBlocks.CONTROL_TERMINAL.get());
        ItemStack jobBus = new ItemStack(ModBlocks.JOB_CARD_BUS.get());
        ItemStack exportBus = new ItemStack(ModBlocks.EXPORT_BUS.get());

        // C / D / F の 3 枠は ControlTerminal / JobCardBus / ExportBus を各1個ずつ任意に入れ替え可能
        return new MultiblockStructureRecipe(
                List.of(drive),
                List.of(itemTerm),
                List.of(controlTerm, jobBus, exportBus),
                List.of(jobBus, exportBus, controlTerm),
                List.of(controller),
                List.of(exportBus, controlTerm, jobBus)
        );
    }
}
