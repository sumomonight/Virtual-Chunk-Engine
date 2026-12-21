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

    public static void register(IEventBus eventBus) {
        BLOCK_ENTITIES.register(eventBus);
    }
}