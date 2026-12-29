package com.mike5321.appletrain.client.train;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.compat.IrisHelper;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.train.TrainNetwork;
import com.mike5321.appletrain.train.TrainView;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** One cache per passenger. Each occurrence has a transform, even when it shares a mesh with another lap. */
final class SceneRenderer {
    private static final int MAX_BLOCKS = 2_097_152;
    private static final int MAX_VBO_BYTES = 64 * 1024 * 1024;
    private static final boolean STATS = Boolean.getBoolean("appletrain.sceneStats");
    private final Map<String, SceneMesh> meshes = new LinkedHashMap<>();
    private final Map<RenderType, List<Draw>> batches = new IdentityHashMap<>();
    private UUID run;
    private int bytes, blocks;
    private long started, lastStats, buildNanos, drawNanos, received;
    private int frames, draws, visibleCopies;
    private boolean loaded;

    private record Draw(SceneMesh.Part part, Vec3 eye, double distance) {}

    void clear() {
        if (STATS && run != null) AppleTrainMod.LOGGER.info("[scene] releasing {} meshes, {} VBO bytes, run {}", meshes.size(), bytes, run);
        meshes.values().forEach(SceneMesh::close);
        meshes.clear();
        batches.clear();
        run = null;
        started = lastStats = buildNanos = drawNanos = received = 0;
        bytes = blocks = frames = draws = visibleCopies = 0;
        loaded = false;
    }

