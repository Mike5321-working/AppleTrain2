package com.mike5321.appletrain.client.render;

import com.mike5321.appletrain.scenery.ValleyRide;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

import static net.minecraft.world.level.block.Blocks.*;

/** A visual cabin tied to the seated camera. Terrain, bridges and landmarks are normal world blocks. */
public final class ValleyCarriage {
    private ValleyCarriage() {}

    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.level.dimension() != ValleyRide.LEVEL || mc.player == null
                || !mc.options.getCameraType().isFirstPerson() || event.getCamera().getEntity() != mc.player
                || !(mc.player.getVehicle() instanceof Minecart)) return;
        var pose = event.getPoseStack();
        Block upholstery = mc.player.getZ() < 0 ? RED_WOOL : CYAN_WOOL;
        part(pose, DARK_OAK_PLANKS, -5,-1.58,-2, 10,.25,4);
        part(pose, SPRUCE_PLANKS, -5,1.43,-2, 10,.2,4);
        for (int side : new int[]{-1, 1}) {
            double z = side > 0 ? 1.46 : -1.68;
            part(pose, DARK_OAK_PLANKS, -5,-1.4,z,10,.46,.22);
            part(pose, SPRUCE_PLANKS, -5,-.94,z-.07,10,.10,.36);
            part(pose, DARK_OAK_PLANKS, -5,1.02,z,10,.46,.22);
            part(pose, CUT_COPPER, -5,.97,z,10,.05,.22);
            for (int i = -3; i <= 6; i += 3) {
                part(pose, STRIPPED_DARK_OAK_LOG, i-1.485,-.92,z,.12,1.98,.22);
                part(pose, CUT_COPPER, i-1.505,-.92,z-.01,.16,.14,.24);
                if (i == 0 || i == 6) continue;
                part(pose, upholstery, i-1.12,-1.15,side*.91-.45,2.24,.32,.9);
                part(pose, upholstery, i-1.12,-.85,side*.91-.45,.22,.88,.9);
            }
            part(pose, DARK_OAK_PLANKS, side*4.85,-1.4,-2,.16,3,4);
            part(pose, OCHRE_FROGLIGHT, side*2-.4,1.35,-.2,.8,.08,.4);
        }
    }

    private static void part(PoseStack pose, Block block, double x, double y, double z, double w, double h, double d) {
        var mc = Minecraft.getInstance();
        pose.pushPose();
        pose.translate(x,y,z);
        pose.scale((float)w,(float)h,(float)d);
        mc.getBlockRenderer().renderSingleBlock(block.defaultBlockState(), pose, mc.renderBuffers().bufferSource(),
                LightTexture.pack(10, 14), OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
        pose.popPose();
    }
}
