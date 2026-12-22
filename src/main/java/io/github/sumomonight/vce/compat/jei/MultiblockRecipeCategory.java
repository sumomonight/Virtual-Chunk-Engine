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
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * JetMekanismMultiblocks 風の立体・自由回転プレビュー付き JEI マルチブロックカテゴリ。
 * <pre>
 *   上段: Drive     Terminal    Terminal  (Item / Control 順不同で交互表示)
 *   下段: Bus       Controller  Bus       (Job / Export 順不同で交互表示)
 * </pre>
 */
public class MultiblockRecipeCategory implements IRecipeCategory<MultiblockStructureRecipe> {

    public static final RecipeType<MultiblockStructureRecipe> RECIPE_TYPE =
            RecipeType.create(VCEMain.MOD_ID, "multiblock_structure", MultiblockStructureRecipe.class);

    public static final int WIDTH = 166;
    public static final int HEIGHT = 152;

    private static final int VIEW_LEFT = 6;
    private static final int VIEW_TOP = 16;
    private static final int VIEW_RIGHT = WIDTH - 6;
    private static final int VIEW_BOTTOM = 104;

    private static final int SLOTS_START_X = 29; // (166 - 6*18) / 2 = 29
    private static final int SLOTS_Y = 129;

    private static final float DEFAULT_YAW = 28.0f;
    private static final float DEFAULT_PITCH = 22.0f;
    private static final float BLOCK_SCALE = 24.0f;

    private final IDrawable background;
    private final IDrawable icon;

