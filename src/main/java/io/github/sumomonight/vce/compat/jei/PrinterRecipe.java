package io.github.sumomonight.vce.compat.jei;

import io.github.sumomonight.vce.item.JobCardBaseItem;
import io.github.sumomonight.vce.item.ModItems;
import net.minecraft.world.item.ItemStack;

/** JEI の Printer 説明タブ用レシピデータ */
public record PrinterRecipe(ItemStack inputCard, ItemStack outputCard) {

    public static PrinterRecipe createDefault() {
        ItemStack in = new ItemStack(ModItems.JOB_CARD.get());
        ItemStack out = new ItemStack(ModItems.JOB_CARD.get());
        JobCardBaseItem.setSeed(out, 123456789L);
        JobCardBaseItem.setCenter(out, 0, 0);
        return new PrinterRecipe(in, out);
    }
}
