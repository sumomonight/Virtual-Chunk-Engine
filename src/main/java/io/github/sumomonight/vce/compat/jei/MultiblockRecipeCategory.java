package io.github.sumomonight.vce.compat.jei;

import io.github.sumomonight.vce.VCEMain;
import io.github.sumomonight.vce.block.ModBlocks;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * 3x2x1 マルチブロック構造（正面視）を表示する JEI レシピカテゴリ。
 * <pre>
 *   上段: Drive     Terminal     Terminal  (Item / Control 順不同)
 *   下段: Bus       Controller   Bus       (Job / Export 順不同)
 * </pre>
 */
public class MultiblockRecipeCategory implements IRecipeCategory<MultiblockStructureRecipe> {

    public static final RecipeType<MultiblockStructureRecipe> RECIPE_TYPE =
            RecipeType.create(VCEMain.MOD_ID, "multiblock_structure", MultiblockStructureRecipe.class);

    public static final int WIDTH = 160;
    public static final int HEIGHT = 112;

    private static final int COL_LEFT = 45;
    private static final int COL_CENTER = 72;
    private static final int COL_RIGHT = 99;
    private static final int ROW_TOP = 26;
    private static final int ROW_BOTTOM = 51;

    private final IDrawable background;
    private final IDrawable icon;

    public MultiblockRecipeCategory(IGuiHelper guiHelper) {
        this.background = guiHelper.createBlankDrawable(WIDTH, HEIGHT);
        this.icon = guiHelper.createDrawableIngredient(VanillaTypes.ITEM_STACK, new ItemStack(ModBlocks.CONTROLLER.get()));
    }

    @Override
    public RecipeType<MultiblockStructureRecipe> getRecipeType() {
        return RECIPE_TYPE;
    }

    @Override
    public Component getTitle() {
        return Component.translatable("jei.virtual_chunk_engine.multiblock.title");
    }

    @Override
    public IDrawable getBackground() {
        return background;
    }

    @Override
    public IDrawable getIcon() {
        return icon;
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, MultiblockStructureRecipe recipe, IFocusGroup focuses) {
        builder.addSlot(RecipeIngredientRole.INPUT, COL_LEFT, ROW_TOP).addItemStacks(recipe.slotA());
        builder.addSlot(RecipeIngredientRole.INPUT, COL_CENTER, ROW_TOP).addItemStacks(recipe.slotB());
        builder.addSlot(RecipeIngredientRole.INPUT, COL_RIGHT, ROW_TOP).addItemStacks(recipe.slotC());

        builder.addSlot(RecipeIngredientRole.INPUT, COL_LEFT, ROW_BOTTOM).addItemStacks(recipe.slotD());
        builder.addSlot(RecipeIngredientRole.INPUT, COL_CENTER, ROW_BOTTOM).addItemStacks(recipe.slotE());
        builder.addSlot(RecipeIngredientRole.INPUT, COL_RIGHT, ROW_BOTTOM).addItemStacks(recipe.slotF());
    }

    @Override
    public void draw(MultiblockStructureRecipe recipe, IRecipeSlotsView recipeSlotsView,
                     GuiGraphics g, double mouseX, double mouseY) {
        Font font = Minecraft.getInstance().font;

        // 他の VCE 画面と統一感のあるダークパネル背景
        g.fill(0, 0, WIDTH, HEIGHT, 0xFF2B2B2B);
        g.fill(2, 2, WIDTH - 2, HEIGHT - 2, 0xFF3C3F41);

        // タイトル（正面視ラベル）
        Component frontLabel = Component.translatable("jei.virtual_chunk_engine.multiblock.front");
        g.drawCenteredString(font, frontLabel, WIDTH / 2, 6, 0xFFE0E0E0);

        // 3x2 スロット枠（18x18 外枠 + 16x16 内側）
        int[][] slots = {
                {COL_LEFT, ROW_TOP}, {COL_CENTER, ROW_TOP}, {COL_RIGHT, ROW_TOP},
                {COL_LEFT, ROW_BOTTOM}, {COL_CENTER, ROW_BOTTOM}, {COL_RIGHT, ROW_BOTTOM}
        };

        for (int i = 0; i < slots.length; i++) {
            int sx = slots[i][0] - 1;
            int sy = slots[i][1] - 1;
            g.fill(sx, sy, sx + 18, sy + 18, 0xFF141517);
            g.fill(sx + 1, sy + 1, sx + 17, sy + 17, 0xFF202224);
        }

        // 上段左(D)・上段中右(T)・下段左右(B)・下段中(C)の識別ラベル
        g.drawString(font, "D", COL_LEFT - 11, ROW_TOP + 4, 0xFFCCCCCC, false);
        g.drawString(font, "T", COL_CENTER + 5, ROW_TOP - 9, 0xFF88CCFF, false);
        g.drawString(font, "T", COL_RIGHT + 20, ROW_TOP + 4, 0xFF88CCFF, false);
        g.drawString(font, "B", COL_LEFT - 11, ROW_BOTTOM + 4, 0xFFFFDD66, false);
        g.drawString(font, "C", COL_CENTER + 5, ROW_BOTTOM + 19, 0xFF88FF88, false);
        g.drawString(font, "B", COL_RIGHT + 20, ROW_BOTTOM + 4, 0xFFFFDD66, false);

        // 構造ルール説明
        g.drawCenteredString(font, Component.translatable("jei.virtual_chunk_engine.multiblock.swap"),
                WIDTH / 2, 82, 0xFFFFDD66);
        g.drawCenteredString(font, Component.translatable("jei.virtual_chunk_engine.multiblock.note"),
                WIDTH / 2, 95, 0xFFBBBBBB);
    }
}
