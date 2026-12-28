package com.mike5321.appletrain.client.render.blockentity;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.NotNull;

import java.util.function.Function;

/**
 * Base BlockEntityRenderer backed by Minecraft's keyframe HierarchicalModel animation system.
 */
public abstract class AnimatableBlockEntityRenderer<T extends BlockEntity> extends HierarchicalModel<Entity> implements BlockEntityRenderer<T> {
    protected AnimatableBlockEntityRenderer() {
        super();
    }

    protected AnimatableBlockEntityRenderer(Function<ResourceLocation, RenderType> renderType) {
        super(renderType);
    }

    @Override
    public void render(@NotNull T blockEntity, float partialTick, @NotNull PoseStack poseStack, @NotNull MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        this.setAngles(blockEntity, this.getAge(blockEntity) + partialTick);
        this.renderPart(blockEntity, partialTick, poseStack, bufferSource, packedLight, packedOverlay);
    }

    public void renderPart(T blockEntity, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        this.root().render(poseStack, bufferSource.getBuffer(this.renderType(this.getTexture(blockEntity, partialTick))), packedLight, packedOverlay);
    }

    public int getAge(T blockEntity) {
        return blockEntity.getLevel() == null ? 0 : (int) blockEntity.getLevel().getGameTime();
    }

    public abstract void setAngles(T blockEntity, float animationProgress);

    public abstract ResourceLocation getTexture(T blockEntity, float partialTick);

    @Override
    public final void setupAnim(@NotNull Entity entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
        throw new AssertionError("AnimatableBlockEntityRenderer should not be invoked as an entity model");
    }

    @Override
    public final void prepareMobModel(@NotNull Entity entity, float limbSwing, float limbSwingAmount, float partialTick) {
        throw new AssertionError("AnimatableBlockEntityRenderer should not be invoked as an entity model");
    }
}
