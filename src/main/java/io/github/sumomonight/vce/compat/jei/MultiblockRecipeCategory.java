package io.github.sumomonight.vce.compat.jei;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.sumomonight.vce.VCEMain;
import io.github.sumomonight.vce.block.ControllerBlock;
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
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

/**
 * JEI 標準デザインに統一した 3D 自由回転マルチブロックカテゴリ。
 * 下部のスロットバーは置かず、左の Catalyst 欄と addInvisibleIngredients で検索性を維持する。
 */
public class MultiblockRecipeCategory implements IRecipeCategory<MultiblockStructureRecipe> {

    public static final RecipeType<MultiblockStructureRecipe> RECIPE_TYPE =
            RecipeType.create(VCEMain.MOD_ID, "multiblock_structure", MultiblockStructureRecipe.class);

    public static final int WIDTH = 154;
    public static final int HEIGHT = 114;

    private static final int VIEW_LEFT = 4;
    private static final int VIEW_TOP = 2;
    private static final int VIEW_RIGHT = WIDTH - 4;
    private static final int VIEW_BOTTOM = 86;

    private static final float DEFAULT_YAW = 30.0f;
    private static final float DEFAULT_PITCH = 22.0f;
    private static final float BLOCK_SCALE = 21.0f;

    private final IDrawable background;
    private final IDrawable icon;

    // 自由回転状態（自動回転なし）
    private float yaw = DEFAULT_YAW;
    private float pitch = DEFAULT_PITCH;
    private boolean wasDragging = false;
    private boolean wasRightDown = false;
    private double lastMouseX = 0.0;
    private double lastMouseY = 0.0;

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
    public void setRecipe(IRecipeLayoutBuilder builder, MultiblockStructureRecipe recipe, IFocusGroup focuses) {
        // 下部のスロットバーをなくしつつ、全6ブロックからのレシピ検索(R/U)を維持
        builder.addInvisibleIngredients(RecipeIngredientRole.INPUT)
                .addItemStacks(recipe.requiredBlocks());
    }

    @Override
    public void draw(MultiblockStructureRecipe recipe, IRecipeSlotsView recipeSlotsView,
                     GuiGraphics g, double mouseX, double mouseY) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;

        updateRotation(mc, mouseX, mouseY);

        // JEI 標準の凹みパネル枠（背景は JEI 本体のライトグレーをそのまま活かす）
        drawBevelBox(g, VIEW_LEFT, VIEW_TOP, VIEW_RIGHT, VIEW_BOTTOM, 0xFF8B8B8B);

        // 3D マルチブロック描画（3.0秒ごとに Terminal ペア & Bus ペアを同時交互切替）
        boolean swapped = ((System.currentTimeMillis() / 3000L) & 1L) == 1L;
        renderMultiblock3D(mc, g, swapped);

        // ビュー内の控えめな操作ヒント & パターン番号
        g.pose().pushPose();
        g.pose().translate(VIEW_LEFT + 3, VIEW_BOTTOM - 8, 300);
        g.pose().scale(0.65f, 0.65f, 1.0f);
        g.drawString(font, Component.translatable("jei.virtual_chunk_engine.multiblock.drag"),
                0, 0, 0xFF404040, false);
        g.pose().popPose();

        String cycleTag = swapped ? "2/2" : "1/2";
        g.pose().pushPose();
        g.pose().translate(VIEW_RIGHT - 3, VIEW_TOP + 3, 300);
        g.pose().scale(0.7f, 0.7f, 1.0f);
        g.drawString(font, cycleTag, -font.width(cycleTag), 0, 0xFF404040, false);
        g.pose().popPose();

        // 下部ルール説明（JEI 標準のダークグレー文字）
        g.pose().pushPose();
        g.pose().translate(WIDTH / 2.0f, 91.0f, 0.0f);
        g.pose().scale(0.82f, 0.82f, 1.0f);
        drawCenteredNoShadow(font, g, Component.translatable("jei.virtual_chunk_engine.multiblock.swap"), 0, 0, 0xFF373737);
        drawCenteredNoShadow(font, g, Component.translatable("jei.virtual_chunk_engine.multiblock.note"), 0, 12, 0xFF555555);
        g.pose().popPose();
    }

    private static void drawBevelBox(GuiGraphics g, int x0, int y0, int x1, int y1, int innerFill) {
        g.fill(x0 - 1, y0 - 1, x1, y1, 0xFF373737);
        g.fill(x0, y0, x1 + 1, y1 + 1, 0xFFFFFFFF);
        g.fill(x0, y0, x1, y1, innerFill);
    }

    private static void drawCenteredNoShadow(Font font, GuiGraphics g, Component text, int cx, int y, int color) {
        g.drawString(font, text, cx - font.width(text) / 2, y, color, false);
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

    private void renderMultiblock3D(Minecraft mc, GuiGraphics g, boolean swapped) {
        BlockState drive = ModBlocks.PART_DRIVE.get().defaultBlockState();
        BlockState itemTerm = ModBlocks.ITEM_TERMINAL.get().defaultBlockState();
        BlockState ctrlTerm = ModBlocks.CONTROL_TERMINAL.get().defaultBlockState();
        BlockState jobBus = ModBlocks.JOB_CARD_BUS.get().defaultBlockState();
        BlockState exportBus = ModBlocks.EXPORT_BUS.get().defaultBlockState();
        BlockState controller = ModBlocks.CONTROLLER.get().defaultBlockState()
                .setValue(ControllerBlock.FACING, Direction.SOUTH);

        BlockState slotB = swapped ? ctrlTerm : itemTerm;
        BlockState slotC = swapped ? itemTerm : ctrlTerm;
        BlockState slotD = swapped ? exportBus : jobBus;
        BlockState slotF = swapped ? jobBus : exportBus;

        // 先に背景描画をフラッシュしてシザーなしで確実に描画する
        g.flush();

        BlockRenderDispatcher dispatcher = mc.getBlockRenderer();
        MultiBufferSource.BufferSource buffers = g.bufferSource();

        // モデルビュー行列に JEI のオフセット(g.pose())を含めて 3D 描画
        PoseStack modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        Matrix4f guiMat = new Matrix4f(g.pose().last().pose());
        modelView.mulPoseMatrix(guiMat);
        modelView.translate((VIEW_LEFT + VIEW_RIGHT) * 0.5f, (VIEW_TOP + VIEW_BOTTOM) * 0.5f + 2.0f, 200.0f);
        modelView.scale(BLOCK_SCALE, -BLOCK_SCALE, BLOCK_SCALE);
        modelView.mulPose(Axis.XP.rotationDegrees(pitch));
        modelView.mulPose(Axis.YP.rotationDegrees(yaw));
        modelView.translate(-0.5f, -1.0f, -0.5f);
        RenderSystem.applyModelViewMatrix();

        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        Lighting.setupFor3DItems();

        PoseStack local = new PoseStack();
        // 上段: Drive | Terminal | Terminal
        renderBlock(dispatcher, buffers, local, drive, -1, 1, 0);
        renderBlock(dispatcher, buffers, local, slotB, 0, 1, 0);
        renderBlock(dispatcher, buffers, local, slotC, 1, 1, 0);

        // 下段: Bus | Controller | Bus
        renderBlock(dispatcher, buffers, local, slotD, -1, 0, 0);
        renderBlock(dispatcher, buffers, local, controller, 0, 0, 0);
        renderBlock(dispatcher, buffers, local, slotF, 1, 0, 0);

        buffers.endBatch();

        Lighting.setupFor3DItems();
        RenderSystem.disableDepthTest();
        modelView.popPose();
        RenderSystem.applyModelViewMatrix();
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
