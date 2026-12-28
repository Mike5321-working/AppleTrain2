package com.mike5321.appletrain.client.render.entity;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.client.model.ModModelLayers;
import com.mike5321.appletrain.client.model.entity.PlayerSkeletonEntityModel;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.client.util.EasingUtil;
import com.mike5321.appletrain.entity.PlayerBodyEntity;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.state.player.PlayerMoodState;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.NotNull;

/**
 * Renders dead player corpses with timed decomposition into a skeleton
 * and low-mood depression fade-out.
 */
public class PlayerBodyEntityRenderer extends LivingEntityRenderer<PlayerBodyEntity, PlayerModel<PlayerBodyEntity>> {
    public static final ResourceLocation DEFAULT_TEXTURE = AppleTrainMod.id("textures/entity/player_body_default.png");
    private static final ResourceLocation SKELETON_TEXTURE = AppleTrainMod.id("textures/entity/player_skeleton.png");

    protected final PlayerSkeletonEntityModel<PlayerBodyEntity> skeletonModel;

    public PlayerBodyEntityRenderer(EntityRendererProvider.Context ctx, boolean slim) {
        super(ctx, new PlayerModel<>(ctx.bakeLayer(slim ? ModModelLayers.PLAYER_BODY_SLIM : ModModelLayers.PLAYER_BODY), slim), 0.0F);
        this.skeletonModel = new PlayerSkeletonEntityModel<>(ctx.bakeLayer(ModModelLayers.PLAYER_SKELETON));
    }

    @Override
    public void render(@NotNull PlayerBodyEntity playerBodyEntity, float entityYaw, float partialTicks, @NotNull PoseStack poseStack, @NotNull MultiBufferSource bufferSource, int packedLight) {
        this.setModelPose();

        PlayerMoodState mood = ClientStateCache.getLocalMood();
        boolean lowerThanDepressed = mood != null && mood.isLowerThanDepressed();

        poseStack.pushPose();
        float clamp = Mth.clamp(
                (float) (playerBodyEntity.tickCount - GameConstants.TIME_TO_DECOMPOSITION) / GameConstants.DECOMPOSING_TIME,
                0f,
                GameConstants.TIME_TO_DECOMPOSITION + GameConstants.DECOMPOSING_TIME
        );
        float ease = EasingUtil.CUBIC_IN.ease(clamp, 0f, -1f, 1f);
        if (ease > -1f) {
            poseStack.translate(0f, ease, 0f);
            float alpha = lowerThanDepressed
                    ? Mth.lerp(Mth.clamp(EasingUtil.SINE_IN.ease(Math.min(1f, (float) playerBodyEntity.tickCount / 100f), 0f, 1f, 1f), 0f, 1f), 1f, 0f)
                    : 1f;
            this.renderBody(playerBodyEntity, entityYaw, partialTicks, poseStack, bufferSource, packedLight, alpha);
        }
        poseStack.popPose();

        this.renderSkeleton(playerBodyEntity, entityYaw, partialTicks, poseStack, bufferSource, packedLight, lowerThanDepressed ? 0f : 1f);
    }

    public void renderBody(PlayerBodyEntity livingEntity, float entityYaw, float partialTicks, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, float alpha) {
        boolean bodyVisible = this.isBodyVisible(livingEntity);
        Minecraft client = Minecraft.getInstance();
        boolean translucent = !bodyVisible && !livingEntity.isInvisibleTo(client.player);
        boolean glowing = client.shouldEntityAppearGlowing(livingEntity);
        RenderType bodyRenderType = this.getRenderType(livingEntity, bodyVisible, translucent, glowing);

        this.renderLayerModel(livingEntity, entityYaw, partialTicks, poseStack, bufferSource, packedLight, this.model, bodyRenderType, 1f, alpha);
    }

    public void renderSkeleton(PlayerBodyEntity livingEntity, float entityYaw, float partialTicks, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, float alpha) {
        this.renderLayerModel(livingEntity, entityYaw, partialTicks, poseStack, bufferSource, packedLight, this.skeletonModel, this.getSkeletonRenderType(), 0.95f, alpha);
    }

