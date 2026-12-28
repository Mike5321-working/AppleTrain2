package com.mike5321.appletrain.client.render.blockentity;

import com.mike5321.appletrain.blockentity.HornBlockEntity;
import com.mike5321.appletrain.client.util.EasingUtil;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;

public class HornBlockEntityRenderer implements BlockEntityRenderer<HornBlockEntity> {
    private final BlockRenderDispatcher renderDispatcher;

    public HornBlockEntityRenderer(BlockEntityRendererProvider.@NotNull Context ctx) {
        this.renderDispatcher = ctx.getBlockRenderDispatcher();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void render(@NotNull HornBlockEntity entity, float partialTick, @NotNull PoseStack poseStack, @NotNull MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        poseStack.pushPose();
        float pull = EasingUtil.CUBIC_IN.ease((float) Mth.lerp(partialTick, entity.prevPull, entity.pull), 0f, 1f, 1f) / 2f;
        poseStack.translate(0f, -pull, 0f);

        BlockState state = entity.getBlockState();
        this.renderDispatcher.getModelRenderer().renderModel(
                poseStack.last(),
                bufferSource.getBuffer(ItemBlockRenderTypes.getRenderType(state, false)),
                state,
                this.renderDispatcher.getBlockModel(state),
                1.0f, 1.0f, 1.0f,
                packedLight, packedOverlay
        );

        poseStack.pushPose();
        BlockState chain = Blocks.CHAIN.defaultBlockState();
        poseStack.translate(0f, 1f, 0f);
        this.renderDispatcher.getModelRenderer().renderModel(
                poseStack.last(),
                bufferSource.getBuffer(ItemBlockRenderTypes.getRenderType(chain, false)),
                chain,
                this.renderDispatcher.getBlockModel(chain),
                1.0f, 1.0f, 1.0f,
                packedLight, packedOverlay
        );
        poseStack.translate(0f, 1f, 0f);
        this.renderDispatcher.getModelRenderer().renderModel(
                poseStack.last(),
                bufferSource.getBuffer(ItemBlockRenderTypes.getRenderType(chain, false)),
                chain,
                this.renderDispatcher.getBlockModel(chain),
                1.0f, 1.0f, 1.0f,
                packedLight, packedOverlay
        );
        poseStack.popPose();

        poseStack.popPose();
    }
}
