package com.mike5321.appletrain.client.scenery;

import com.mike5321.appletrain.scenery.SceneryScrollMath;
import com.mike5321.appletrain.scenery.ScenerySegmentKind;
import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;

/**
 * Render-thread only. Leave the occlusion graph's own list untouched. A stage slot may
 * be behind the camera or outside its distance circle while the actual mesh is nearby.
 * Resolve slots directly in ViewArea, then give Vanilla separate compile and draw lists.
 */
public final class VanillaScenerySections {
    private final ObjectArrayList<RenderSection> draw = new ObjectArrayList<>();
    private final ObjectArrayList<RenderSection> compile = new ObjectArrayList<>();
    private final ObjectArrayList<RenderSection> candidates = new ObjectArrayList<>();
    private final DoubleArrayList drawOffsets = new DoubleArrayList();
    private final LongOpenHashSet claimed = new LongOpenHashSet();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private double[] distance = new double[0];
    private double[] priority = new double[0];
    private final Comparator<RenderSection> byDistance = Comparator.comparingDouble(s -> distance[s.index]);
    private final Comparator<RenderSection> byPriority = Comparator.comparingDouble(s -> priority[s.index]);
    private long generation;

    public ObjectArrayList<RenderSection> drawList() {
        return draw;
    }

    public ObjectArrayList<RenderSection> prepare(ObjectArrayList<RenderSection> ordinary, ViewArea area,
            SectionRenderDispatcher dispatcher, Camera camera, Frustum frustum, SceneryScrollMath.FrameContext frame) {
        draw.clear();
        compile.clear();
        candidates.clear();
        drawOffsets.clear();
        if (generation != SceneryClientManager.generation() || distance.length != area.sections.length) {
            generation = SceneryClientManager.generation();
            claimed.clear();
            distance = new double[area.sections.length];
            priority = new double[area.sections.length];
        }

        Vec3 eye = camera.getPosition();
        int cameraZ = SectionPos.posToSectionCoord(eye.z);
        for (RenderSection section : ordinary) {
            BlockPos origin = section.getOrigin();
            int cx = origin.getX() >> 4, cz = origin.getZ() >> 4;
            if (SceneryClientManager.isProtectedStagingSlot(cx, cz)) continue;
            compile.add(section);
            if (!frame.hideLegacyHarpyBands() || (origin.getY() >= 64 && Math.abs(cz - cameraZ) < 8)) {
                distance[section.index] = eye.distanceToSqr(origin.getX() + 8, origin.getY() + 8, origin.getZ() + 8);
                draw.add(section);
            }
        }

        int ready = 0, total = 0;
        int ordinaryEnd = draw.size();
        double ahead = Double.POSITIVE_INFINITY, behind = Double.POSITIVE_INFINITY;
        for (ScenerySegmentKind kind : frame.columns().keySet()) {
            for (int i = 0; i < kind.activeChunksX(); i++) {
                var shift = frame.column(kind, i);
                if (!shift.visible()) continue;
                int cx = frame.anchorChunkX() + kind.stageActiveStartRelChunkX() + i;
                double dx = cx * 16 + 8 + shift.deltaX() - eye.x;
                boolean stripBuilt = true;
                boolean departure = SceneryClientManager.preparingPreview() && SceneryClientManager.departureColumn(dx);
                for (int dz = -ScenerySegmentKind.VISIBLE_HALF_Z; dz <= ScenerySegmentKind.VISIBLE_HALF_Z; dz++) {
                    int cz = frame.anchorChunkZ() + kind.stageBandCenterRelChunkZ() + dz;
                    if (departure) total++;
                    var sections = SceneryClientManager.meshSections(cx, cz);
                    if (sections == null) {
                        stripBuilt = false;
                        continue;
                    }
                    boolean complete = true;
                    for (var it = sections.iterator(); it.hasNext();) {
                        pos.set(cx * 16, it.nextInt() * 16, cz * 16);
                        RenderSection section = area.getRenderSectionAt(pos);
                        // ViewArea uses modulo indexing. Never capture a different world column.
                        if (section == null || !section.getOrigin().equals(pos)) {
                            stripBuilt = false;
                            complete = false;
                            continue;
                        }
                        if (claimed.add(pos.asLong())) {
                            // Cancel pending work and invalidate an old generation's mesh, keeping its VBOs.
                            section.setOrigin(pos.getX(), pos.getY(), pos.getZ());
                        }
                        boolean built = section.getCompiled() != SectionRenderDispatcher.CompiledSection.UNCOMPILED;
                        boolean dirty = section.isDirty();
                        if (dirty || !built) complete = false;
                        if (!built) stripBuilt = false;
                        if (!dirty && (!built || section.getCompiled().hasNoRenderableLayers())) continue;

                        var box = section.getBoundingBox().move(shift.deltaX(), shift.deltaY(), shift.deltaZ());
                        boolean visible = frustum.isVisible(box);
                        double d2 = eye.distanceToSqr(box.minX + 8, box.minY + 8, box.minZ + 8);
                        if (visible && built) {
                            distance[section.index] = d2;
                            draw.add(section);
                            drawOffsets.add(dx);
                        }
                        if (dirty) {
                            // Warm both sides at departure. Then prefer the current view and track ahead.
                            // Complete a near column before spending the budget on distant
                            // peaks. Off-axis walls must already be ready when the player turns.
                            priority[section.index] = (departure ? 0 : 200_000)
                                    + (dx >= -144 && dx <= 96 ? 0 : 40_000)
                                    + d2 + (visible ? 0 : 4_096) + (dx > 0 ? 8_192 : 0);
                            candidates.add(section);
                        }
                    }
                    if (departure && complete) ready++;
                }
                if (!stripBuilt) {
                    if (dx < 0) ahead = Math.min(ahead, -dx);
                    else behind = Math.min(behind, dx);
                }
            }
        }
        // A distant peak may finish before its base. Reveal the vista up to the first
        // unfinished strip on each side, leaving the foreground free to fill in on load.
        if (!drawOffsets.isEmpty() && (Double.isFinite(ahead) || Double.isFinite(behind))) {
            int end = ordinaryEnd;
            for (int i = 0; i < drawOffsets.size(); i++) {
                double dx = drawOffsets.getDouble(i);
                if (SceneryScrollMath.withinDrawLimits(dx, ahead, behind)) {
                    draw.set(end++, draw.get(ordinaryEnd + i));
                }
            }
            draw.size(end);
        }
        SceneryClientManager.limitPreviewAdvance(Math.min(ahead, SceneryScrollMath.VISIBLE_HALF_SPAN_METRES));
        if (total > 0) SceneryClientManager.reportPreparation(ready, total);
        int queued = dispatcher.getToBatchCount(), uploading = dispatcher.getToUpload();
        SceneryClientManager.updateLoad(queued, uploading);
        int budget = Math.clamp(96 - queued - uploading, 0, 32);
        if (budget > 0 && !candidates.isEmpty()) {
            candidates.sort(byPriority);
            for (int i = 0; i < Math.min(budget, candidates.size()); i++) compile.add(candidates.get(i));
        }
        // Vanilla traverses this list in reverse for translucency.
        draw.sort(byDistance);
        return compile;
    }
}
