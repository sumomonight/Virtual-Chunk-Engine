package io.github.sumomonight.vce.network;

import io.github.sumomonight.vce.block.entity.PrinterBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public class SetPrinterConfigPacket {
    private final BlockPos pos;
    private final boolean useSeed;
    private final long seed;
    private final boolean useCenter;
    private final int centerX;
    private final int centerZ;

    public SetPrinterConfigPacket(BlockPos pos, boolean useSeed, long seed,
                                  boolean useCenter, int centerX, int centerZ) {
        this.pos = pos;
        this.useSeed = useSeed;
        this.seed = seed;
        this.useCenter = useCenter;
        this.centerX = centerX;
        this.centerZ = centerZ;
    }

    public static void encode(SetPrinterConfigPacket msg, FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.pos);
        buf.writeBoolean(msg.useSeed);
        buf.writeLong(msg.seed);
        buf.writeBoolean(msg.useCenter);
        buf.writeInt(msg.centerX);
        buf.writeInt(msg.centerZ);
    }

    public static SetPrinterConfigPacket decode(FriendlyByteBuf buf) {
        return new SetPrinterConfigPacket(
                buf.readBlockPos(),
                buf.readBoolean(),
                buf.readLong(),
                buf.readBoolean(),
                buf.readInt(),
                buf.readInt()
        );
    }

    public static void handle(SetPrinterConfigPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer player = ctx.getSender();
            if (player == null) return;
            Level level = player.level();
            if (!level.isLoaded(msg.pos)) return;
            if (player.distanceToSqr(msg.pos.getX() + 0.5, msg.pos.getY() + 0.5, msg.pos.getZ() + 0.5) > 64.0) return;

            if (level.getBlockEntity(msg.pos) instanceof PrinterBlockEntity be) {
                be.setConfig(msg.useSeed, msg.seed, msg.useCenter, msg.centerX, msg.centerZ);
            }
        });
        ctx.setPacketHandled(true);
    }
}
