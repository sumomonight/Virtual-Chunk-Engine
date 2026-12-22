package io.github.sumomonight.vce.block.entity;

import io.github.sumomonight.vce.VCEMain; // メインクラス名に合わせて変更してください
import io.github.sumomonight.vce.block.ModBlocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, VCEMain.MOD_ID);

    public static final RegistryObject<BlockEntityType<TestSimulatorBlockEntity>> TEST_SIMULATOR =
            BLOCK_ENTITIES.register("test_simulator",
                    () -> BlockEntityType.Builder.of(
                            TestSimulatorBlockEntity::new,
                            ModBlocks.TEST_SIMULATOR.get()
                    ).build(null));

    public static final RegistryObject<BlockEntityType<ControllerBlockEntity>> CONTROLLER =
            BLOCK_ENTITIES.register("vce_controller",
                    () -> BlockEntityType.Builder.of(
                            ControllerBlockEntity::new,
                            ModBlocks.CONTROLLER.get()
                    ).build(null));

    public static final RegistryObject<BlockEntityType<PartDriveBlockEntity>> PART_DRIVE =
            BLOCK_ENTITIES.register("part_drive",
                    () -> BlockEntityType.Builder.of(
                            PartDriveBlockEntity::new,
                            ModBlocks.PART_DRIVE.get()
                    ).build(null));

    public static final RegistryObject<BlockEntityType<ItemTerminalBlockEntity>> ITEM_TERMINAL =
            BLOCK_ENTITIES.register("item_terminal",
                    () -> BlockEntityType.Builder.of(
                            ItemTerminalBlockEntity::new,
                            ModBlocks.ITEM_TERMINAL.get()
                    ).build(null));

    public static final RegistryObject<BlockEntityType<ControlTerminalBlockEntity>> CONTROL_TERMINAL =
            BLOCK_ENTITIES.register("control_terminal",
                    () -> BlockEntityType.Builder.of(
                            ControlTerminalBlockEntity::new,
                            ModBlocks.CONTROL_TERMINAL.get()
                    ).build(null));

    public static final RegistryObject<BlockEntityType<JobCardBusBlockEntity>> JOB_CARD_BUS =
            BLOCK_ENTITIES.register("job_card_bus",
                    () -> BlockEntityType.Builder.of(
                            JobCardBusBlockEntity::new,
                            ModBlocks.JOB_CARD_BUS.get()
                    ).build(null));

    public static final RegistryObject<BlockEntityType<ExportBusBlockEntity>> EXPORT_BUS =
            BLOCK_ENTITIES.register("export_bus",
                    () -> BlockEntityType.Builder.of(
                            ExportBusBlockEntity::new,
                            ModBlocks.EXPORT_BUS.get()
                    ).build(null));

    public static final RegistryObject<BlockEntityType<PrinterBlockEntity>> PRINTER =
            BLOCK_ENTITIES.register("printer",
                    () -> BlockEntityType.Builder.of(
                            PrinterBlockEntity::new,
                            ModBlocks.PRINTER.get()
                    ).build(null));

    public static void register(IEventBus eventBus) {
        BLOCK_ENTITIES.register(eventBus);
    }
}