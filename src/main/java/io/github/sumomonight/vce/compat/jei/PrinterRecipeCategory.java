package io.github.sumomonight.vce.compat.jei;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.sumomonight.vce.VCEMain;
import io.github.sumomonight.vce.block.ModBlocks;
import io.github.sumomonight.vce.block.PrinterBlock;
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
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;
import org.lwjgl.glfw.GLFW;

/**
 * JobCard Printer 専用の JEI 説明タブ。
 * 前面搬入 → Printer → 背面搬出 の立体プレビューと、入出力スロット・動作説明を表示する。
 */
public class PrinterRecipeCategory implements IRecipeCategory<PrinterRecipe> {

    public static final RecipeType<PrinterRecipe> RECIPE_TYPE =
            RecipeType.create(VCEMain.MOD_ID, "printer_info", PrinterRecipe.class);

    public static final int WIDTH = 166;
    public static final int HEIGHT = 148;

    private static final int VIEW_LEFT = 6;
    private static final int VIEW_TOP = 16;
    private static final int VIEW_RIGHT = WIDTH - 6;
    private static final int VIEW_BOTTOM = 78;

    private static final int IN_SLOT_X = 42;
    private static final int OUT_SLOT_X = 108;
    private static final int SLOT_Y = 122;

    private static final float DEFAULT_YAW = 32.0f;
    private static final float DEFAULT_PITCH = 22.0f;
    private static final float BLOCK_SCALE = 20.0f;

    private final IDrawable background;
    private final IDrawable icon;

    private float yaw = DEFAULT_YAW;
    private float pitch = DEFAULT_PITCH;
    private boolean wasDragging = false;
    private boolean wasRightDown = false;
    private double lastMouseX = 0.0;
    private double lastMouseY = 0.0;

    public PrinterRecipeCategory(IGuiHelper guiHelper) {
        this.background = guiHelper.createBlankDrawable(WIDTH, HEIGHT);
        this.icon = guiHelper.createDrawableIngredient(VanillaTypes.ITEM_STACK, new ItemStack(ModBlocks.PRINTER.get()));
    }

    @Override
    public RecipeType<PrinterRecipe> getRecipeType() {
        return RECIPE_TYPE;
    }

    @Override
    public Component getTitle() {
        return Component.translatable("jei.virtual_chunk_engine.printer.title");
    }

    @Override
    public IDrawable getBackground() {
        return background;
    }

    @Override
    public int getWidth() {
        return WIDTH;
    }

    @Override
    public int getHeight() {
        return HEIGHT;
    }

    @Override
    public IDrawable getIcon() {
        return icon;
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, PrinterRecipe recipe, IFocusGroup focuses) {
        builder.addSlot(RecipeIngredientRole.INPUT, IN_SLOT_X, SLOT_Y).addItemStack(recipe.inputCard());
        builder.addSlot(RecipeIngredientRole.OUTPUT, OUT_SLOT_X, SLOT_Y).addItemStack(recipe.outputCard());
    }

    @Override
    public void draw(PrinterRecipe recipe, IRecipeSlotsView recipeSlotsView,
                     GuiGraphics g, double mouseX, double mouseY) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;

        updateRotation(mc, mouseX, mouseY);

        // ダークパネル背景（他 VCE 画面と統一）
        g.fill(0, 0, WIDTH, HEIGHT, 0xFF2B2B2B);
        g.fill(2, 2, WIDTH - 2, HEIGHT - 2, 0xFF3C3F41);

        // 3D ビュー枠
        g.fill(VIEW_LEFT - 1, VIEW_TOP - 1, VIEW_RIGHT + 1, VIEW_BOTTOM + 1, 0xFF141517);
        g.fill(VIEW_LEFT, VIEW_TOP, VIEW_RIGHT, VIEW_BOTTOM, 0xFF1C1E21);

        // タイトル
        g.drawCenteredString(font, Component.translatable("jei.virtual_chunk_engine.printer.header"),
                WIDTH / 2, 5, 0xFFE0E0E0);

        // 前面(IN) / Printer / 背面(OUT) の 3D プレビュー
        renderPrinter3D(mc, g);

        // ビュー内操作ヒント
        g.pose().pushPose();
        g.pose().translate(VIEW_LEFT + 3, VIEW_BOTTOM - 8, 200);
        g.pose().scale(0.65f, 0.65f, 1.0f);
        g.drawString(font, Component.translatable("jei.virtual_chunk_engine.multiblock.drag"),
                0, 0, 0xFFAAAAAA, false);
        g.pose().popPose();

