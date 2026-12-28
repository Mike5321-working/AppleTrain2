package com.mike5321.appletrain.client.model.item;

import com.mike5321.appletrain.item.KnifeItem;
import com.mike5321.appletrain.item.PistolItem;
import com.mike5321.appletrain.registry.ModCosmetics;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import net.neoforged.neoforge.client.event.ModelEvent;
import org.jetbrains.annotations.NotNull;

import java.util.Map;

/**
 * Registers additional standalone item models for all knife & revolver skins and perspective variants,
 * then wraps their inventory BakedModels in {@link SkinnedWeaponBakedModel}.
 */
public final class WeaponSkinModelLoader {
    public static final ModelResourceLocation KNIFE_MODEL_ID = ModelResourceLocation.inventory(KnifeItem.ITEM_ID);
    public static final ModelResourceLocation REVOLVER_MODEL_ID = ModelResourceLocation.inventory(PistolItem.ITEM_ID);

    private WeaponSkinModelLoader() {
    }

    public static ModelResourceLocation getStandaloneModelLocation(
            @NotNull ResourceLocation baseItemId,
            @NotNull ModCosmetics.ItemSkinsManager.Skin skin,
            @NotNull Variant variant
    ) {
        String skinPart = skin.getName().equalsIgnoreCase("default") ? "" : "_" + skin.getName();
        String variantPart = variant == Variant.DEFAULT ? "" : "_" + variant.getSerializedName();
        ResourceLocation location = baseItemId.withPath(path -> "item/" + path + skinPart + variantPart);
        return ModelResourceLocation.standalone(location);
    }

    public static void onRegisterAdditional(ModelEvent.RegisterAdditional event) {
        // Ensure skin lists are initialized because ModelEvent fires before FMLCommonSetupEvent.
        ModCosmetics.initialize();

        registerAllVariants(event, KnifeItem.ITEM_ID, ModCosmetics.KNIFE_SKINS_MANAGER);
        registerAllVariants(event, PistolItem.ITEM_ID, ModCosmetics.REVOLVER_SKINS_MANAGER);
    }

    private static void registerAllVariants(
            ModelEvent.RegisterAdditional event,
            ResourceLocation baseItemId,
            ModCosmetics.ItemSkinsManager skinsManager
    ) {
        for (ModCosmetics.ItemSkinsManager.Skin skin : skinsManager.skinList) {
            for (Variant variant : Variant.values()) {
                event.register(getStandaloneModelLocation(baseItemId, skin, variant));
            }
        }
    }

    public static void onModifyBakingResult(ModelEvent.ModifyBakingResult event) {
        ModCosmetics.initialize();
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        wrapWeapon(models, KNIFE_MODEL_ID, KnifeItem.ITEM_ID, ModCosmetics.KNIFE_SKINS_MANAGER);
        wrapWeapon(models, REVOLVER_MODEL_ID, PistolItem.ITEM_ID, ModCosmetics.REVOLVER_SKINS_MANAGER);
    }

    private static void wrapWeapon(
            Map<ModelResourceLocation, BakedModel> models,
            ModelResourceLocation inventoryId,
            ResourceLocation baseItemId,
            ModCosmetics.ItemSkinsManager skinsManager
    ) {
        BakedModel original = models.get(inventoryId);
        if (original == null) {
            return;
        }
        int skinCount = skinsManager.skinList.size();
        int variantCount = Variant.values().length;
        BakedModel[][] baked = new BakedModel[skinCount][variantCount];
        for (int i = 0; i < skinCount; i++) {
            ModCosmetics.ItemSkinsManager.Skin skin = skinsManager.skinList.get(i);
            for (Variant variant : Variant.values()) {
                ModelResourceLocation loc = getStandaloneModelLocation(baseItemId, skin, variant);
                baked[i][variant.ordinal()] = models.getOrDefault(loc, original);
            }
        }
        models.put(inventoryId, new SkinnedWeaponBakedModel(skinsManager, baked, original));
    }

    public enum Variant implements StringRepresentable {
        DEFAULT("default"),
        IN_HAND("in_hand");

        private final String name;

        Variant(String name) {
            this.name = name;
        }

        @Override
        public @NotNull String getSerializedName() {
            return this.name;
        }
    }
}
