package com.mike5321.appletrain.client.scenery;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.scenery.SceneryScrollMath;
import com.mike5321.appletrain.scenery.ScenerySegmentKind;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;

/**
 * Intercepts Create {@code TrackBlockEntity} turnout tags in staged scenery chunks so they never
 * spawn unshifted Flywheel visuals in the off-axis staging bands, and renders their primary
 * {@code BezierConnection} ties and rails at the live scrolled world coordinates across Vanilla,
 * Sodium, and Iris shaders.
 */
final class SceneryTrackTurns {
    private static final ResourceLocation CREATE_TRACK_BE_ID =
            ResourceLocation.fromNamespaceAndPath("create", "track");

    private static final @Nullable MethodHandle NEW_BEZIER;
    private static final @Nullable MethodHandle GET_BOUNDS;
    private static final @Nullable MethodHandle RENDER_BEZIER_TURN;

    static {
        MethodHandle ctor = null;
        MethodHandle bounds = null;
        MethodHandle render = null;
        try {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            Class<?> bezierClass = Class.forName("com.simibubi.create.content.trains.track.BezierConnection");
            Class<?> rendererClass = Class.forName("com.simibubi.create.content.trains.track.TrackRenderer");
            ctor = lookup.findConstructor(bezierClass,
                    MethodType.methodType(void.class, CompoundTag.class, BlockPos.class));
            bounds = lookup.findVirtual(bezierClass, "getBounds",
                    MethodType.methodType(AABB.class));
            render = lookup.findStatic(rendererClass, "renderBezierTurn",
                    MethodType.methodType(void.class, Level.class, bezierClass, PoseStack.class, VertexConsumer.class));
        } catch (Throwable t) {
            AppleTrainMod.LOGGER.warn("[Scenery] Create BezierConnection renderer unavailable; curved turnout rails will not render.", t);
        }
        NEW_BEZIER = ctor;
        GET_BOUNDS = bounds;
        RENDER_BEZIER_TURN = render;
    }

    private record StagedTurn(
            ScenerySegmentKind kind,
            int colIndex,
            int stageChunkX,
            int stageChunkZ,
            BlockPos stagedPos,
            AABB stagedBounds,
            Object bezierConnection
    ) {}

    private static final List<StagedTurn> STAGED_TURNS = new ArrayList<>();
    private static boolean renderFailureLogged;

    private SceneryTrackTurns() {
    }

    static void clear() {
        STAGED_TURNS.clear();
    }

    /**
     * Returns {@code true} if {@code type} is {@code create:track} (consuming it so {@code ClientLevel}
     * never instantiates an unshifted {@code TrackBlockEntity} in the staging band).
     */
    static boolean captureStagedTurn(
            int anchorChunkX,
            int anchorChunkZ,
            int stageChunkX,
            int stageChunkZ,
            BlockPos mutablePos,
            BlockEntityType<?> type,
            @Nullable CompoundTag tag
    ) {
        if (!CREATE_TRACK_BE_ID.equals(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type))) {
            return false;
        }
        if (tag == null || NEW_BEZIER == null || GET_BOUNDS == null || RENDER_BEZIER_TURN == null) {
            return true;
        }
        ScenerySegmentKind kind = SceneryScrollMath.activeSegmentForChunk(
                stageChunkX, stageChunkZ, anchorChunkX, anchorChunkZ);
        if (kind == null) {
            return true;
        }
        int colIndex = stageChunkX - anchorChunkX - kind.stageActiveStartRelChunkX();
        if (colIndex < 0 || colIndex >= kind.activeChunksX()) {
            return true;
        }

        ListTag connections = tag.getList("Connections", Tag.TAG_COMPOUND);
        if (connections.isEmpty()) {
            return true;
        }
        BlockPos stagedPos = mutablePos.immutable();
        for (int i = 0; i < connections.size(); i++) {
            CompoundTag connTag = connections.getCompound(i);
            if (!connTag.getBoolean("Primary")) {
                continue;
            }
            try {
                Object bezier = NEW_BEZIER.invoke(connTag, stagedPos);
                AABB bounds = (AABB) GET_BOUNDS.invoke(bezier);
                STAGED_TURNS.add(new StagedTurn(
                        kind, colIndex, stageChunkX, stageChunkZ, stagedPos, bounds, bezier));
            } catch (Throwable t) {
                if (!renderFailureLogged) {
                    renderFailureLogged = true;
                    AppleTrainMod.LOGGER.error("[Scenery] Failed to decode Create BezierConnection at {}", stagedPos, t);
                }
            }
        }
        return true;
    }

    static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            return;
        }
        if (RENDER_BEZIER_TURN == null || STAGED_TURNS.isEmpty() || !SceneryClientManager.isScrollingActive()) {
            return;
        }
        SceneryScrollMath.FrameContext frame = SceneryClientManager.currentFrame();
        if (frame == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }

        PoseStack poseStack = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
        VertexConsumer vb = null;

        for (StagedTurn turn : STAGED_TURNS) {
            SceneryScrollMath.SectionShift shift = frame.column(turn.kind, turn.colIndex);
            if (!shift.visible()) {
                continue;
            }
            double dxFromCam = turn.stageChunkX * 16 + 8 + shift.deltaX() - frame.cameraWorldX();
            if (!SceneryScrollMath.withinDrawLimits(dxFromCam, frame.firstIncompleteAhead(), frame.firstIncompleteBehind())) {
                continue;
            }
            if (SceneryClientManager.meshSections(turn.stageChunkX, turn.stageChunkZ) == null) {
                continue;
            }
            AABB shiftedBounds = turn.stagedBounds.move(shift.deltaX(), shift.deltaY(), shift.deltaZ());
            if (!event.getFrustum().isVisible(shiftedBounds)) {
                continue;
            }

            if (vb == null) {
                vb = bufferSource.getBuffer(RenderType.cutoutMipped());
            }
            double tx = (turn.stagedPos.getX() - cam.x) + shift.deltaX();
            double ty = (turn.stagedPos.getY() - cam.y) + shift.deltaY();
            double tz = (turn.stagedPos.getZ() - cam.z) + shift.deltaZ();
            poseStack.pushPose();
            poseStack.translate(tx, ty, tz);
            try {
                RENDER_BEZIER_TURN.invoke((Level) level, turn.bezierConnection, poseStack, vb);
            } catch (Throwable t) {
                if (!renderFailureLogged) {
                    renderFailureLogged = true;
                    AppleTrainMod.LOGGER.error("[Scenery] Failed to render Create BezierConnection at {}", turn.stagedPos, t);
                }
            } finally {
                poseStack.popPose();
            }
        }

        if (vb != null) {
            bufferSource.endBatch(RenderType.cutoutMipped());
        }
    }
}