        // 説明文
        g.pose().pushPose();
        g.pose().translate(WIDTH / 2.0f, 82.0f, 0.0f);
        g.pose().scale(0.8f, 0.8f, 1.0f);
        g.drawCenteredString(font, Component.translatable("jei.virtual_chunk_engine.printer.desc1"),
                0, 0, 0xFF88CCFF);
        g.drawCenteredString(font, Component.translatable("jei.virtual_chunk_engine.printer.desc2"),
                0, 12, 0xFFCCCCCC);
        g.drawCenteredString(font, Component.translatable("jei.virtual_chunk_engine.printer.desc3"),
                0, 24, 0xFFFFDD66);
        g.pose().popPose();

        // 入出力スロット枠（18x18外枠 + 16x16内側）
        drawSlotFrame(g, IN_SLOT_X - 1, SLOT_Y - 1, 0xFF1F303B);
        drawSlotFrame(g, OUT_SLOT_X - 1, SLOT_Y - 1, 0xFF3B2C1F);

        g.drawCenteredString(font, "IN -> OUT", WIDTH / 2, SLOT_Y + 4, 0xFFE0E0E0);
        g.pose().pushPose();
        g.pose().translate(IN_SLOT_X + 8, SLOT_Y - 9, 0);
        g.pose().scale(0.7f, 0.7f, 1.0f);
        g.drawCenteredString(font, "FRONT", 0, 0, 0xFF88CCFF);
        g.pose().popPose();

        g.pose().pushPose();
        g.pose().translate(OUT_SLOT_X + 8, SLOT_Y - 9, 0);
        g.pose().scale(0.7f, 0.7f, 1.0f);
        g.drawCenteredString(font, "BACK", 0, 0, 0xFFFFBB77);
        g.pose().popPose();
    }

    private static void drawSlotFrame(GuiGraphics g, int x, int y, int innerColor) {
        g.fill(x, y, x + 18, y + 18, 0xFF141517);
        g.fill(x + 1, y + 1, x + 17, y + 17, innerColor);
    }

    private void updateRotation(Minecraft mc, double mouseX, double mouseY) {
        long window = mc.getWindow().getWindow();
        boolean leftDown = GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        boolean rightDown = GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
        boolean insideView = mouseX >= VIEW_LEFT && mouseX <= VIEW_RIGHT && mouseY >= VIEW_TOP && mouseY <= VIEW_BOTTOM;

        if (rightDown && !wasRightDown && insideView) {
            yaw = DEFAULT_YAW;
            pitch = DEFAULT_PITCH;
        }
        wasRightDown = rightDown;

        if (leftDown && (wasDragging || insideView)) {
            if (wasDragging) {
                yaw += (float) ((mouseX - lastMouseX) * 0.9);
                pitch = Mth.clamp(pitch + (float) ((mouseY - lastMouseY) * 0.9), -80.0f, 80.0f);
            }
            wasDragging = true;
        } else {
            wasDragging = false;
        }
        lastMouseX = mouseX;
        lastMouseY = mouseY;
    }

    private void renderPrinter3D(Minecraft mc, GuiGraphics g) {
        BlockState printer = ModBlocks.PRINTER.get().defaultBlockState()
                .setValue(PrinterBlock.FACING, Direction.SOUTH);
        BlockState inputChest = Blocks.LIGHT_BLUE_CONCRETE.defaultBlockState();
        BlockState outputChest = Blocks.ORANGE_CONCRETE.defaultBlockState();

        BlockRenderDispatcher dispatcher = mc.getBlockRenderer();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();

        g.enableScissor(VIEW_LEFT, VIEW_TOP, VIEW_RIGHT, VIEW_BOTTOM);
        RenderSystem.enableDepthTest();
        Lighting.setupForEntityInInventory();

        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate((VIEW_LEFT + VIEW_RIGHT) * 0.5f, (VIEW_TOP + VIEW_BOTTOM) * 0.5f + 2.0f, 150.0f);
        pose.scale(BLOCK_SCALE, -BLOCK_SCALE, BLOCK_SCALE);
        pose.mulPose(Axis.XP.rotationDegrees(pitch));
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        pose.translate(-0.5f, -0.5f, -0.5f);

        // 手前(z=+1): 前面搬入 / 中央(z=0): Printer / 奥(z=-1): 背面搬出
        renderBlock(dispatcher, buffers, pose, inputChest, 0, 0, 1);
        renderBlock(dispatcher, buffers, pose, printer, 0, 0, 0);
        renderBlock(dispatcher, buffers, pose, outputChest, 0, 0, -1);

        pose.popPose();
        buffers.endBatch();

        Lighting.setupFor3DItems();
        RenderSystem.disableDepthTest();
        g.disableScissor();
    }

    private static void renderBlock(BlockRenderDispatcher dispatcher, MultiBufferSource.BufferSource buffers,
                                    PoseStack pose, BlockState state, int x, int y, int z) {
        pose.pushPose();
        pose.translate(x, y, z);
        dispatcher.renderSingleBlock(state, pose, buffers,
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
        pose.popPose();
    }
}
