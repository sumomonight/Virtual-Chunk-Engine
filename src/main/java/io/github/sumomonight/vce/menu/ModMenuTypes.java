package io.github.sumomonight.vce.menu;

import io.github.sumomonight.vce.VCEMain;
import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class ModMenuTypes {
    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(ForgeRegistries.MENU_TYPES, VCEMain.MOD_ID);

    public static final RegistryObject<MenuType<TestSimulatorMenu>> TEST_SIMULATOR_MENU =
            MENUS.register("test_simulator_menu",
                    () -> IForgeMenuType.create(TestSimulatorMenu::new));

    public static final RegistryObject<MenuType<PartDriveMenu>> PART_DRIVE_MENU =
            MENUS.register("part_drive_menu",
                    () -> IForgeMenuType.create(PartDriveMenu::new));

    public static final RegistryObject<MenuType<JobCardBusMenu>> JOB_CARD_BUS_MENU =
            MENUS.register("job_card_bus_menu",
                    () -> IForgeMenuType.create(JobCardBusMenu::new));

    public static final RegistryObject<MenuType<ItemTerminalMenu>> ITEM_TERMINAL_MENU =
            MENUS.register("item_terminal_menu",
                    () -> IForgeMenuType.create(ItemTerminalMenu::new));

    public static final RegistryObject<MenuType<ControlTerminalMenu>> CONTROL_TERMINAL_MENU =
            MENUS.register("control_terminal_menu",
                    () -> IForgeMenuType.create(ControlTerminalMenu::new));

    public static final RegistryObject<MenuType<PrinterMenu>> PRINTER_MENU =
            MENUS.register("printer_menu",
                    () -> IForgeMenuType.create(PrinterMenu::new));

    public static void register(IEventBus bus) {
        MENUS.register(bus);
    }
}