package com.mike5321.appletrain.client.render.blockentity;

import com.mike5321.appletrain.blockentity.SmallDoorBlockEntity;
import com.mike5321.appletrain.client.animation.SmallDoorAnimations;
import com.mike5321.appletrain.client.model.ModModelLayers;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.NotNull;

public class SmallDoorBlockEntityRenderer extends AnimatableBlockEntityRenderer<SmallDoorBlockEntity> {
    private final ResourceLocation texture;
    private final ModelPart root;

    public SmallDoorBlockEntityRenderer(ResourceLocation texture, BlockEntityRendererProvider.Context ctx) {
        this.texture = texture;
        this.root = ctx.bakeLayer(ModModelLayers.SMALL_DOOR);
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition meshDefinition = new MeshDefinition();
        PartDefinition partDefinition = meshDefinition.getRoot();
        partDefinition.addOrReplaceChild(
                "Door",
                CubeListBuilder.create()
                        .texOffs(28, 56).addBox(-8.0F, -2.0F, -1.0F, 16.0F, 2.0F, 2.0F, new CubeDeformation(0.0F))
                        .texOffs(28, 60).addBox(-8.0F, -32.0F, -1.0F, 16.0F, 2.0F, 2.0F, new CubeDeformation(0.0F))
                        .texOffs(0, 0).addBox(-6.0F, -30.0F, 0.0F, 12.0F, 28.0F, 0.0F, new CubeDeformation(0.01F))
                        .texOffs(0, 34).addBox(-8.0F, -30.0F, -1.0F, 2.0F, 28.0F, 2.0F, new CubeDeformation(0.0F))
                        .texOffs(8, 34).addBox(6.0F, -30.0F, -1.0F, 2.0F, 28.0F, 2.0F, new CubeDeformation(0.0F))
                        .texOffs(28, 0).addBox(-8.0F, -32.0F, -1.0F, 16.0F, 32.0F, 2.0F, new CubeDeformation(0.0F)),
                PartPose.offset(0.0F, 24.0F, 0.0F)
        );
        return LayerDefinition.create(meshDefinition, 64, 64);
    }

    @Override
    public void render(@NotNull SmallDoorBlockEntity entity, float partialTick, @NotNull PoseStack poseStack, @NotNull MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        poseStack.pushPose();
        poseStack.translate(0.5f, 1.5f, 0.5f);
        poseStack.scale(1f, -1f, 1f);
        super.render(entity, partialTick, poseStack, bufferSource, packedLight, packedOverlay);
        poseStack.popPose();
    }

    @Override
    public void setAngles(SmallDoorBlockEntity entity, float animationProgress) {
        this.root().getAllParts().forEach(ModelPart::resetPose);
        this.root.setRotation(0f, entity.getYaw() * Mth.DEG_TO_RAD, 0f);
        this.animate(entity.state, entity.isOpen() ? SmallDoorAnimations.OPEN : SmallDoorAnimations.CLOSE, animationProgress);
    }

    @Override
    public ResourceLocation getTexture(SmallDoorBlockEntity entity, float partialTick) {
        return this.texture;
    }

    @Override
    public int getAge(SmallDoorBlockEntity entity) {
        return entity.getAge();
    }

    @Override
    public @NotNull ModelPart root() {
        return this.root;
    }
}