    // 自由回転状態（全インスタンス共通で滑らかに保持）
    private float yaw = DEFAULT_YAW;
    private float pitch = DEFAULT_PITCH;
    private boolean autoRotate = true;
    private boolean wasDragging = false;
    private boolean wasRightDown = false;
    private double lastMouseX = 0.0;
    private double lastMouseY = 0.0;
    private long lastFrameNanos = System.nanoTime();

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
        List<ItemStack> items = recipe.requiredBlocks();
        for (int i = 0; i < items.size(); i++) {
            builder.addSlot(RecipeIngredientRole.INPUT, SLOTS_START_X + i * 18 + 1, SLOTS_Y)
                    .addItemStack(items.get(i));
        }
    }

    @Override
    public void draw(MultiblockStructureRecipe recipe, IRecipeSlotsView recipeSlotsView,
                     GuiGraphics g, double mouseX, double mouseY) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;

        updateRotation(mc, mouseX, mouseY);

        // ダークパネル背景（他 VCE 画面と統一）
        g.fill(0, 0, WIDTH, HEIGHT, 0xFF2B2B2B);
        g.fill(2, 2, WIDTH - 2, HEIGHT - 2, 0xFF3C3F41);

        // 3D ビュー背景
        g.fill(VIEW_LEFT - 1, VIEW_TOP - 1, VIEW_RIGHT + 1, VIEW_BOTTOM + 1, 0xFF141517);
        g.fill(VIEW_LEFT, VIEW_TOP, VIEW_RIGHT, VIEW_BOTTOM, 0xFF1C1E21);

        // タイトル
        g.drawCenteredString(font, Component.translatable("jei.virtual_chunk_engine.multiblock.front"),
                WIDTH / 2, 5, 0xFFE0E0E0);

        // 3D マルチブロック描画（1.5秒ごとに Terminal ペア & Bus ペアを交互入れ替え）
        renderMultiblock3D(mc, g);

        // ビュー内の操作ヒント
        g.pose().pushPose();
        g.pose().translate(VIEW_LEFT + 3, VIEW_BOTTOM - 8, 200);
        g.pose().scale(0.65f, 0.65f, 1.0f);
        g.drawString(font, Component.translatable("jei.virtual_chunk_engine.multiblock.drag"),
                0, 0, 0xFFAAAAAA, false);
        g.pose().popPose();

        // 構造ルール説明（英語・日本語どちらでも枠内に収まるよう軽く縮小）
        g.pose().pushPose();
        g.pose().translate(WIDTH / 2.0f, 107.0f, 0.0f);
        g.pose().scale(0.85f, 0.85f, 1.0f);
        g.drawCenteredString(font, Component.translatable("jei.virtual_chunk_engine.multiblock.swap"),
                0, 0, 0xFFFFDD66);
        g.drawCenteredString(font, Component.translatable("jei.virtual_chunk_engine.multiblock.note"),
                0, 12, 0xFFBBBBBB);
        g.pose().popPose();

        // 必要ブロック一覧スロット枠（6個・18x18外枠 + 16x16内側）
        for (int i = 0; i < 6; i++) {
            int sx = SLOTS_START_X + i * 18;
            int sy = SLOTS_Y - 1;
            g.fill(sx, sy, sx + 18, sy + 18, 0xFF141517);
            g.fill(sx + 1, sy + 1, sx + 17, sy + 17, 0xFF202224);
        }
    }

    private void updateRotation(Minecraft mc, double mouseX, double mouseY) {
        long now = System.nanoTime();
        float dt = Math.min(0.1f, (now - lastFrameNanos) / 1_000_000_000.0f);
        lastFrameNanos = now;

        long window = mc.getWindow().getWindow();
        boolean leftDown = GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        boolean rightDown = GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
        boolean insideView = mouseX >= VIEW_LEFT && mouseX <= VIEW_RIGHT && mouseY >= VIEW_TOP && mouseY <= VIEW_BOTTOM;

        // 右クリックで初期角度 & 自動回転リセット
        if (rightDown && !wasRightDown && insideView) {
            yaw = DEFAULT_YAW;
            pitch = DEFAULT_PITCH;
            autoRotate = true;
        }
        wasRightDown = rightDown;

        // 左ドラッグで自由回転
        if (leftDown && (wasDragging || insideView)) {
            if (wasDragging) {
                double dx = mouseX - lastMouseX;
                double dy = mouseY - lastMouseY;
                if (Math.abs(dx) > 0.01 || Math.abs(dy) > 0.01) {
                    autoRotate = false;
                }
                yaw += (float) (dx * 0.9);
                pitch = Mth.clamp(pitch + (float) (dy * 0.9), -80.0f, 80.0f);
            }
            wasDragging = true;
        } else {
            wasDragging = false;
            if (autoRotate) {
                yaw += dt * 22.0f; // ゆっくり自動回転
            }
        }
        lastMouseX = mouseX;
        lastMouseY = mouseY;
    }

    private void renderMultiblock3D(Minecraft mc, GuiGraphics g) {
        // 1.5秒ごとに Terminal ペアと Bus ペアを同時に交互表示
        boolean swapped = ((System.currentTimeMillis() / 1500L) & 1L) == 1L;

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

        BlockRenderDispatcher dispatcher = mc.getBlockRenderer();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();

        // ビュー領域にシザーをかけてはみ出しを防止
        g.enableScissor(VIEW_LEFT, VIEW_TOP, VIEW_RIGHT, VIEW_BOTTOM);

        RenderSystem.enableDepthTest();
        Lighting.setupForEntityInInventory();

        PoseStack pose = g.pose();
        pose.pushPose();
        // ビュー中央へ移動（Z は手前に出して深度バッファのクリップを防ぐ）
        pose.translate((VIEW_LEFT + VIEW_RIGHT) * 0.5f, (VIEW_TOP + VIEW_BOTTOM) * 0.5f + 2.0f, 150.0f);
        // Y 軸を反転させて Minecraft 座標（+Y = 上）を画面の上方向に合わせる
        pose.scale(BLOCK_SCALE, -BLOCK_SCALE, BLOCK_SCALE);
        pose.mulPose(Axis.XP.rotationDegrees(pitch));
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        // 3x2x1 の中心を原点に合わせる（x: -1..1, y: 0..1, z: 0）
        pose.translate(-0.5f, -1.0f, -0.5f);

        // 上段: Drive (x=-1,y=1) | Terminal (x=0,y=1) | Terminal (x=1,y=1)
        renderBlock(dispatcher, buffers, pose, drive, -1, 1, 0);
        renderBlock(dispatcher, buffers, pose, slotB, 0, 1, 0);
        renderBlock(dispatcher, buffers, pose, slotC, 1, 1, 0);

        // 下段: Bus (x=-1,y=0) | Controller (x=0,y=0) | Bus (x=1,y=0)
        renderBlock(dispatcher, buffers, pose, slotD, -1, 0, 0);
        renderBlock(dispatcher, buffers, pose, controller, 0, 0, 0);
        renderBlock(dispatcher, buffers, pose, slotF, 1, 0, 0);

        pose.popPose();
        buffers.endBatch();

        Lighting.setupFor3DItems();
        RenderSystem.disableDepthTest();
        g.disableScissor();

        // 交互切替インジケーター（今どちらの配置か小さく表示）
        Font font = mc.font;
        String cycleTag = swapped ? "Pattern 2/2" : "Pattern 1/2";
        g.pose().pushPose();
        g.pose().translate(VIEW_RIGHT - 3, VIEW_TOP + 3, 200);
        g.pose().scale(0.65f, 0.65f, 1.0f);
        g.drawString(font, cycleTag, -font.width(cycleTag), 0, 0xFF88CCFF, false);
        g.pose().popPose();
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
