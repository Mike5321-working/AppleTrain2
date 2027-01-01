package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.scenery.SceneryWorldService;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/** The client may request a visible mesh or acknowledge a platform. It cannot nominate a world or region. */
public final class TrainNetwork {
    // Smaller radii allow repeatable single-mesh profiling on an otherwise identical client.
    private static final int PRELOAD = Math.clamp(Integer.getInteger("appletrain.scenePreload", 192), 16, 512);
    private static final int MAX_PACKETS_PER_TICK = 4;
    private static Consumer<CompoundTag> receiver = tag -> {};
    private final Map<UUID, Viewer> viewers = new HashMap<>();
    private final Map<Part, Encoded> cache = new HashMap<>();
    private record Part(String id, int offset) {}
    private record Encoded(Update update, int ints) {}

    public record Update(CompoundTag tag) implements CustomPacketPayload {
        public static final Type<Update> TYPE = new Type<>(AppleTrainMod.id("train_scene"));
        static final StreamCodec<FriendlyByteBuf, Update> CODEC = StreamCodec.composite(
                ByteBufCodecs.COMPOUND_TAG, Update::tag, Update::new);
        @Override public Type<Update> type() { return TYPE; }
    }

    /** Moving passengers only need the confirmed odometer between complete public summaries. */
    public record Progress(UUID run, long tick, long units) implements CustomPacketPayload {
        public static final Type<Progress> TYPE = new Type<>(AppleTrainMod.id("train_progress"));
        static final StreamCodec<FriendlyByteBuf, Progress> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Progress::run, ByteBufCodecs.VAR_LONG, Progress::tick,
                ByteBufCodecs.VAR_LONG, Progress::units, Progress::new);
        @Override public Type<Progress> type() { return TYPE; }
    }

    public record Request(UUID run, String id, long version) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(AppleTrainMod.id("train_request"));
        static final StreamCodec<FriendlyByteBuf, Request> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Request::run, ByteBufCodecs.stringUtf8(48), Request::id,
                ByteBufCodecs.VAR_LONG, Request::version, Request::new);
        @Override public Type<Request> type() { return TYPE; }
    }

    public static void installClient(Consumer<CompoundTag> handler) { receiver = handler; }

    public static void register(PayloadRegistrar registrar) {
        TrainControl.register(registrar);
        registrar.playToClient(Update.TYPE, Update.CODEC, (packet, context) ->
                context.enqueueWork(() -> receiver.accept(packet.tag())));
        registrar.playToClient(Progress.TYPE, Progress.CODEC, (packet, context) -> context.enqueueWork(() -> {
            Level level = context.player().level();
            if (level.dimension() == Level.OVERWORLD) level.getData(ModAttachments.TRAIN_STATE)
                    .receiveProgress(packet.run(), packet.tick(), packet.units());
        }));
        registrar.playToServer(Request.TYPE, Request.CODEC, (request, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player && player.level().dimension() == Level.OVERWORLD) {
                TrainData data = TrainData.get(player.serverLevel());
                if (data.active != null) data.service.network.request(player, data.active, request);
            }
        }));
    }

    static void selection(ServerPlayer player, Workshop.Selection selection) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Kind", "Selection");
        tag.putString("Mode", selection.mode().name());
        TrainTemplate template = TrainData.get(player.serverLevel()).templates.get(selection.template());
        if (template != null) tag.put("Template", template.save());
        if (selection.first() != null) tag.putLong("First", selection.first().asLong());
        if (selection.second() != null) tag.putLong("Second", selection.second().asLong());
        PacketDistributor.sendToPlayer(player, new Update(tag));
    }

    /** Sends Overworld wand state: pending ready-area corner + preview train dimensions & origin. */
    static void arenaGuide(ServerPlayer player, TrainData data, @org.jetbrains.annotations.Nullable TrainPlan plan,
                           @org.jetbrains.annotations.Nullable BlockPos firstCorner, int showTicks) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Kind", "ArenaGuide");
        if (firstCorner != null) tag.putLong("First", firstCorner.asLong());
        if (showTicks > 0) tag.putInt("ShowTicks", showTicks);
        if (plan != null && !plan.slots().isEmpty()) {
            try {
                net.minecraft.world.phys.AABB env = LaunchSetup.envelope(data, plan);
                tag.putString("PlanName", plan.name());
                tag.putLong("Origin", plan.origin().asLong());
                tag.putDouble("MinX", env.minX - plan.origin().getX());
                tag.putDouble("MinY", env.minY - plan.origin().getY());
                tag.putDouble("MinZ", env.minZ - plan.origin().getZ());
                tag.putDouble("MaxX", env.maxX - plan.origin().getX());
                tag.putDouble("MaxY", env.maxY - plan.origin().getY());
                tag.putDouble("MaxZ", env.maxZ - plan.origin().getZ());
            } catch (RuntimeException ignored) {
                // Template may be incomplete; client falls back to default 16x7x9 outline.
            }
        }
        PacketDistributor.sendToPlayer(player, new Update(tag));
    }

    private static final class Viewer {
        Map<String, List<Long>> visible = Map.of();
        final LinkedHashMap<String, Integer> pending = new LinkedHashMap<>();
        long lastManifest = Long.MIN_VALUE;
        int requests;
    }

    void forget(UUID player) { viewers.remove(player); }
    void clear() { viewers.clear(); cache.clear(); }

    private void request(ServerPlayer player, TrainRun active, Request request) {
        Viewer viewer = viewers.get(player.getUUID());
        if (viewer == null || !active.id.equals(request.run) || !active.journey.accessible()) return;
        if (request.id.isEmpty()) {
            if (active.station == TrainRun.Station.WAITING && request.version == active.stationEnd
                    && active.intersects(player.getBoundingBox().inflate(3))) active.platformReady.add(player.getUUID());
            return;
        }
        if (!viewer.visible.containsKey(request.id) || viewer.requests >= 64) return;
        TemplateSnapshot snapshot = active.scenes.get(request.id);
        if (snapshot != null && request.version == snapshot.version && !viewer.pending.containsKey(request.id)) {
            viewer.pending.put(request.id, 0);
            viewer.requests++;
        }
    }

    void tick(ServerLevel level, TrainRun run) {
        if (!run.journey.accessible()) return;
        long tick = level.getGameTime();
        TrainView summary = level.getData(ModAttachments.TRAIN_STATE).view();
        Progress progress = run.journey.speed() > 0 && tick % TrainPlayback.INTERVAL == 0
                && summary != null && summary.tick() != tick ? new Progress(run.id, tick, run.journey.units()) : null;
        if (run.scenes.isEmpty() && progress == null) return;
        for (ServerPlayer player : level.players()) {
            int offset = (int) Math.floor(player.getX() - run.plan.origin().getX());
            boolean nearby = offset >= -96 && offset <= run.length() + 96
                    && Math.abs(player.getZ() - run.plan.origin().getZ()) <= 96
                    && Math.abs(player.getY() - run.plan.origin().getY()) <= 128;
            if (progress != null && (nearby || SceneryWorldService.isWatchingTrain(player))) {
                PacketDistributor.sendToPlayer(player, progress);
            }
            if (!nearby) {
                if (viewers.remove(player.getUUID()) != null) sendManifest(player, run, Map.of());
                continue;
            }
            if (run.scenes.isEmpty()) continue;
            Viewer viewer = viewers.computeIfAbsent(player.getUUID(), id -> new Viewer());
            if (viewer.lastManifest == Long.MIN_VALUE || tick - viewer.lastManifest >= 10) {
                long center = run.journey.units() / 72 - offset;
                Map<String, List<Long>> visible = new LinkedHashMap<>();
                List<Itinerary.Occurrence> window = run.route.window(center - PRELOAD, center + PRELOAD - 1);
                // Prioritize the passenger's current segment over both ends of the preload range.
                window.sort(Comparator.comparingLong(p -> Math.max(0, Math.max(p.start() - center, center - p.end()))));
                for (Itinerary.Occurrence part : window) {
                    // Only physical platforms need a mesh for the approach and departure.
                    for (String platform : part.segment().layers()) {
                        var snapshot = run.scenes.get(platform);
                        if (snapshot != null && snapshot.template.scenery().station()) {
                            visible.computeIfAbsent(platform, ignored -> new ArrayList<>()).add(part.end());
                        }
                    }
                }
                if (!viewer.visible.equals(visible) || viewer.lastManifest == Long.MIN_VALUE
                        || run.station == TrainRun.Station.WAITING || tick % 40 < 10) {
                    sendManifest(player, run, visible);
                }
                viewer.lastManifest = tick;
                viewer.requests = 0;
                viewer.visible = visible;
                viewer.pending.keySet().retainAll(visible.keySet());
            }
            sendBlocks(player, run, viewer);
        }
    }

    private void sendBlocks(ServerPlayer player, TrainRun run, Viewer viewer) {
        int budget = SceneBlocks.SLICE;
        for (int n = 0; n < MAX_PACKETS_PER_TICK && !viewer.pending.isEmpty(); n++) {
            var entry = viewer.pending.firstEntry();
            Part part = new Part(entry.getKey(), entry.getValue());
            TemplateSnapshot snapshot = run.scenes.get(part.id);
            Encoded encoded = cache.computeIfAbsent(part, p -> encode(run, snapshot, p));
            if (encoded.ints > budget) break;
            budget -= encoded.ints;
            PacketDistributor.sendToPlayer(player, encoded.update);
            int next = part.offset + SceneBlocks.SLICE;
            if (next >= snapshot.states.length) viewer.pending.pollFirstEntry();
            else viewer.pending.put(part.id, next);
        }
    }

    private static Encoded encode(TrainRun run, TemplateSnapshot snapshot, Part part) {
        CompoundTag packet = new CompoundTag();
        packet.putString("Kind", "Blocks");
        packet.putUUID("Run", run.id);
        packet.putString("Id", part.id);
        packet.putLong("Version", snapshot.version);
        packet.putInt("Offset", part.offset);
        int size = SceneBlocks.encode(packet, snapshot.states, part.offset);
        return new Encoded(new Update(packet), size);
    }

    private static void sendManifest(ServerPlayer player, TrainRun run, Map<String, List<Long>> visible) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Kind", "Manifest");
        tag.putUUID("Run", run.id);
        ListTag list = new ListTag();
        visible.forEach((name, ends) -> {
            TemplateSnapshot snapshot = run.scenes.get(name);
            TrainBox box = snapshot.template.box();
            TrainTemplate.Scenery scene = snapshot.template.scenery();
            CompoundTag entry = new CompoundTag();
            entry.putString("Id", name);
            entry.putLong("Version", snapshot.version);
            entry.putInt("Length", box.length());
            entry.putInt("Height", box.height());
            entry.putInt("Width", box.width());
            entry.putInt("Base", scene.baseY());
            entry.putInt("Center", scene.centerZ());
            entry.putLongArray("Ends", ends);
            list.add(entry);
        });
        tag.put("Visible", list);
        if (run.station == TrainRun.Station.WAITING && !run.doors.isEmpty()) {
            // The edge nearest this passenger is the part of the station their client must actually see.
            BlockPos door = run.doors.stream().min(Comparator.comparingDouble(p -> p.distToCenterSqr(player.position()))).orElseThrow();
            BlockPos landing = run.stationBox.contains(door.north()) ? door.north() : door.south();
            tag.putLong("Landing", landing.asLong());
            tag.putLong("StationEnd", run.stationEnd);
        }
        PacketDistributor.sendToPlayer(player, new Update(tag));
    }
}
