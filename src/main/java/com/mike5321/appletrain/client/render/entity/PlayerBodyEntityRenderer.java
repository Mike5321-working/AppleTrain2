package com.mike5321.appletrain.client.render.entity;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.client.downed.DownedPoseMath;
import com.mike5321.appletrain.client.model.ModModelLayers;
import com.mike5321.appletrain.client.model.entity.PlayerSkeletonEntityModel;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.client.util.EasingUtil;
import com.mike5321.appletrain.entity.PlayerBodyEntity;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.state.player.PlayerDownedState.FallStyle;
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
 * Renders dead player corpses using directional/wall-adaptive collapse keyframes that relax smoothly
 * into completely slack, lifeless stillness (visually distinct from clutching/breathing downed survivors),
 * followed by timed decomposition into a skeleton.
 */
public class PlayerBodyEntityRenderer extends LivingEntityRenderer<PlayerBodyEntity, PlayerModel<PlayerBodyEntity>> {
    public static final ResourceLocation DEFAULT_TEXTURE = AppleTrainMod.id("textures/entity/player_body_default.png");
    private static final ResourceLocation SKELETON_TEXTURE = AppleTrainMod.id("textures/entity/player_skeleton.png");

    protected final PlayerSkeletonEntityModel<PlayerBodyEntity> skeletonModel;

    public PlayerBodyEntityRenderer(EntityRendererProvider.Context ctx, boolean slim) {
        super(ctx, new PlayerModel<>(ctx.bakeLayer(slim ? ModModelLayers.PLAYER_BODY_SLIM : ModModelLayers.PLAYER_BODY), slim), 0.0F);
        this.skeletonModel = new PlayerSkeletonEntityModel<>(ctx.bakeLayer(ModModelLayers.PLAYER_SKELETON));
    }

    private static DownedPoseMath.BodyPose evalPose(PlayerBodyEntity entity, float bodyYaw, float partialTicks) {
        FallStyle style = FallStyle.byId(entity.getCorpseStyleId());
        int side = entity.getCorpseSide();
        float wallDist = entity.getWallDist();
        float age = entity.tickCount + partialTicks;
        float u = entity.isAlreadyProne() ? 1.0f : Mth.clamp(age / (DownedPoseMath.FALL_DURATION_SEC * 20.0f), 0f, 1f);
        // Smooth final-breath relaxation into slack lifelessness (0.7s from downed death, or latter half of instant fall)
        float relax = entity.isAlreadyProne()
                ? Mth.clamp(age / 14.0f, 0f, 1f)
                : Mth.clamp((age - 13.0f) / 14.0f, 0f, 1f);
        return DownedPoseMath.computeCorpseBodyPose(style, side, bodyYaw, wallDist, u, relax);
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
        this.model.attackTime = 0.0F;
        this.model.riding = livingEntity.isPassenger();
        this.model.young = livingEntity.isBaby();

        float bodyYaw = Mth.rotLerp(partialTicks, livingEntity.yBodyRotO, livingEntity.yBodyRot);
        float headYaw = Mth.rotLerp(partialTicks, livingEntity.yHeadRotO, livingEntity.yHeadRot);
        float netHeadYaw = headYaw - bodyYaw;
        float headPitch = Mth.lerp(partialTicks, livingEntity.xRotO, livingEntity.getXRot());

        float entityScale = livingEntity.getScale();
        poseStack.scale(entityScale, entityScale, entityScale);
        float bob = this.getBob(livingEntity, partialTicks);
        this.setupRotations(livingEntity, poseStack, bob, bodyYaw, partialTicks, entityScale);
        poseStack.scale(-1.0F, -1.0F, 1.0F);
        this.scale(livingEntity, poseStack, partialTicks);
        poseStack.translate(0.0F, -1.501F, 0.0F);

        model.prepareMobModel(livingEntity, 0.0F, 0.0F, partialTicks);
        model.setupAnim(livingEntity, 0.0F, 0.0F, bob, netHeadYaw, headPitch);

        DownedPoseMath.BodyPose bp = evalPose(livingEntity, bodyYaw, partialTicks);
        model.head.xRot = bp.headXRot();
        model.head.yRot = bp.headYRot();
        model.head.zRot = bp.headZRot();
        model.hat.copyFrom(model.head);

        model.leftArm.xRot = bp.leftArmXRot();
        model.leftArm.yRot = bp.leftArmYRot();
        model.leftArm.zRot = bp.leftArmZRot();

        model.rightArm.xRot = bp.rightArmXRot();
        model.rightArm.yRot = bp.rightArmYRot();
        model.rightArm.zRot = bp.rightArmZRot();

        model.leftLeg.xRot = bp.leftLegXRot();
        model.leftLeg.yRot = bp.leftLegYRot();
        model.leftLeg.zRot = bp.leftLegZRot();
        model.leftLeg.y = 12.0f + bp.leftLegOffY();
        model.leftLeg.z = bp.leftLegOffZ();

        model.rightLeg.xRot = bp.rightLegXRot();
        model.rightLeg.yRot = bp.rightLegYRot();
        model.rightLeg.zRot = bp.rightLegZRot();
        model.rightLeg.y = 12.0f + bp.rightLegOffY();
        model.rightLeg.z = bp.rightLegOffZ();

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
        DownedPoseMath.BodyPose bp = evalPose(entity, yBodyRot, partialTick);
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - bp.fallYawDeg()));
        poseStack.translate(bp.lateralX(), bp.rootY(), bp.rootBackShift());
        poseStack.mulPose(Axis.YP.rotationDegrees(bp.torsoYawDeg()));
        poseStack.mulPose(Axis.XP.rotationDegrees(-bp.torsoPitchDeg()));
        poseStack.mulPose(Axis.ZP.rotationDegrees(bp.torsoRollDeg()));
        poseStack.mulPose(Axis.YP.rotationDegrees(bp.spineRollDeg()));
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
