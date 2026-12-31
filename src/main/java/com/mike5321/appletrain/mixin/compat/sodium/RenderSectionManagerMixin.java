package com.mike5321.appletrain.mixin.compat.sodium;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mike5321.appletrain.client.scenery.SceneryClientManager;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.RenderSectionVisitor;
import net.caffeinemc.mods.sodium.client.render.chunk.occlusion.OcclusionCuller;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.minecraft.client.Camera;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Disables Sodium unshifted occlusion culling and fog-distance section clipping while staged
 * scenery chunks are actively scrolling via GPU {@code ubo_SectionOffsets}.
 */
@Mixin(value = RenderSectionManager.class, remap = false)
public class RenderSectionManagerMixin {
    @Shadow
    private float getRenderDistance() {
        throw new AssertionError();
    }

    @Shadow private RenderSection getRenderSection(int x, int y, int z) {
        throw new AssertionError();
    }

    // The stage can be disconnected from the camera graph on a low-distance server.
    // Use Sodium's visitor for both paths so its scheduling, sorting and Iris passes
    // remain in control. A staged section must reach the collector exactly once.
    @WrapOperation(method = "createTerrainRenderList", at = @At(value = "INVOKE",
            target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/occlusion/OcclusionCuller;findVisible("
                    + "Lnet/caffeinemc/mods/sodium/client/render/chunk/lists/RenderSectionVisitor;"
                    + "Lnet/caffeinemc/mods/sodium/client/render/viewport/Viewport;FZI)V"))
    private void appletrain$collectScenery(OcclusionCuller culler, RenderSectionVisitor visitor,
            Viewport viewport, float distance, boolean occlusion, int frame, Operation<Void> original) {
        if (!SceneryClientManager.isScrollingActive()) {
            original.call(culler, visitor, viewport, distance, occlusion, frame);
            return;
        }
        RenderSectionVisitor ordinary = section -> {
            if (!SceneryClientManager.isProtectedStagingSlot(section.getChunkX(), section.getChunkZ())) {
                visitor.visit(section);
            }
        };
        original.call(culler, ordinary, viewport, distance, occlusion, frame);
        SceneryClientManager.visitSodiumSections(key -> {
            RenderSection section = getRenderSection(SectionPos.x(key), SectionPos.y(key), SectionPos.z(key));
            if (section == null || section.isDisposed()) return;
            section.setLastVisibleFrame(frame);
            visitor.visit(section);
        });
    }

    @Inject(method = "shouldUseOcclusionCulling", at = @At("HEAD"), cancellable = true)
    private void appletrain$disableOcclusionCullingWhileScrolling(
            Camera camera,
            boolean spectator,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (SceneryClientManager.isScrollingActive()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "getSearchDistance", at = @At("HEAD"), cancellable = true)
    private void appletrain$disableFogOcclusionWhileScrolling(CallbackInfoReturnable<Float> cir) {
        if (SceneryClientManager.isScrollingActive()) {
            cir.setReturnValue(Math.max(this.getRenderDistance(), 48.0f * 16.0f));
        }
    }
}
