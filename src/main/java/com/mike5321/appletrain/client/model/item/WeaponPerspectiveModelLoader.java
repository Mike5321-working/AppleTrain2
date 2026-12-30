package com.mike5321.appletrain.client.model.item;

import com.mike5321.appletrain.item.KnifeItem;
import com.mike5321.appletrain.item.PistolItem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import org.jetbrains.annotations.NotNull;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Loads the default 3D in-hand models for knife and revolver so they render with distinct
 * GUI and held-in-hand perspectives without any cosmetic skin system.
 */
public final class WeaponPerspectiveModelLoader {
    public static final ModelResourceLocation KNIFE_MODEL_ID = ModelResourceLocation.inventory(KnifeItem.ITEM_ID);
    public static final ModelResourceLocation REVOLVER_MODEL_ID = ModelResourceLocation.inventory(PistolItem.ITEM_ID);

    private static final ModelResourceLocation KNIFE_IN_HAND_ID = inHandLocation(KnifeItem.ITEM_ID);
    private static final ModelResourceLocation REVOLVER_IN_HAND_ID = inHandLocation(PistolItem.ITEM_ID);

    private static final Set<ItemDisplayContext> IN_HAND_CONTEXTS = EnumSet.of(
            ItemDisplayContext.THIRD_PERSON_LEFT_HAND,
            ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
            ItemDisplayContext.HEAD,
            ItemDisplayContext.FIXED
    );

    private WeaponPerspectiveModelLoader() {
    }

    private static ModelResourceLocation inHandLocation(@NotNull ResourceLocation baseItemId) {
        return ModelResourceLocation.standalone(baseItemId.withPath(path -> "item/" + path + "_in_hand"));
    }

    public static void onRegisterAdditional(ModelEvent.RegisterAdditional event) {
        event.register(KNIFE_IN_HAND_ID);
        event.register(REVOLVER_IN_HAND_ID);
    }

    public static void onModifyBakingResult(ModelEvent.ModifyBakingResult event) {
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        wrapWeapon(models, KNIFE_MODEL_ID, KNIFE_IN_HAND_ID);
        wrapWeapon(models, REVOLVER_MODEL_ID, REVOLVER_IN_HAND_ID);
    }

    private static void wrapWeapon(
            Map<ModelResourceLocation, BakedModel> models,
            ModelResourceLocation inventoryId,
            ModelResourceLocation inHandId
    ) {
        BakedModel original = models.get(inventoryId);
        if (original == null) {
            return;
        }
        BakedModel inHand = models.getOrDefault(inHandId, original);
        models.put(inventoryId, new PerspectiveModel(original, inHand));
    }

    private static final class PerspectiveModel extends BakedModelWrapper<BakedModel> {
        private final BakedModel inHandModel;

        private PerspectiveModel(@NotNull BakedModel defaultModel, @NotNull BakedModel inHandModel) {
            super(defaultModel);
            this.inHandModel = inHandModel;
        }

        @Override
        public @NotNull BakedModel applyTransform(
                @NotNull ItemDisplayContext cameraTransformType,
                @NotNull PoseStack poseStack,
                boolean applyLeftHandTransform
        ) {
            boolean useInHand = cameraTransformType.firstPerson() || IN_HAND_CONTEXTS.contains(cameraTransformType);
            BakedModel selected = useInHand ? this.inHandModel : this.originalModel;
            return selected.applyTransform(cameraTransformType, poseStack, applyLeftHandTransform);
        }
    }
}
