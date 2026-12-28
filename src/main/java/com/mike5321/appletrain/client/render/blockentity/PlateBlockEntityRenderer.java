package com.mike5321.appletrain.client.render.blockentity;

import com.mike5321.appletrain.blockentity.BeveragePlateBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

public class PlateBlockEntityRenderer implements BlockEntityRenderer<BeveragePlateBlockEntity> {
    private final ItemRenderer itemRenderer;

    public PlateBlockEntityRenderer(BlockEntityRendererProvider.@NotNull Context ctx) {
        this.itemRenderer = ctx.getItemRenderer();
    }

    @Override
    public void render(@NotNull BeveragePlateBlockEntity entity, float partialTick, @NotNull PoseStack poseStack, @NotNull MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        if (entity.isDrink()) {
            this.renderDrinks(entity, poseStack, bufferSource, packedLight, packedOverlay);
        } else {
            this.renderFood(entity, poseStack, bufferSource, packedLight, packedOverlay);
        }
    }

    public void renderFood(@NotNull BeveragePlateBlockEntity entity, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        int itemCount = entity.getStoredItems().size();
        if (itemCount == 0) {
            return;
        }

        double radius = 0.25;
        double centerX = 0.5;
        double centerY = 0.0375;
        double centerZ = 0.5;

        for (int i = 0; i < itemCount; i++) {
            ItemStack stack = entity.getStoredItems().get(i);
            if (stack == null || stack.isEmpty()) {
                continue;
            }

            double angle = (2.0 * Math.PI / itemCount) * i;
            double x = centerX + radius * Math.cos(angle);
            double z = centerZ + radius * Math.sin(angle);

            poseStack.pushPose();
            poseStack.translate(x, centerY, z);

            float rotationDegrees = (float) Math.toDegrees(angle) + 90f;
            poseStack.mulPose(Axis.YP.rotationDegrees(rotationDegrees));
            poseStack.mulPose(Axis.XP.rotationDegrees(75f));
            poseStack.scale(0.4f, 0.4f, 0.4f);

            this.itemRenderer.renderStatic(stack, ItemDisplayContext.FIXED, packedLight, packedOverlay, poseStack, bufferSource, entity.getLevel(), 0);
            poseStack.popPose();
        }
    }

    public void renderDrinks(@NotNull BeveragePlateBlockEntity entity, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        int itemCount = entity.getStoredItems().size();
        if (itemCount == 0) {
            return;
        }

        double radius = 0.25;
        double centerX = 0.5;
        double centerY = 0.225;
        double centerZ = 0.5;

        for (int i = 0; i < itemCount; i++) {
            ItemStack stack = entity.getStoredItems().get(i);
            if (stack == null || stack.isEmpty()) {
                continue;
            }

            double angle = (2.0 * Math.PI / itemCount) * i;
            double x = centerX + radius * Math.cos(angle);
            double z = centerZ + radius * Math.sin(angle);

            poseStack.pushPose();
            poseStack.translate(x, centerY, z);

            float rotationDegrees = (float) Math.toDegrees(angle) + 90f;
            poseStack.mulPose(Axis.YP.rotationDegrees(rotationDegrees));
            poseStack.scale(0.4f, 0.4f, 0.4f);

            this.itemRenderer.renderStatic(stack, ItemDisplayContext.FIXED, packedLight, packedOverlay, poseStack, bufferSource, entity.getLevel(), 0);
            poseStack.popPose();
        }
    }
}
