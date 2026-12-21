package io.github.sumomonight.vce.network;

import io.github.sumomonight.vce.item.JobCardBaseItem;
import io.github.sumomonight.vce.item.JobCardItem;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public class WriteJobCardPacket {
    private final InteractionHand hand;
    private final boolean useSeed;
    private final long seed;
    private final boolean useCenter;
    private final int centerX;
    private final int centerZ;

    public WriteJobCardPacket(InteractionHand hand, boolean useSeed, long seed,
                              boolean useCenter, int centerX, int centerZ) {
        this.hand = hand;
        this.useSeed = useSeed;
        this.seed = seed;
        this.useCenter = useCenter;
        this.centerX = centerX;
        this.centerZ = centerZ;
    }

    public static void encode(WriteJobCardPacket msg, FriendlyByteBuf buf) {
        buf.writeEnum(msg.hand);
        buf.writeBoolean(msg.useSeed);
        buf.writeLong(msg.seed);
        buf.writeBoolean(msg.useCenter);
        buf.writeInt(msg.centerX);
        buf.writeInt(msg.centerZ);
    }

    public static WriteJobCardPacket decode(FriendlyByteBuf buf) {
        return new WriteJobCardPacket(
                buf.readEnum(InteractionHand.class),
                buf.readBoolean(),
                buf.readLong(),
                buf.readBoolean(),
                buf.readInt(),
                buf.readInt()
        );
    }

    public static void handle(WriteJobCardPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer player = ctx.getSender();
            if (player == null) return;

            ItemStack stack = player.getItemInHand(msg.hand);
            if (!(stack.getItem() instanceof JobCardItem)) return;

            if (msg.useSeed) {
                JobCardBaseItem.setSeed(stack, msg.seed);
            } else {
                JobCardBaseItem.clearSeed(stack);
            }

            if (msg.useCenter) {
                JobCardBaseItem.setCenter(stack, msg.centerX, msg.centerZ);
            } else {
                JobCardBaseItem.clearCenter(stack);
            }
        });
        ctx.setPacketHandled(true);
    }
}