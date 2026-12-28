package com.mike5321.appletrain.client.render.entity;

import com.mike5321.appletrain.entity.NoteEntity;
import com.mike5321.appletrain.registry.ModItems;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import org.jetbrains.annotations.NotNull;

public class NoteEntityRenderer extends EntityRenderer<NoteEntity> {
    private final ItemRenderer itemRenderer;
    private final float scale;

    public NoteEntityRenderer(EntityRendererProvider.Context ctx, float scale) {
        super(ctx);
        this.itemRenderer = ctx.getItemRenderer();
        this.scale = scale;
    }

    public NoteEntityRenderer(EntityRendererProvider.Context ctx) {
        this(ctx, 1.0F);
    }

    @Override
    public void render(@NotNull NoteEntity note, float entityYaw, float partialTick, @NotNull PoseStack poseStack, @NotNull MultiBufferSource bufferSource, int packedLight) {
        if (note.tickCount >= 2 || !(this.entityRenderDispatcher.camera.getEntity().distanceToSqr(note) < 12.25)) {
            poseStack.pushPose();
            poseStack.translate(0f, note.getBbHeight() / 2f, 0f);
            poseStack.mulPose(note.getDirection().getRotation());
            poseStack.mulPose(Axis.YP.rotationDegrees(-note.getYRot()));
            poseStack.translate(0f, (note.hashCode() % 24f) * 0.0001f, 0f);
            poseStack.mulPose(Axis.XP.rotationDegrees(90f));
            poseStack.scale(this.scale * 0.4f, this.scale * 0.4f, this.scale * 0.4f);
            this.itemRenderer.renderStatic(
                    ModItems.NOTE.get().getDefaultInstance(),
                    ItemDisplayContext.FIXED,
                    packedLight,
                    OverlayTexture.NO_OVERLAY,
                    poseStack,
                    bufferSource,
                    note.level(),
                    note.getId()
            );
            poseStack.popPose();
            super.render(note, entityYaw, partialTick, poseStack, bufferSource, packedLight);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public @NotNull ResourceLocation getTextureLocation(@NotNull NoteEntity entity) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
