package io.github.sumomonight.vce.compat.jei;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.sumomonight.vce.VCEMain;
import io.github.sumomonight.vce.block.ControlTerminalBlock;
import io.github.sumomonight.vce.block.ControllerBlock;
import io.github.sumomonight.vce.block.ItemTerminalBlock;
import io.github.sumomonight.vce.block.ModBlocks;
import io.github.sumomonight.vce.block.PartDriveBlock;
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
 * 固定の代表配置を 3D 表示し、上部にペア順不同ルールをテキストで案内する。
 */
public class MultiblockRecipeCategory implements IRecipeCategory<MultiblockStructureRecipe> {

    public static final RecipeType<MultiblockStructureRecipe> RECIPE_TYPE =
            RecipeType.create(VCEMain.MOD_ID, "multiblock_structure", MultiblockStructureRecipe.class);

    public static final int WIDTH = 160;
    public static final int HEIGHT = 104;

    private static final int VIEW_LEFT = 4;
    private static final int VIEW_TOP = 23;
    private static final int VIEW_RIGHT = WIDTH - 4;
    private static final int VIEW_BOTTOM = 91;

    private static final float DEFAULT_YAW = 30.0f;
    private static final float DEFAULT_PITCH = 22.0f;
    private static final float BLOCK_SCALE = 19.0f;

    private final IDrawable background;
    private final IDrawable icon;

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
        builder.addInvisibleIngredients(RecipeIngredientRole.INPUT)
                .addItemStacks(recipe.requiredBlocks());
    }

    @Override
    public void draw(MultiblockStructureRecipe recipe, IRecipeSlotsView recipeSlotsView,
                     GuiGraphics g, double mouseX, double mouseY) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;

        updateRotation(mc, mouseX, mouseY);

        // 上部テキスト（等倍 1.0f でクッキリ表示）
        drawCenteredNoShadow(font, g, Component.translatable("jei.virtual_chunk_engine.multiblock.swap"), WIDTH / 2, 2, 0xFF373737);
        drawCenteredNoShadow(font, g, Component.translatable("jei.virtual_chunk_engine.multiblock.note"), WIDTH / 2, 12, 0xFF555555);

        // JEI 標準の凹みパネル枠
        drawBevelBox(g, VIEW_LEFT, VIEW_TOP, VIEW_RIGHT, VIEW_BOTTOM, 0xFF8B8B8B);

        // 固定代表配置の 3D プレビュー（左ドラッグ自由回転 / 右クリックリセット）
        renderMultiblock3D(mc, g);

        // 下部操作ヒント（等倍 1.0f でクッキリ表示）
        drawCenteredNoShadow(font, g, Component.translatable("jei.virtual_chunk_engine.multiblock.drag"),
                WIDTH / 2, 95, 0xFF404040);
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

    private void renderMultiblock3D(Minecraft mc, GuiGraphics g) {
        BlockState drive = ModBlocks.PART_DRIVE.get().defaultBlockState()
                .setValue(PartDriveBlock.FACING, Direction.SOUTH);
        BlockState itemTerm = ModBlocks.ITEM_TERMINAL.get().defaultBlockState()
                .setValue(ItemTerminalBlock.FACING, Direction.SOUTH);
        BlockState ctrlTerm = ModBlocks.CONTROL_TERMINAL.get().defaultBlockState()
                .setValue(ControlTerminalBlock.FACING, Direction.SOUTH);
        BlockState jobBus = ModBlocks.JOB_CARD_BUS.get().defaultBlockState();
        BlockState exportBus = ModBlocks.EXPORT_BUS.get().defaultBlockState();
        BlockState controller = ModBlocks.CONTROLLER.get().defaultBlockState()
                .setValue(ControllerBlock.FACING, Direction.SOUTH);

        g.flush();

        BlockRenderDispatcher dispatcher = mc.getBlockRenderer();
        MultiBufferSource.BufferSource buffers = g.bufferSource();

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
        // 上段: Drive | ItemTerminal | ControlTerminal
        renderBlock(dispatcher, buffers, local, drive, -1, 1, 0);
        renderBlock(dispatcher, buffers, local, itemTerm, 0, 1, 0);
        renderBlock(dispatcher, buffers, local, ctrlTerm, 1, 1, 0);

        // 下段: JobCardBus | Controller | ExportBus
        renderBlock(dispatcher, buffers, local, jobBus, -1, 0, 0);
        renderBlock(dispatcher, buffers, local, controller, 0, 0, 0);
        renderBlock(dispatcher, buffers, local, exportBus, 1, 0, 0);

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
