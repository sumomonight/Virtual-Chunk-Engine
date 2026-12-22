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
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

/**
 * JEI 標準デザインに統一した JobCard Printer 専用の説明タブ。
 */
public class PrinterRecipeCategory implements IRecipeCategory<PrinterRecipe> {

    public static final RecipeType<PrinterRecipe> RECIPE_TYPE =
            RecipeType.create(VCEMain.MOD_ID, "printer_info", PrinterRecipe.class);

    public static final int WIDTH = 154;
    public static final int HEIGHT = 122;

    private static final int VIEW_LEFT = 4;
    private static final int VIEW_TOP = 2;
    private static final int VIEW_RIGHT = WIDTH - 4;
    private static final int VIEW_BOTTOM = 68;

    private static final int IN_SLOT_X = 36;
    private static final int OUT_SLOT_X = 102;
    private static final int SLOT_Y = 101;

    private static final float DEFAULT_YAW = 34.0f;
    private static final float DEFAULT_PITCH = 22.0f;
    private static final float BLOCK_SCALE = 18.0f;

    private final IDrawable background;
    private final IDrawable icon;
    private final IDrawable slotDrawable;

    private float yaw = DEFAULT_YAW;
    private float pitch = DEFAULT_PITCH;
    private boolean wasDragging = false;
    private boolean wasRightDown = false;
    private double lastMouseX = 0.0;
    private double lastMouseY = 0.0;

    public PrinterRecipeCategory(IGuiHelper guiHelper) {
        this.background = guiHelper.createBlankDrawable(WIDTH, HEIGHT);
        this.icon = guiHelper.createDrawableIngredient(VanillaTypes.ITEM_STACK, new ItemStack(ModBlocks.PRINTER.get()));
        this.slotDrawable = guiHelper.getSlotDrawable();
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
        builder.addSlot(RecipeIngredientRole.INPUT, IN_SLOT_X, SLOT_Y)
                .setBackground(slotDrawable, -1, -1)
                .addItemStack(recipe.inputCard());
        builder.addSlot(RecipeIngredientRole.OUTPUT, OUT_SLOT_X, SLOT_Y)
                .setBackground(slotDrawable, -1, -1)
                .addItemStack(recipe.outputCard());
    }

    @Override
    public void draw(PrinterRecipe recipe, IRecipeSlotsView recipeSlotsView,
                     GuiGraphics g, double mouseX, double mouseY) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;

        updateRotation(mc, mouseX, mouseY);

        // JEI 標準の凹みパネル枠
        drawBevelBox(g, VIEW_LEFT, VIEW_TOP, VIEW_RIGHT, VIEW_BOTTOM, 0xFF8B8B8B);

        // 3D プレビュー（青＝前面IN / Printer / 橙＝背面OUT）
        renderPrinter3D(mc, g);

        // 操作ヒント
        g.pose().pushPose();
        g.pose().translate(VIEW_LEFT + 3, VIEW_BOTTOM - 8, 300);
        g.pose().scale(0.65f, 0.65f, 1.0f);
        g.drawString(font, Component.translatable("jei.virtual_chunk_engine.multiblock.drag"),
                0, 0, 0xFF404040, false);
        g.pose().popPose();

        // 説明文（JEI 標準ダークグレー文字）
        g.pose().pushPose();
        g.pose().translate(WIDTH / 2.0f, 72.0f, 0.0f);
        g.pose().scale(0.76f, 0.76f, 1.0f);
        drawCenteredNoShadow(font, g, Component.translatable("jei.virtual_chunk_engine.printer.desc1"), 0, 0, 0xFF373737);
        drawCenteredNoShadow(font, g, Component.translatable("jei.virtual_chunk_engine.printer.desc2"), 0, 11, 0xFF555555);
        g.pose().popPose();

        // 入出力矢印・ラベル
        drawCenteredNoShadow(font, g, Component.literal("→"), WIDTH / 2, SLOT_Y + 4, 0xFF373737);
        g.pose().pushPose();
        g.pose().translate(IN_SLOT_X + 8, SLOT_Y - 7, 0);
        g.pose().scale(0.68f, 0.68f, 1.0f);
        drawCenteredNoShadow(font, g, Component.literal("FRONT (IN)"), 0, 0, 0xFF373737);
        g.pose().popPose();

        g.pose().pushPose();
        g.pose().translate(OUT_SLOT_X + 8, SLOT_Y - 7, 0);
        g.pose().scale(0.68f, 0.68f, 1.0f);
        drawCenteredNoShadow(font, g, Component.literal("BACK (OUT)"), 0, 0, 0xFF373737);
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

    private void renderPrinter3D(Minecraft mc, GuiGraphics g) {
        BlockState printer = ModBlocks.PRINTER.get().defaultBlockState()
                .setValue(PrinterBlock.FACING, Direction.SOUTH);
        BlockState inputBlock = Blocks.LIGHT_BLUE_CONCRETE.defaultBlockState();
        BlockState outputBlock = Blocks.ORANGE_CONCRETE.defaultBlockState();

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
        modelView.translate(-0.5f, -0.5f, -0.5f);
        RenderSystem.applyModelViewMatrix();

        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        Lighting.setupFor3DItems();

        PoseStack local = new PoseStack();
        renderBlock(dispatcher, buffers, local, inputBlock, 0, 0, 1);
        renderBlock(dispatcher, buffers, local, printer, 0, 0, 0);
        renderBlock(dispatcher, buffers, local, outputBlock, 0, 0, -1);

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
