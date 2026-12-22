package io.github.sumomonight.vce.network;

import io.github.sumomonight.vce.VCEMain;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

public class ModMessages {
    private static final String PROTOCOL_VERSION = "1";
    public static final SimpleChannel INSTANCE = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(VCEMain.MOD_ID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals
    );

    private static int packetId = 0;

    public static void register() {
        INSTANCE.messageBuilder(SetSimConfigPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetSimConfigPacket::encode)
                .decoder(SetSimConfigPacket::decode)
                .consumerMainThread(SetSimConfigPacket::handle)
                .add();

        INSTANCE.messageBuilder(WriteJobCardPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(WriteJobCardPacket::encode)
                .decoder(WriteJobCardPacket::decode)
                .consumerMainThread(WriteJobCardPacket::handle)
                .add();

        INSTANCE.messageBuilder(SetPrinterConfigPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetPrinterConfigPacket::encode)
                .decoder(SetPrinterConfigPacket::decode)
                .consumerMainThread(SetPrinterConfigPacket::handle)
                .add();
    }

    public static void sendToServer(Object message) {
        INSTANCE.sendToServer(message);
    }
}