package io.github.sumomonight.vce.block;

import io.github.sumomonight.vce.VCEMain;
import io.github.sumomonight.vce.item.ModItems;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.function.Supplier;

public class ModBlocks {
    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, VCEMain.MOD_ID);

    public static final RegistryObject<Block> TEST_SIMULATOR = registerBlock("test_simulator",
            () -> new TestSimulatorBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.0f)
                    .requiresCorrectToolForDrops()));

    public static final RegistryObject<Block> CONTROLLER = registerBlock("vce_controller",
            () -> new ControllerBlock(machineProps()));

    public static final RegistryObject<Block> PART_DRIVE = registerBlock("part_drive",
            () -> new PartDriveBlock(machineProps().noOcclusion()));

    public static final RegistryObject<Block> ITEM_TERMINAL = registerBlock("item_terminal",
            () -> new ItemTerminalBlock(machineProps().noOcclusion()));

    public static final RegistryObject<Block> CONTROL_TERMINAL = registerBlock("control_terminal",
            () -> new ControlTerminalBlock(machineProps().noOcclusion()));

    public static final RegistryObject<Block> JOB_CARD_BUS = registerBlock("job_card_bus",
            () -> new JobCardBusBlock(machineProps()));

    public static final RegistryObject<Block> EXPORT_BUS = registerBlock("export_bus",
            () -> new ExportBusBlock(machineProps()));

    public static final RegistryObject<Block> PRINTER = registerBlock("printer",
            () -> new PrinterBlock(machineProps().noOcclusion()));

    private static BlockBehaviour.Properties machineProps() {
        return BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .strength(3.0f)
                .requiresCorrectToolForDrops();
    }

    private static <T extends Block> RegistryObject<T> registerBlock(String name, Supplier<T> block) {
        RegistryObject<T> toReturn = BLOCKS.register(name, block);
        ModItems.ITEMS.register(name, () -> new BlockItem(toReturn.get(), new Item.Properties()));
        return toReturn;
    }

    public static void register(IEventBus eventBus) {
        BLOCKS.register(eventBus);
    }
}