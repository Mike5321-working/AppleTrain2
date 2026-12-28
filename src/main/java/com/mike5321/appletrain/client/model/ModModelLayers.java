package com.mike5321.appletrain.client.model;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.client.model.entity.PlayerSkeletonEntityModel;
import com.mike5321.appletrain.client.render.blockentity.SmallDoorBlockEntityRenderer;
import com.mike5321.appletrain.client.render.blockentity.WheelBlockEntityRenderer;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/**
 * Registers all custom entity and block entity ModelLayerLocations.
 */
public final class ModModelLayers {
    public static final ModelLayerLocation SMALL_DOOR = layer("small_door");
    public static final ModelLayerLocation PLAYER_BODY = layer("player_body");
    public static final ModelLayerLocation PLAYER_BODY_SLIM = layer("player_body_slim");
    public static final ModelLayerLocation WHEEL = layer("wheel");
    public static final ModelLayerLocation PLAYER_SKELETON = layer("player_skeleton");

    private ModModelLayers() {
    }

    public static void onRegisterLayerDefinitions(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(SMALL_DOOR, SmallDoorBlockEntityRenderer::createBodyLayer);
        event.registerLayerDefinition(PLAYER_BODY, () -> LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, false), 64, 64));
        event.registerLayerDefinition(PLAYER_BODY_SLIM, () -> LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, true), 64, 64));
        event.registerLayerDefinition(WHEEL, WheelBlockEntityRenderer::createBodyLayer);
        event.registerLayerDefinition(PLAYER_SKELETON, PlayerSkeletonEntityModel::createBodyLayer);
    }

    private static ModelLayerLocation layer(String id) {
        return new ModelLayerLocation(AppleTrainMod.id(id), "main");
    }
}
