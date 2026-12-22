package io.github.sumomonight.vce;

import io.github.sumomonight.vce.block.ModBlocks;
import io.github.sumomonight.vce.block.entity.ModBlockEntities;
import io.github.sumomonight.vce.client.screen.ControlTerminalScreen;
import io.github.sumomonight.vce.client.screen.ItemTerminalScreen;
import io.github.sumomonight.vce.client.screen.JobCardBusScreen;
import io.github.sumomonight.vce.client.screen.PartDriveScreen;
import io.github.sumomonight.vce.client.screen.PrinterScreen;
import io.github.sumomonight.vce.client.screen.TestSimulatorScreen;
import io.github.sumomonight.vce.command.VCECommands;
import io.github.sumomonight.vce.creativetab.ModTabs;
import io.github.sumomonight.vce.item.ModItems;
import io.github.sumomonight.vce.menu.ModMenuTypes;
import io.github.sumomonight.vce.network.ModMessages;
import io.github.sumomonight.vce.simulation.WorldSimulationPool;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;


@Mod(VCEMain.MOD_ID)
public class VCEMain {
    public static final String MOD_ID = "virtual_chunk_engine";

    public VCEMain(FMLJavaModLoadingContext context) {
        IEventBus bus = context.getModEventBus();
        bus.addListener(this::clientSetup);

        context.registerConfig(ModConfig.Type.COMMON, VCEConfig.SPEC);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(this::onRegisterCommands);

        ModItems.register(bus);
        ModBlocks.register(bus);
        ModBlockEntities.register(bus);
        ModTabs.register(bus);
        ModMenuTypes.register(bus);
        ModMessages.register();
    }

    public void clientSetup(final FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            MenuScreens.register(ModMenuTypes.TEST_SIMULATOR_MENU.get(), TestSimulatorScreen::new);
            MenuScreens.register(ModMenuTypes.PART_DRIVE_MENU.get(), PartDriveScreen::new);
            MenuScreens.register(ModMenuTypes.JOB_CARD_BUS_MENU.get(), JobCardBusScreen::new);
            MenuScreens.register(ModMenuTypes.ITEM_TERMINAL_MENU.get(), ItemTerminalScreen::new);
            MenuScreens.register(ModMenuTypes.CONTROL_TERMINAL_MENU.get(), ControlTerminalScreen::new);
            MenuScreens.register(ModMenuTypes.PRINTER_MENU.get(), PrinterScreen::new);
        });
    }

    private void onServerStopping(final ServerStoppingEvent event) {
        WorldSimulationPool.shutdown(event.getServer());
    }

    private void onRegisterCommands(final RegisterCommandsEvent event) {
        VCECommands.register(event.getDispatcher());
    }
}