    void manifest(ClientLevel level, TrainView view, CompoundTag packet) {
        if (!view.run().equals(run)) {
            clear();
            run = view.run();
            started = lastStats = System.nanoTime();
        }
        Set<String> visible = new HashSet<>();
        var list = packet.getList("Visible", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); ++i) {
            CompoundTag entry = list.getCompound(i);
            String id = entry.getString("Id");
            SceneMesh mesh = meshes.get(id);
            if (mesh != null && mesh.version == entry.getLong("Version")) visible.add(id);
        }
        meshes.entrySet().removeIf(entry -> {
            if (visible.contains(entry.getKey())) return false;
            SceneMesh old = entry.getValue();
            bytes -= old.bytes;
            blocks -= old.states.length;
            old.close();
            return true;
        });
        for (int i = 0; i < list.size(); ++i) {
            CompoundTag entry = list.getCompound(i);
            String id = entry.getString("Id");
            SceneMesh mesh = meshes.get(id);
            if (mesh == null) {
                mesh = new SceneMesh(entry, level, view.origin());
                if (blocks + mesh.states.length > MAX_BLOCKS) {
                    AppleTrainMod.LOGGER.warn("Scenery {} exceeds the active block budget", id);
                    break;
                }
                meshes.put(id, mesh);
                blocks += mesh.states.length;
            }
            mesh.ends = entry.getLongArray("Ends");
        }
    }

    void receive(CompoundTag data) {
        if (!data.getUUID("Run").equals(run)) return;
        SceneMesh mesh = meshes.get(data.getString("Id"));
        if (mesh == null) return;
        int ints = mesh.accept(data);
        if (STATS) received += 4L * ints;
    }

    void tick(@Nullable TrainView view) {
        if (run == null) return;
        if (view == null || !run.equals(view.run())) {
            clear();
            return;
        }
        int pending = 0;
        for (SceneMesh mesh : meshes.values()) {
            if (mesh.downloaded() || mesh.failed) continue;
            if (mesh.lastRequest < 0 || view.tick() - mesh.lastRequest >= 120) {
                PacketDistributor.sendToServer(new TrainNetwork.Request(run, mesh.id, mesh.version));
                mesh.lastRequest = view.tick();
            }
            if (++pending >= 3) break;
        }
    }

    @Nullable Component diagnostic() {
        int ready = 0;
        for (SceneMesh mesh : meshes.values()) {
            if (mesh.failed) return Component.translatable("appletrain.scene.failed", mesh.id);
            if (mesh.ready()) ready++;
        }
        return ready == meshes.size() ? null : Component.translatable("appletrain.scene.loading", ready, meshes.size());
    }

    private void upload() {
        long start = System.nanoTime();
        int budget = 4;
        for (SceneMesh mesh : meshes.values()) {
            while (mesh.downloaded() && !mesh.ready() && !mesh.failed) {
                bytes += mesh.buildPart();
                if (bytes > MAX_VBO_BYTES) {
                    bytes -= mesh.bytes;
                    mesh.close();
                    mesh.failed = true;
                    AppleTrainMod.LOGGER.warn("Scenery {} exceeds {} VBO bytes", mesh.id, MAX_VBO_BYTES);
                }
                if (--budget == 0 || System.nanoTime() - start > 4_000_000) return;
            }
        }
    }

    private void submit(RenderLevelStageEvent event, SceneMesh mesh, Vec3 base) {
        Vec3 eye = event.getCamera().getPosition().subtract(base);
        boolean visible = false;
        for (SceneMesh.Part part : mesh.parts) {
            if (!event.getFrustum().isVisible(part.bounds().move(base))) continue;
            visible = true;
            batches.computeIfAbsent(part.type(), k -> new ArrayList<>())
                    .add(new Draw(part, eye, part.bounds().getCenter().distanceToSqr(eye)));
        }
        if (STATS && visible) visibleCopies++;
    }

    void render(RenderLevelStageEvent event, ClientLevel level, TrainView view, SideRenderer side) {
        long start = STATS ? System.nanoTime() : 0;
        if (view.run().equals(run)) upload();
        long uploaded = STATS ? System.nanoTime() : 0;
        double distance = level.getData(ModAttachments.TRAIN_STATE).displayDistance(event.getPartialTick().getGameTimeDeltaPartialTick(true));
        batches.values().forEach(List::clear);
        if (view.run().equals(run)) {
            for (SceneMesh mesh : meshes.values()) {
                if (mesh.parts.isEmpty() || mesh.failed) continue;
                for (long end : mesh.ends) {
                    if (view.platform() != null && end == view.stationEnd() && view.station().equals(mesh.id)) continue;
                    // Subtract in double precision before uploading the camera-relative model matrix.
                    double x = view.origin().getX() + (distance - end);
                    double y = view.origin().getY() - mesh.base;
                    double z = view.origin().getZ() - mesh.center;
                    submit(event, mesh, new Vec3(x, y, z));
                }
            }
        }
        side.render(level, view, event.getPartialTick().getGameTimeDeltaPartialTick(true), (mesh, base) -> submit(event, mesh, base));
        for (RenderType layer : RenderType.chunkBufferLayers()) {
            List<Draw> batch = batches.get(layer);
            if (batch == null || batch.isEmpty()) continue;
            if (layer == RenderType.translucent()) batch.sort(Comparator.comparingDouble(Draw::distance).reversed());
            layer.setupRenderState();
            try {
                var shader = RenderSystem.getShader();
                if (shader == null) continue;
                drawBatch(shader, event, batch);
                if (STATS) draws += batch.size();
            } finally {
                VertexBuffer.unbind();
                layer.clearRenderState();
            }
        }
        if (STATS) measure(view, start, uploaded, distance);
    }

    /** Vanilla computes fog from Position + ChunkOffset, before applying the model-view transform. */
    private static void drawBatch(ShaderInstance shader, RenderLevelStageEvent event, List<Draw> batch) {
        var offset = shader.CHUNK_OFFSET;
        Matrix4f model = event.getModelViewMatrix();
        Matrix4f projection = event.getProjectionMatrix();
        var window = Minecraft.getInstance().getWindow();
        Vec3 last = null;
        try {
            if (offset != null) {
                shader.setDefaultUniforms(VertexFormat.Mode.QUADS, model, projection, window);
                shader.apply();
            }
            for (Draw draw : batch) {
                Vec3 eye = draw.eye;
                if (last != eye) {
                    float x = (float) -eye.x, y = (float) -eye.y, z = (float) -eye.z;
                    if (offset != null) {
                        offset.set(x, y, z);
                        offset.upload();
                    } else {
                        // Some shader packs expose only a model matrix.
                        shader.setDefaultUniforms(VertexFormat.Mode.QUADS, new Matrix4f(model).translate(x, y, z), projection, window);
                        shader.apply();
                    }
                    last = eye;
                }
                var buffer = draw.part.buffer();
                buffer.bind();
                draw.part.sort(eye);
                buffer.draw();
            }
        } finally {
            if (offset != null) offset.set(0f, 0f, 0f);
            shader.clear();
        }
    }

    private void measure(TrainView view, long start, long uploaded, double distance) {
        long now = System.nanoTime();
        if (started == 0) started = lastStats = now;
        if (!loaded && !meshes.isEmpty() && diagnostic() == null) {
            AppleTrainMod.LOGGER.info("[scene] initial window ready in {} ms", (now - started) / 1_000_000);
            loaded = true;
        }
        buildNanos += uploaded - start;
        drawNanos += now - uploaded;
        frames++;
        if (now - lastStats < 5_000_000_000L) return;
        var runtime = Runtime.getRuntime();
        AppleTrainMod.LOGGER.info(String.format(Locale.ROOT,
                "[scene] run=%s s=%.2f segment=%d lap=%d iris=%s meshes=%d copies=%d visible=%.1f draws=%.1f vbo=%d cpuStates=%d heapMiB=%d rxBytes=%d frameMs=%.2f buildMs=%.3f drawMs=%.3f",
                view.run(), distance, view.segment(), view.lap(), IrisHelper.isIrisShaderPackInUse(), meshes.size(),
                meshes.values().stream().mapToInt(m -> m.ends.length).sum(), visibleCopies / (double) frames, draws / (double) frames,
                bytes, blocks * 4, (runtime.totalMemory() - runtime.freeMemory()) >> 20, received,
                (now - lastStats) / 1e6 / frames, buildNanos / 1e6 / frames, drawNanos / 1e6 / frames));
        lastStats = now;
        frames = draws = visibleCopies = 0;
        buildNanos = drawNanos = 0;
    }
}