    private void renderLayerModel(
            PlayerBodyEntity livingEntity,
            float entityYaw,
            float partialTicks,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            HumanoidModel<PlayerBodyEntity> model,
            RenderType renderType,
            float scale,
            float alpha
    ) {
        if (alpha <= 0f) {
            return;
        }
        poseStack.pushPose();
        this.model.attackTime = this.getAttackAnim(livingEntity, partialTicks);
        this.model.riding = livingEntity.isPassenger();
        this.model.young = livingEntity.isBaby();

        float bodyYaw = Mth.rotLerp(partialTicks, livingEntity.yBodyRotO, livingEntity.yBodyRot);
        float headYaw = Mth.rotLerp(partialTicks, livingEntity.yHeadRotO, livingEntity.yHeadRot);
        float netHeadYaw = headYaw - bodyYaw;

        float headPitch = Mth.lerp(partialTicks, livingEntity.xRotO, livingEntity.getXRot());
        if (isEntityUpsideDown(livingEntity)) {
            headPitch *= -1.0F;
            netHeadYaw *= -1.0F;
        }

        float entityScale = livingEntity.getScale();
        poseStack.scale(entityScale, entityScale, entityScale);
        float bob = this.getBob(livingEntity, partialTicks);
        this.setupRotations(livingEntity, poseStack, bob, bodyYaw, partialTicks, entityScale);
        poseStack.scale(-1.0F, -1.0F, 1.0F);
        this.scale(livingEntity, poseStack, partialTicks);
        poseStack.translate(0.0F, -1.501F, 0.0F);

        float limbSwingAmount = 0.0F;
        float limbSwing = 0.0F;
        if (!livingEntity.isPassenger() && livingEntity.isAlive()) {
            limbSwingAmount = livingEntity.walkAnimation.speed(partialTicks);
            limbSwing = livingEntity.walkAnimation.position(partialTicks);
            if (livingEntity.isBaby()) {
                limbSwing *= 3.0F;
            }
            if (limbSwingAmount > 1.0F) {
                limbSwingAmount = 1.0F;
            }
        }

        model.prepareMobModel(livingEntity, limbSwing, limbSwingAmount, partialTicks);
        model.setupAnim(livingEntity, limbSwing, limbSwingAmount, bob, netHeadYaw, headPitch);

        Minecraft minecraft = Minecraft.getInstance();
        boolean bodyVisible = this.isBodyVisible(livingEntity);
        boolean translucent = !bodyVisible && !livingEntity.isInvisibleTo(minecraft.player);
        if (renderType != null) {
            VertexConsumer vertexConsumer = bufferSource.getBuffer(renderType);
            int overlay = getOverlayCoords(livingEntity, this.getWhiteOverlayProgress(livingEntity, partialTicks));
            poseStack.pushPose();
            poseStack.scale(scale, scale, scale);
            int color = translucent ? 654311423 : FastColor.ARGB32.colorFromFloat(Mth.clamp(alpha, 0f, 1f), 1f, 1f, 1f);
            model.renderToBuffer(poseStack, vertexConsumer, packedLight, overlay, color);
            poseStack.popPose();
        }
        poseStack.popPose();
    }

    private RenderType getSkeletonRenderType() {
        return this.model.renderType(SKELETON_TEXTURE);
    }

    private void setModelPose() {
        PlayerModel<PlayerBodyEntity> playerModel = this.getModel();
        playerModel.setAllVisible(true);
        playerModel.head.visible = true;
        playerModel.hat.visible = true;
        playerModel.jacket.visible = true;
        playerModel.leftPants.visible = true;
        playerModel.rightPants.visible = true;
        playerModel.leftSleeve.visible = true;
        playerModel.rightSleeve.visible = true;
        this.skeletonModel.setAllVisible(true);
        this.skeletonModel.young = false;
    }

    @Override
    public @NotNull ResourceLocation getTextureLocation(@NotNull PlayerBodyEntity playerBodyEntity) {
        PlayerInfo playerInfo = ClientStateCache.PLAYER_ENTRIES_CACHE.get(playerBodyEntity.getPlayerUuid());
        if (playerInfo != null) {
            return playerInfo.getSkin().texture();
        }
        return DEFAULT_TEXTURE;
    }

    @Override
    protected void renderNameTag(@NotNull PlayerBodyEntity entity, @NotNull Component displayName, @NotNull PoseStack poseStack, @NotNull MultiBufferSource bufferSource, int packedLight, float partialTick) {
    }

    @Override
    protected void setupRotations(@NotNull PlayerBodyEntity entity, @NotNull PoseStack poseStack, float bob, float yBodyRot, float partialTick, float scale) {
        int animTickEnd = 20;
        float t = Math.min(entity.tickCount + partialTick, animTickEnd) / animTickEnd;
        float animProgress = EasingUtil.BOUNCE_OUT.ease(t, 0f, 1f, 1f);

        poseStack.mulPose(Axis.YP.rotationDegrees(90f - yBodyRot));
        poseStack.translate(1.0F, 0.0F, 0.0F);
        poseStack.translate(0.0F, animProgress * 0.15F, 0.0F);
        poseStack.mulPose(Axis.ZP.rotationDegrees(animProgress * this.getFlipDegrees(entity)));
        poseStack.mulPose(Axis.YP.rotationDegrees(90.0F));
    }

    @Override
    protected void scale(@NotNull PlayerBodyEntity entity, @NotNull PoseStack poseStack, float partialTickTime) {
        float g = 0.9375F;
        poseStack.scale(g, g, g);
    }

    @Override
    protected float getAttackAnim(@NotNull PlayerBodyEntity entity, float partialTicks) {
        return 0.0F;
    }

    @Override
    protected float getBob(@NotNull PlayerBodyEntity entity, float partialTick) {
        return 0.1F;
    }
}
