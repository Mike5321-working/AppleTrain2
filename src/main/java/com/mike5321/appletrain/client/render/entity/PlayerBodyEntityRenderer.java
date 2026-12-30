package com.mike5321.appletrain.client.render.entity;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.client.model.ModModelLayers;
import com.mike5321.appletrain.client.model.entity.PlayerSkeletonEntityModel;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.client.util.EasingUtil;
import com.mike5321.appletrain.entity.PlayerBodyEntity;
import com.mike5321.appletrain.game.GameConstants;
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
 * Renders dead player corpses with timed decomposition into a skeleton.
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

        poseStack.pushPose();
        float clamp = Mth.clamp(
                (float) (playerBodyEntity.tickCount - GameConstants.TIME_TO_DECOMPOSITION) / GameConstants.DECOMPOSING_TIME,
                0f,
                GameConstants.TIME_TO_DECOMPOSITION + GameConstants.DECOMPOSING_TIME
        );
        float ease = EasingUtil.CUBIC_IN.ease(clamp, 0f, -1f, 1f);
        if (ease > -1f) {
            poseStack.translate(0f, ease, 0f);
            this.renderBody(playerBodyEntity, entityYaw, partialTicks, poseStack, bufferSource, packedLight, 1f);
        }
        poseStack.popPose();

        this.renderSkeleton(playerBodyEntity, entityYaw, partialTicks, poseStack, bufferSource, packedLight, 1f);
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

        // Apply V8 face-down prone sprawl limbs matching the live downed player pose
        float fallU = livingEntity.isAlreadyProne()
                ? 1.0f
                : Mth.clamp((livingEntity.tickCount + partialTicks) / 17.0f, 0f, 1f);
        float wSlam = Mth.clamp((fallU - 0.55f) / 0.45f, 0f, 1f);
        wSlam = wSlam * wSlam * (3f - 2f * wSlam);
        model.head.xRot = 0.34f * wSlam;
        model.head.yRot = 0.44f * wSlam;
        model.head.zRot = 0.22f * wSlam;
        model.hat.copyFrom(model.head);
        model.leftArm.xRot = -2.55f * wSlam;
        model.rightArm.xRot = -2.82f * wSlam;
        model.leftArm.zRot = -0.42f * wSlam;
        model.rightArm.zRot = 0.18f * wSlam;
        model.leftLeg.xRot = 0.05f;
        model.rightLeg.xRot = -0.04f;
        model.leftLeg.zRot = -0.16f * wSlam;
        model.rightLeg.zRot = 0.06f * wSlam;
        if (model instanceof PlayerModel<PlayerBodyEntity> pm) {
            pm.leftSleeve.copyFrom(pm.leftArm);
            pm.rightSleeve.copyFrom(pm.rightArm);
            pm.leftPants.copyFrom(pm.leftLeg);
            pm.rightPants.copyFrom(pm.rightLeg);
        }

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
        float u = entity.isAlreadyProne()
                ? 1.0f
                : Mth.clamp((entity.tickCount + partialTick) / 17.2f, 0f, 1f);
        float tDrop = Mth.clamp((u - 0.16f) / 0.62f, 0f, 1f);
        float wDrop = (float) Math.pow(tDrop * tDrop * (3f - 2f * tDrop), 1.48);
        float bounce = (!entity.isAlreadyProne() && u > 0.78f && u < 0.99f)
                ? Mth.sin(((u - 0.78f) / 0.21f) * Mth.PI) * (1f - (u - 0.78f) / 0.21f) * 0.062f
                : 0f;

        float pitchRad = Mth.lerp((float) Math.pow(wDrop, 0.88), 0.04f, 1.54f) - bounce * 1.15f;
        float pelvisY = Mth.lerp(wDrop, com.mike5321.appletrain.client.downed.DownedPoseMath.LEG_L, 0.135f) + bounce * 0.48f;
        float rootY = Math.max(0.0f, pelvisY - com.mike5321.appletrain.client.downed.DownedPoseMath.LEG_L * Mth.cos(pitchRad));
        float backShift = wDrop * com.mike5321.appletrain.client.downed.DownedPoseMath.PRONE_CENTER_SHIFT;
        float lateralX = wDrop * 0.02f;

        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - yBodyRot));
        poseStack.translate(lateralX, rootY, backShift);
        poseStack.mulPose(Axis.YP.rotationDegrees(2.86F * wDrop));
        poseStack.mulPose(Axis.XP.rotationDegrees(-pitchRad * Mth.RAD_TO_DEG));
        poseStack.mulPose(Axis.ZP.rotationDegrees(4.0F * wDrop));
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
