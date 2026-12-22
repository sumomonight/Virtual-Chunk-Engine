package io.github.sumomonight.vce.compat.jei;

import io.github.sumomonight.vce.VCEMain;
import io.github.sumomonight.vce.block.ModBlocks;
import io.github.sumomonight.vce.item.ModItems;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * JEI 任意連携プラグイン。
 * JEI 側から @JeiPlugin スキャンでロードされるため、JEI 未導入環境でもエラーなく動作する。
 */
@JeiPlugin
public class VceJeiPlugin implements IModPlugin {

    private static final ResourceLocation PLUGIN_UID =
            ResourceLocation.fromNamespaceAndPath(VCEMain.MOD_ID, "jei_plugin");

    @Override
    public ResourceLocation getPluginUid() {
        return PLUGIN_UID;
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        var guiHelper = registration.getJeiHelpers().getGuiHelper();
        registration.addRecipeCategories(
                new MultiblockRecipeCategory(guiHelper),
                new PrinterRecipeCategory(guiHelper)
        );
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        // 1. マルチブロック構造カテゴリ & Printer 説明タブ
        registration.addRecipes(MultiblockRecipeCategory.RECIPE_TYPE,
                List.of(MultiblockStructureRecipe.createDefault()));
        registration.addRecipes(PrinterRecipeCategory.RECIPE_TYPE,
                List.of(PrinterRecipe.createDefault()));

        // 2. 各ブロック・アイテムの Information ページ
        registration.addIngredientInfo(
                new ItemStack(ModBlocks.CONTROLLER.get()),
                VanillaTypes.ITEM_STACK,
                Component.translatable("jei.virtual_chunk_engine.info.controller.1"),
                Component.translatable("jei.virtual_chunk_engine.info.controller.2"),
                Component.translatable("jei.virtual_chunk_engine.info.controller.3")
        );

        registration.addIngredientInfo(
                new ItemStack(ModBlocks.PART_DRIVE.get()),
                VanillaTypes.ITEM_STACK,
                Component.translatable("jei.virtual_chunk_engine.info.part_drive.1"),
                Component.translatable("jei.virtual_chunk_engine.info.part_drive.2")
        );

        registration.addIngredientInfo(
                new ItemStack(ModBlocks.ITEM_TERMINAL.get()),
                VanillaTypes.ITEM_STACK,
                Component.translatable("jei.virtual_chunk_engine.info.item_terminal.1")
        );

        registration.addIngredientInfo(
                new ItemStack(ModBlocks.CONTROL_TERMINAL.get()),
                VanillaTypes.ITEM_STACK,
                Component.translatable("jei.virtual_chunk_engine.info.control_terminal.1"),
                Component.translatable("jei.virtual_chunk_engine.info.control_terminal.2")
        );

        registration.addIngredientInfo(
                new ItemStack(ModBlocks.JOB_CARD_BUS.get()),
                VanillaTypes.ITEM_STACK,
                Component.translatable("jei.virtual_chunk_engine.info.job_card_bus.1"),
                Component.translatable("jei.virtual_chunk_engine.info.job_card_bus.2")
        );

        registration.addIngredientInfo(
                new ItemStack(ModBlocks.EXPORT_BUS.get()),
                VanillaTypes.ITEM_STACK,
                Component.translatable("jei.virtual_chunk_engine.info.export_bus.1"),
                Component.translatable("jei.virtual_chunk_engine.info.export_bus.2")
        );

        registration.addIngredientInfo(
                new ItemStack(ModBlocks.PRINTER.get()),
                VanillaTypes.ITEM_STACK,
                Component.translatable("jei.virtual_chunk_engine.info.printer.1"),
                Component.translatable("jei.virtual_chunk_engine.info.printer.2")
        );

        registration.addIngredientInfo(
                new ItemStack(ModItems.JOB_CARD.get()),
                VanillaTypes.ITEM_STACK,
                Component.translatable("jei.virtual_chunk_engine.info.job_card.1"),
                Component.translatable("jei.virtual_chunk_engine.info.job_card.2")
        );

        registration.addIngredientInfo(
                new ItemStack(ModItems.SHREDDED_JOB_CARD.get()),
                VanillaTypes.ITEM_STACK,
                Component.translatable("jei.virtual_chunk_engine.info.shredded_job_card.1")
        );
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        registration.addRecipeCatalyst(new ItemStack(ModBlocks.CONTROLLER.get()), MultiblockRecipeCategory.RECIPE_TYPE);
        registration.addRecipeCatalyst(new ItemStack(ModBlocks.PART_DRIVE.get()), MultiblockRecipeCategory.RECIPE_TYPE);
        registration.addRecipeCatalyst(new ItemStack(ModBlocks.ITEM_TERMINAL.get()), MultiblockRecipeCategory.RECIPE_TYPE);
        registration.addRecipeCatalyst(new ItemStack(ModBlocks.CONTROL_TERMINAL.get()), MultiblockRecipeCategory.RECIPE_TYPE);
        registration.addRecipeCatalyst(new ItemStack(ModBlocks.JOB_CARD_BUS.get()), MultiblockRecipeCategory.RECIPE_TYPE);
        registration.addRecipeCatalyst(new ItemStack(ModBlocks.EXPORT_BUS.get()), MultiblockRecipeCategory.RECIPE_TYPE);
        registration.addRecipeCatalyst(new ItemStack(ModBlocks.PRINTER.get()), PrinterRecipeCategory.RECIPE_TYPE);
    }
}
