package com.mike5321.appletrain.client.trunk;

import com.mike5321.appletrain.block.RoomTrunkBlock;
import com.mike5321.appletrain.blockentity.RoomTrunkBlockEntity;
import com.mike5321.appletrain.state.world.TrunkPiece;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.Map;

import static com.mike5321.appletrain.client.trunk.TrunkScene.*;

public final class RoomTrunkRenderer implements BlockEntityRenderer<RoomTrunkBlockEntity> {
    private static Map<String, TrunkMesh> parts;
    private final Font font;

    public RoomTrunkRenderer(BlockEntityRendererProvider.Context context) {
        parts = TrunkMesh.load();
        font = context.getFont();
    }

    static TrunkMesh piece(int index) { return parts.get("piece" + index); }

    @Override
    public void render(RoomTrunkBlockEntity entity, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var scene = at(entity.getBlockPos());
        float t = scene == null ? 0 : scene.progress();
        float open = ease((t - .157f) / .604f);
        float settle = Mth.sin(Mth.clamp((t - .65f) / .27f, 0, 1) * Mth.PI) * .035f;
        pose.pushPose();
        pose.translate(.5, 0, .5);
        pose.mulPose(Axis.YN.rotationDegrees(entity.getBlockState().getValue(RoomTrunkBlock.FACING).toYRot()));
        pose.scale(SCALE, SCALE, SCALE);
        parts.get("body").render(pose, buffers, light);
        pose.pushPose();
        pose.translate(0, .698, -.567);
        pose.mulPose(Axis.XN.rotation(open * 1.97f + settle));
        parts.get("lid").render(pose, buffers, light);
        pose.popPose();
        for (int sign = -1; sign <= 1; sign += 2) {
            pose.pushPose();
            pose.translate(.66 * sign, .425, .615);
            pose.mulPose(Axis.XP.rotation(2.27f * ease(t / .2f)));
            parts.get("latch").render(pose, buffers, light);
            pose.popPose();
        }
        String title = scene == null || scene.room.isBlank() ? Component.translatable("block.appletrain.room_trunk").getString() : scene.room;
        pose.pushPose();
        pose.translate(0, .471, .594);
        float size = Math.min(.013f, .65f / Math.max(font.width(title), 1));
        pose.scale(size, -size, size);
        font.drawInBatch(title, -font.width(title) / 2f, 0, 0xfffadc9e, false, pose.last().pose(), buffers,
                Font.DisplayMode.NORMAL, 0, light);
        pose.popPose();
        if (scene != null && open > .01f) {
            TrunkShadows.draw(scene, pose, buffers, light);
            for (var prop : scene.props) {
                if (!prop.sample()) continue;
                pose.pushPose();
                pose.mulPose(prop.matrix());
                piece(prop.index).render(pose, buffers, light);
                pose.popPose();
                if (prop.reach > .001f) arm(prop, pose, buffers, light);
            }
        }
        pose.popPose();
    }

    private void arm(Motion prop, PoseStack pose, MultiBufferSource buffers, int light) {
        float withdraw = (1 - prop.reach) * 1.78f;
        pose.pushPose();
        pose.translate((prop.x - 560) / 600 + Mth.sin(prop.yaw) * withdraw,
                FLOOR + .063 + (prop.y + TrunkPiece.ALL.get(prop.index).height * .82) / 600 + withdraw * .09,
                (prop.z - 290) / 600 + Mth.cos(prop.yaw) * withdraw);
        pose.mulPose(Axis.YP.rotation(prop.yaw));
        pose.mulPose(Axis.XN.rotation(.41f));
        parts.get("arm" + prop.sleeve()).render(pose, buffers, light);
        pose.popPose();
    }
}
