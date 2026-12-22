package io.github.sumomonight.vce.creativetab;

import io.github.sumomonight.vce.VCEMain;
import io.github.sumomonight.vce.block.ModBlocks;
import io.github.sumomonight.vce.item.ModItems;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

public class ModTabs {

    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, VCEMain.MOD_ID);

    public static final RegistryObject<CreativeModeTab> VCE_MAIN_TAB =
            CREATIVE_MODE_TABS.register("vce_tab",
                    () -> CreativeModeTab.builder()
                            .title(Component.translatable("creativetab.vce_tab"))
                            .icon(() -> new ItemStack(ModItems.JOB_CARD.get()))
                            .displayItems((parameters, output) -> {
                                // ブロック
                                output.accept(ModBlocks.TEST_SIMULATOR.get());
                                output.accept(ModBlocks.CONTROLLER.get());
                                output.accept(ModBlocks.PART_DRIVE.get());
                                output.accept(ModBlocks.ITEM_TERMINAL.get());
                                output.accept(ModBlocks.CONTROL_TERMINAL.get());
                                output.accept(ModBlocks.JOB_CARD_BUS.get());
                                output.accept(ModBlocks.EXPORT_BUS.get());
                                output.accept(ModBlocks.PRINTER.get());

                                // カード類
                                output.accept(ModItems.JOB_CARD.get());
                                output.accept(ModItems.SHREDDED_JOB_CARD.get());

                                // パーツ類（各16ティア）
                                ModItems.CPU_PARTS.forEach(item -> output.accept(item.get()));
                                ModItems.GPU_PARTS.forEach(item -> output.accept(item.get()));
                                ModItems.RAM_PARTS.forEach(item -> output.accept(item.get()));
                                ModItems.STORAGE_PARTS.forEach(item -> output.accept(item.get()));
                            })
                            .build());

    public static void register(IEventBus eventBus) {
        CREATIVE_MODE_TABS.register(eventBus);
    }
}