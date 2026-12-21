package io.github.sumomonight.vce.datagen;

import io.github.sumomonight.vce.VCEMain;
import io.github.sumomonight.vce.item.ModItems;
import net.minecraft.data.PackOutput;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.item.Item;
import net.minecraftforge.client.model.generators.ItemModelProvider;
import net.minecraftforge.common.data.ExistingFileHelper;
import net.minecraftforge.registries.RegistryObject;

import java.util.List;

public class ModItemModelProvider extends ItemModelProvider {
    public ModItemModelProvider(PackOutput output, ExistingFileHelper existingFileHelper) {
        super(output, VCEMain.MOD_ID, existingFileHelper);
    }

    @Override
    protected void registerModels() {
        registerPartModels(ModItems.CPU_PARTS, "cpu");
        registerPartModels(ModItems.GPU_PARTS, "gpu");
        registerPartModels(ModItems.RAM_PARTS, "ram");
        registerPartModels(ModItems.STORAGE_PARTS, "storage");
    }

    private void registerPartModels(List<? extends RegistryObject<? extends Item>> items, String partType) {
        var baseTexLoc = modLoc("item/" + partType);
        existingFileHelper.trackGenerated(baseTexLoc, PackType.CLIENT_RESOURCES, ".png", "textures");

        for (int i = 0; i < items.size(); i++) {
            String modelPath = items.get(i).getId().getPath();
            int tier = i + 1;
            var tierTexLoc = modLoc("item/tier/" + tier);

            existingFileHelper.trackGenerated(tierTexLoc, PackType.CLIENT_RESOURCES, ".png", "textures");

            withExistingParent(modelPath, mcLoc("item/generated"))
                    .texture("layer0", baseTexLoc)
                    .texture("layer1", tierTexLoc);
        }
    }
}