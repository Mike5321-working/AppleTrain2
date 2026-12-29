package com.mike5321.appletrain.client.render.blockentity;

import com.mike5321.appletrain.blockentity.WheelBlockEntity;
import com.mike5321.appletrain.client.model.ModModelLayers;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.state.world.TrainState;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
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

public class WheelBlockEntityRenderer extends AnimatableBlockEntityRenderer<WheelBlockEntity> {
    private final ResourceLocation texture;
    private final ModelPart root;

    public WheelBlockEntityRenderer(ResourceLocation texture, BlockEntityRendererProvider.Context ctx) {
        this.texture = texture;
        this.root = ctx.bakeLayer(ModModelLayers.WHEEL);
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition meshDefinition = new MeshDefinition();
        PartDefinition partDefinition = meshDefinition.getRoot();
        PartDefinition all = partDefinition.addOrReplaceChild(
                "all",
                CubeListBuilder.create()
                        .texOffs(0, 0).addBox(-0.6F, -16.0F, -16.0F, 1.0F, 32.0F, 32.0F, new CubeDeformation(-0.3F))
                        .texOffs(0, 0).mirror().addBox(-0.4F, -16.0F, -16.0F, 1.0F, 32.0F, 32.0F, new CubeDeformation(-0.3F)).mirror(false),
                PartPose.offsetAndRotation(0.0F, 0.0F, 0.0F, 0.0F, 3.1416F, 0.0F)
        );

        PartDefinition bone = all.addOrReplaceChild("bone", CubeListBuilder.create(), PartPose.offset(-0.5F, 0.0F, 0.0F));
        bone.addOrReplaceChild(
                "cube_r1",
                CubeListBuilder.create().texOffs(89, 56).addBox(-2.0F, -4.0F, -4.0F, 4.0F, 8.0F, 8.0F, new CubeDeformation(0.0F)),
                PartPose.offsetAndRotation(0.5F, 0.0F, 0.0F, -0.7854F, 0.0F, 0.0F)
        );

        PartDefinition normalSides = all.addOrReplaceChild(
                "normalsides",
                CubeListBuilder.create()
                        .texOffs(32, 64).mirror().addBox(-2.0F, -4.0F, -6.0F, 4.0F, 4.0F, 12.0F, new CubeDeformation(-0.02F)).mirror(false)
                        .texOffs(0, 64).mirror().addBox(-2.0F, -32.0F, -6.0F, 4.0F, 4.0F, 12.0F, new CubeDeformation(-0.02F)).mirror(false)
                        .texOffs(0, 80).mirror().addBox(-2.0F, -22.0F, -16.0F, 4.0F, 12.0F, 4.0F, new CubeDeformation(-0.02F)).mirror(false)
                        .texOffs(16, 80).addBox(-2.0F, -22.0F, 12.0F, 4.0F, 12.0F, 4.0F, new CubeDeformation(-0.02F)),
                PartPose.offset(0.0F, 16.0F, 0.0F)
        );

        PartDefinition angledSides = normalSides.addOrReplaceChild("angledsides", CubeListBuilder.create(), PartPose.offset(0.0F, 0.0F, 0.0F));
        angledSides.addOrReplaceChild(
                "cube_r2",
                CubeListBuilder.create().texOffs(66, 18).mirror().addBox(-2.0F, 0.0F, 0.0F, 4.0F, 14.0F, 4.0F, new CubeDeformation(0.0F)).mirror(false),
                PartPose.offsetAndRotation(0.0F, -10.0F, -16.0F, 0.7854F, 0.0F, 0.0F)
        );
        angledSides.addOrReplaceChild(
                "cube_r3",
                CubeListBuilder.create().texOffs(66, 36).addBox(-2.0F, -14.0F, -4.0F, 4.0F, 14.0F, 4.0F, new CubeDeformation(0.0F)),
                PartPose.offsetAndRotation(0.0F, -22.0F, 16.0F, 0.7854F, 0.0F, 0.0F)
        );
        angledSides.addOrReplaceChild(
                "cube_r4",
                CubeListBuilder.create().texOffs(66, 36).addBox(-2.0F, 0.0F, -4.0F, 4.0F, 14.0F, 4.0F, new CubeDeformation(0.0F)),
                PartPose.offsetAndRotation(0.0F, -10.0F, 16.0F, -0.7854F, 0.0F, 0.0F)
        );
        angledSides.addOrReplaceChild(
                "cube_r5",
                CubeListBuilder.create().texOffs(66, 18).mirror().addBox(-2.0F, -14.0F, 0.0F, 4.0F, 14.0F, 4.0F, new CubeDeformation(0.0F)).mirror(false),
                PartPose.offsetAndRotation(0.0F, -22.0F, -16.0F, -0.7854F, 0.0F, 0.0F)
        );
        return LayerDefinition.create(meshDefinition, 128, 128);
    }

    @Override
    public void render(@NotNull WheelBlockEntity entity, float partialTick, @NotNull PoseStack poseStack, @NotNull MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        poseStack.pushPose();
        poseStack.translate(0.0f, 0.3f, 0.5f);
        TrainState train = ClientStateCache.getTrainState();
        float degrees = 0;
        if (train != null && train.view() != null && entity.getLevel() != null) {
            if (train.view().contains(entity.getBlockPos())) {
                double distance = train.view().distance(entity.getLevel().getGameTime(), partialTick);
                degrees = (float) ((distance * 64.8) % 360.0);
            }
        } else if (train != null && train.legacyScrolling()) {
            degrees = (train.getTime() + partialTick) * train.getSpeed() * 0.9f;
        }
        poseStack.mulPose(Axis.ZP.rotationDegrees(degrees));
        super.render(entity, partialTick, poseStack, bufferSource, packedLight, packedOverlay);
        poseStack.popPose();
    }

    @Override
    public void setAngles(WheelBlockEntity entity, float animationProgress) {
        this.root().getAllParts().forEach(ModelPart::resetPose);
        this.root.setRotation(0f, entity.getYaw() * Mth.DEG_TO_RAD, 0f);
    }

    @Override
    public ResourceLocation getTexture(WheelBlockEntity entity, float partialTick) {
        return this.texture;
    }

    @Override
    public @NotNull ModelPart root() {
        return this.root;
    }
}
