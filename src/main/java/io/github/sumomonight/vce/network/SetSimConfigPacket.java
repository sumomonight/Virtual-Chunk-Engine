package io.github.sumomonight.vce.network;

import io.github.sumomonight.vce.block.entity.TestSimulatorBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public class SetSimConfigPacket {
    private final BlockPos pos;
    private final boolean useSeed;
    private final long seed;
    private final boolean useCenter;
    private final int chunkX;
    private final int chunkZ;

    public SetSimConfigPacket(BlockPos pos, boolean useSeed, long seed, boolean useCenter, int chunkX, int chunkZ) {
        this.pos = pos;
        this.useSeed = useSeed;
        this.seed = seed;
        this.useCenter = useCenter;
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
    }

    public static void encode(SetSimConfigPacket msg, FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.pos);
        buf.writeBoolean(msg.useSeed);
        buf.writeLong(msg.seed);
        buf.writeBoolean(msg.useCenter);
        buf.writeInt(msg.chunkX);
        buf.writeInt(msg.chunkZ);
    }

    public static SetSimConfigPacket decode(FriendlyByteBuf buf) {
        return new SetSimConfigPacket(
                buf.readBlockPos(),
                buf.readBoolean(),
                buf.readLong(),
                buf.readBoolean(),
                buf.readInt(),
                buf.readInt()
        );
    }

    public static void handle(SetSimConfigPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer player = ctx.getSender();
            if (player == null) return;
            if (player.level().getBlockEntity(msg.pos) instanceof TestSimulatorBlockEntity be) {
                be.setCustomSeed(msg.useSeed ? msg.seed : null);
                be.setCustomCenter(msg.useCenter ? msg.chunkX : null, msg.useCenter ? msg.chunkZ : null);
            }
        });
        ctx.setPacketHandled(true);
    }
}