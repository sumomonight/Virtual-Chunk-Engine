package io.github.sumomonight.vce.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.github.sumomonight.vce.block.ControllerBlock;
import io.github.sumomonight.vce.block.ModBlocks;
import io.github.sumomonight.vce.block.entity.ControllerBlockEntity;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

/**
 * テスト・デバッグ用コマンド:
 * <ul>
 *   <li>/vce build vce_multiblock</li>
 *   <li>/virtual_chunk_engine build vce_multiblock</li>
 * </ul>
 */
public final class VCECommands {

    private VCECommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(buildRoot("vce"));
        dispatcher.register(buildRoot("virtual_chunk_engine"));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> buildRoot(String literal) {
        return Commands.literal(literal)
                .requires(src -> src.hasPermission(2))
                .then(Commands.literal("build")
                        .then(Commands.literal("vce_multiblock")
                                .executes(VCECommands::buildMultiblock)));
    }

    private static int buildMultiblock(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerLevel level = src.getLevel();

        // プレイヤー(または実行元)の向きに応じた水平4方向(N/S/W/E)
        Direction lookDir = src.getEntity() != null
                ? src.getEntity().getDirection()
                : Direction.NORTH;
        Direction facing = lookDir.getOpposite(); // Controller の正面をプレイヤー側へ向ける
        if (!facing.getAxis().isHorizontal()) {
            facing = Direction.NORTH;
        }

        Vec3 origin = src.getPosition();
        BlockPos basePos = BlockPos.containing(origin);
        // 実行元の正面3ブロック先を Controller (E) 位置にする
        BlockPos posE = basePos.relative(lookDir, 3);

        Direction left = facing.getClockWise();
        Direction right = facing.getCounterClockWise();

        BlockPos posA = posE.relative(left).above();  // PartDrive
        BlockPos posB = posE.above();                 // ItemTerminal
        BlockPos posC = posE.relative(right).above(); // ControlTerminal
        BlockPos posD = posE.relative(left);          // JobCardBus
        BlockPos posF = posE.relative(right);         // ExportBus

        // パーツ未投入のマルチブロック一式を設置
        level.setBlock(posE, ModBlocks.CONTROLLER.get().defaultBlockState()
                .setValue(ControllerBlock.FACING, facing), Block.UPDATE_ALL);
        level.setBlock(posA, ModBlocks.PART_DRIVE.get().defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(posB, ModBlocks.ITEM_TERMINAL.get().defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(posC, ModBlocks.CONTROL_TERMINAL.get().defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(posD, ModBlocks.JOB_CARD_BUS.get().defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(posF, ModBlocks.EXPORT_BUS.get().defaultBlockState(), Block.UPDATE_ALL);

        if (level.getBlockEntity(posE) instanceof ControllerBlockEntity ctrl) {
            ctrl.setEnergyFull();
            ctrl.onComponentChanged();
        }

        final BlockPos finalE = posE;
        final Direction finalFacing = facing;
        src.sendSuccess(() -> Component.literal(
                "[VCE] Built empty vce_multiblock (FULL FE: " + ControllerBlockEntity.ENERGY_CAPACITY
                        + ") at " + finalE.getX() + ", " + finalE.getY() + ", " + finalE.getZ()
                        + " facing=" + finalFacing.getName()), true);
        return 1;
    }
}
