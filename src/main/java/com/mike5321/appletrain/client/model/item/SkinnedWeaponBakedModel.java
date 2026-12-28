package com.mike5321.appletrain.client.model.item;

import com.mike5321.appletrain.registry.ModCosmetics;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.Set;

/**
 * Dynamic weapon skin BakedModelWrapper supporting both per-skin switching (via ItemOverrides)
 * and DEFAULT vs IN_HAND display-context perspective switching (via applyTransform).
 * Replaces Wathe's FabricBakedModel-based KnifeModel & RevolverModel natively on NeoForge.
 */
public class SkinnedWeaponBakedModel extends BakedModelWrapper<BakedModel> {
    private static final Set<ItemDisplayContext> IN_HAND_CONTEXTS = EnumSet.of(
            ItemDisplayContext.THIRD_PERSON_LEFT_HAND,
            ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
            ItemDisplayContext.HEAD,
            ItemDisplayContext.FIXED
    );

    private final ModCosmetics.ItemSkinsManager skinsManager;
    private final PerspectiveModel[] skinModels;
    private final ItemOverrides overrides;

    public SkinnedWeaponBakedModel(
            @NotNull ModCosmetics.ItemSkinsManager skinsManager,
            @NotNull BakedModel[][] bakedModels,
            @NotNull BakedModel fallbackDefault
    ) {
        super(bakedModels.length > 0 && bakedModels[0][0] != null ? bakedModels[0][0] : fallbackDefault);
        this.skinsManager = skinsManager;
        this.skinModels = new PerspectiveModel[bakedModels.length];
        for (int i = 0; i < bakedModels.length; i++) {
            BakedModel defModel = bakedModels[i][WeaponSkinModelLoader.Variant.DEFAULT.ordinal()];
            BakedModel inHandModel = bakedModels[i][WeaponSkinModelLoader.Variant.IN_HAND.ordinal()];
            if (defModel == null) {
                defModel = this.originalModel;
            }
            if (inHandModel == null) {
                inHandModel = defModel;
            }
            this.skinModels[i] = new PerspectiveModel(defModel, inHandModel);
        }
        this.overrides = new ItemOverrides() {
            @Override
            public @Nullable BakedModel resolve(
                    @NotNull BakedModel model,
                    @NotNull ItemStack stack,
                    @Nullable ClientLevel level,
                    @Nullable LivingEntity entity,
                    int seed
            ) {
                ModCosmetics.ItemSkinsManager.Skin skin = SkinnedWeaponBakedModel.this.skinsManager.fromString(ModCosmetics.getSkinName(stack));
                int idx = skin != null ? SkinnedWeaponBakedModel.this.skinsManager.skinList.indexOf(skin) : 0;
                if (idx < 0 || idx >= SkinnedWeaponBakedModel.this.skinModels.length) {
                    idx = 0;
                }
                return SkinnedWeaponBakedModel.this.skinModels.length > 0 ? SkinnedWeaponBakedModel.this.skinModels[idx] : model;
            }
        };
    }

    @Override
    public @NotNull ItemOverrides getOverrides() {
        return this.overrides;
    }

    @Override
    public @NotNull BakedModel applyTransform(@NotNull ItemDisplayContext cameraTransformType, @NotNull PoseStack poseStack, boolean applyLeftHandTransform) {
        if (this.skinModels.length > 0) {
            return this.skinModels[0].applyTransform(cameraTransformType, poseStack, applyLeftHandTransform);
        }
        return super.applyTransform(cameraTransformType, poseStack, applyLeftHandTransform);
    }

    private static final class PerspectiveModel extends BakedModelWrapper<BakedModel> {
        private final BakedModel inHandModel;

        private PerspectiveModel(@NotNull BakedModel defaultModel, @NotNull BakedModel inHandModel) {
            super(defaultModel);
            this.inHandModel = inHandModel;
        }

        @Override
        public @NotNull BakedModel applyTransform(@NotNull ItemDisplayContext cameraTransformType, @NotNull PoseStack poseStack, boolean applyLeftHandTransform) {
            boolean useInHand = cameraTransformType.firstPerson() || IN_HAND_CONTEXTS.contains(cameraTransformType);
            BakedModel selected = useInHand ? this.inHandModel : this.originalModel;
            return selected.applyTransform(cameraTransformType, poseStack, applyLeftHandTransform);
        }
    }
}
