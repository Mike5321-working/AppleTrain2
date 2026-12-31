package com.mike5321.appletrain.client.scenery;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.game.mapeffect.HarpyExpressTrainMapEffect;
import com.mike5321.appletrain.scenery.SceneryLoopGraph;
import com.mike5321.appletrain.scenery.SceneryNetwork;
import com.mike5321.appletrain.scenery.SceneryScrollMath;
import com.mike5321.appletrain.scenery.ScenerySegmentKind;
import com.mike5321.appletrain.scenery.TrainEnvelope;
import com.mike5321.appletrain.state.world.TrainState;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.caffeinemc.mods.sodium.client.render.chunk.map.ChunkStatus;
import net.caffeinemc.mods.sodium.client.render.chunk.map.ChunkTrackerHolder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.function.LongConsumer;

/**
 * Client-side real-chunk staging manager, tick-budgeted chunk mounter, per-frame chunk-offset
 * context builder, and smooth tunnel sky/fog/skylight darkening controller.
 */
public final class SceneryClientManager {
    public static final int MIN_SCENERY_RENDER_DISTANCE = 22;
    public static final int MIN_CLIENT_CHUNK_STORAGE_RADIUS = 24;
    private static final int MAX_MOUNTED_CHUNKS_PER_TICK = 14;

    private static boolean active;
    private static long generationId;
    private static long seed;
    private static float tunnelProbability = 0.45f;
    private static int anchorChunkX;
    private static int anchorChunkZ;
    private static @Nullable TrainEnvelope envelope;
    private static boolean standalonePreview;
    private static int previewSpeedKmh;
    private static boolean sodium;
    private static int requiredRadius = MIN_SCENERY_RENDER_DISTANCE;
    private static int mountBudget = MAX_MOUNTED_CHUNKS_PER_TICK;
    private static double previewTick = -1;
    private static double previewDistance;
    private static double previewAdvance;
    private static int preparationPercent;
    private static long lastProgressTick;
    private static int stageOffsetX, stageOffsetZ;
    private static final long[] LIGHT_BATCH = new long[MAX_MOUNTED_CHUNKS_PER_TICK];
    private static final LongOpenHashSet OPAQUE = new LongOpenHashSet();
    private static final Long2ObjectOpenHashMap<IntOpenHashSet> MESHABLE = new Long2ObjectOpenHashMap<>();

    private static @Nullable ClientLevel primedLevel;
    private static boolean waitingForViewAreaResize;

    private static final LongOpenHashSet STAGED_CHUNKS = new LongOpenHashSet();
    private static final Long2ObjectOpenHashMap<IntOpenHashSet> STAGED_NON_EMPTY_SECTIONS = new Long2ObjectOpenHashMap<>();
    private static final ArrayDeque<SceneryNetwork.ChunkPayload> PENDING_CHUNKS = new ArrayDeque<>(1000);
    private static final Long2ObjectLinkedOpenHashMap<DeferredChunkEntry> DEFERRED_VANILLA_CHUNKS =
            new Long2ObjectLinkedOpenHashMap<>();

    private static @Nullable SceneryScrollMath.FrameContext currentFrame;
    private static float currentTunnelEnclosure;
    private static boolean replayingDeferred;

    private record DeferredChunkEntry(ClientLevel level, ClientboundLevelChunkWithLightPacket packet) {}

    private SceneryClientManager() {
    }

    public static void register() {
        sodium = ModList.get().isLoaded("sodium");
        SceneryNetwork.installClientHandlers(SceneryClientManager::onSession, SceneryClientManager::onChunk);
        NeoForge.EVENT_BUS.addListener(SceneryClientManager::onClientTickPost);
        NeoForge.EVENT_BUS.addListener(SceneryClientManager::onRenderFramePre);
        NeoForge.EVENT_BUS.addListener(SceneryClientManager::onComputeFogColor);
        NeoForge.EVENT_BUS.addListener(SceneryClientManager::onRenderFog);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> resetForDisconnectOrUnload());
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload e) -> {
            if (e.getLevel() instanceof ClientLevel unloaded) {
                onClientLevelUnload(unloaded);
            }
        });
    }

    static long generation() {
        return generationId;
    }

    public static boolean usesSodium() {
        return sodium;
    }

    public static int requiredRadius() {
        return requiredRadius;
    }

    public static int storageRadius() {
        return Math.max(MIN_CLIENT_CHUNK_STORAGE_RADIUS, requiredRadius);
    }

    static @Nullable IntOpenHashSet meshSections(int cx, int cz) {
        return MESHABLE.get(ChunkPos.asLong(cx, cz));
    }

    static boolean preparingPreview() {
        return standalonePreview && previewTick < 0;
    }

    static boolean departureColumn(double relativeX) {
        // The train moves towards -X. Warm the whole width so turning the camera is safe.
        // Four seconds of work ahead of the 144 m foreground, capped by the route window.
        double ahead = Math.min(SceneryScrollMath.VISIBLE_HALF_SPAN_METRES, 144 + previewSpeedKmh / 3.6 * 4);
        return relativeX >= -ahead && relativeX <= 96;
    }

    static void reportPreparation(int ready, int total) {
        if (!preparingPreview() || total == 0) return;
        preparationPercent = 100 * ready / total;
        if (ready == total) {
            Minecraft mc = Minecraft.getInstance();
            previewTick = mc.level.getGameTime();
            if (sodium) mc.levelRenderer.needsUpdate();
            mc.gui.setOverlayMessage(Component.literal("沿途景观已就绪"), false);
            AppleTrainMod.LOGGER.info("[Scenery] Preview {} ready ({} columns, {} chunks mounted, sodium={})",
                    generationId, total, STAGED_CHUNKS.size(), sodium);
        }
    }

    // Never let a standalone preview outrun a slow mesh worker. Discard the stalled
    // time rather than jumping forward later. Real trains always use synchronized mileage.
    static void limitPreviewAdvance(double nearestMissing) {
        previewAdvance = Math.max(0, nearestMissing - 136);
    }

    static void updateLoad(int queued, int uploading) {
        mountBudget = queued > 96 || uploading > 32 ? 4
                : queued > 48 || uploading > 16 ? 8 : MAX_MOUNTED_CHUNKS_PER_TICK;
    }

    public static boolean isScrollingActive() {
        return active && envelope != null && !STAGED_CHUNKS.isEmpty() && currentFrame != null;
    }

    public static boolean isViewCapacityPrimed() {
        Minecraft mc = Minecraft.getInstance();
        return primedLevel != null && mc != null && mc.level == primedLevel;
    }

    public static @Nullable SceneryScrollMath.FrameContext currentFrame() {
        return currentFrame;
    }

    public static float getTunnelEnclosure(float partialTick) {
        if (!isScrollingActive()) {
            return 0.0f;
        }
        return currentTunnelEnclosure;
    }

    /** True if {@code (chunkX, chunkZ)} is reserved by the active scenery staging bands. */
    public static boolean isProtectedStagingSlot(int chunkX, int chunkZ) {
        if (replayingDeferred || !active || envelope == null) {
            return false;
        }
        return SceneryScrollMath.isStagingBandChunk(chunkX, chunkZ, anchorChunkX, anchorChunkZ);
    }

    /** Stores a vanilla chunk packet displaced by an active staging slot (main render thread only). */
    public static void deferVanillaChunkPacket(@Nullable ClientLevel targetLevel, ClientboundLevelChunkWithLightPacket packet) {
        if (targetLevel == null) return;
        long key = ChunkPos.asLong(packet.getX(), packet.getZ());
        DEFERRED_VANILLA_CHUNKS.put(key, new DeferredChunkEntry(targetLevel, packet));
    }

    public static void removeDeferredVanillaChunk(int chunkX, int chunkZ) {
        DEFERRED_VANILLA_CHUNKS.remove(ChunkPos.asLong(chunkX, chunkZ));
    }

    private static void onSession(SceneryNetwork.SessionPayload payload) {
        if (!payload.active()) {
            stopActiveSessionAndRestoreVanilla();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }

        if (active && generationId != payload.generationId()) {
            PENDING_CHUNKS.clear();
            dropStagedChunksWithLightReset(level, mc);
        } else if (!active) {
            PENDING_CHUNKS.clear();
        }

        active = true;
        generationId = payload.generationId();
        seed = payload.seed();
        tunnelProbability = payload.tunnelProbability();
        anchorChunkX = payload.anchorChunkX();
        anchorChunkZ = payload.anchorChunkZ();
        envelope = payload.envelope();
        standalonePreview = payload.standalonePreview();
        previewSpeedKmh = payload.previewSpeedKmh();
        // Staging coordinates are local to the renderer. Other players entering a preview
        // may be hundreds of blocks from the command source.
        stageOffsetX = standalonePreview && mc.player != null ? mc.player.chunkPosition().x - anchorChunkX : 0;
        stageOffsetZ = standalonePreview && mc.player != null ? mc.player.chunkPosition().z - anchorChunkZ : 0;
        anchorChunkX += stageOffsetX;
        anchorChunkZ += stageOffsetZ;
        int reach = standalonePreview ? 0 : Math.ceilDiv(envelope.trainLength(), 32);
        requiredRadius = Math.clamp(20 + reach, MIN_SCENERY_RENDER_DISTANCE, 32);
        previewTick = -1;
        previewDistance = 0;
        previewAdvance = Double.POSITIVE_INFINITY;
        preparationPercent = 0;
        lastProgressTick = Long.MIN_VALUE;
        mountBudget = MAX_MOUNTED_CHUNKS_PER_TICK;
        currentFrame = null;
        currentTunnelEnclosure = 0;

        primeClientViewCapacityOnce(mc, level);
    }

    private static void onChunk(SceneryNetwork.ChunkPayload payload) {
        if (!active || payload.generationId() != generationId) {
            return;
        }
        PENDING_CHUNKS.addLast(payload);
    }

    private static void onClientTickPost(ClientTickEvent.Post event) {
        if (!active) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            PENDING_CHUNKS.clear();
            return;
        }

        if (preparingPreview()) {
            if (preparingPreview() && (lastProgressTick == Long.MIN_VALUE || level.getGameTime() - lastProgressTick >= 5)) {
                mc.gui.setOverlayMessage(Component.literal("正在准备出发区域  " + preparationPercent + "%"), false);
                lastProgressTick = level.getGameTime();
            }
        }
        if (PENDING_CHUNKS.isEmpty()) return;
        primeClientViewCapacityOnce(mc, level);
        // Wait 1 render frame if ViewArea / Sodium RenderSectionManager just scheduled a view-radius expansion
        if (waitingForViewAreaResize) {
            return;
        }

        LevelLightEngine lightEngine = level.getChunkSource().getLightEngine();
        int mountedCount = 0;

        int attempts = Math.min(PENDING_CHUNKS.size(), mountBudget);
        while (attempts-- > 0) {
            SceneryNetwork.ChunkPayload payload = PENDING_CHUNKS.pollFirst();
            if (payload == null || payload.generationId() != generationId) {
                continue;
            }
            if (mountSingleStagedChunk(mc, level, lightEngine, payload)) {
                LIGHT_BATCH[mountedCount++] = ChunkPos.asLong(payload.stageChunkX() + stageOffsetX,
                        payload.stageChunkZ() + stageOffsetZ);
            } else {
                // A cache recenter/resize must not permanently lose a one-shot server packet.
                PENDING_CHUNKS.addLast(payload);
            }
        }

        if (mountedCount > 0) {
            lightEngine.runLightUpdates();
            if (sodium) SodiumLight.ready(level, mountedCount);
        }
    }

    // Isolate optional classes. Sodium normally receives this bit from ClientPacketListener's
    // light packet handler, which the custom block-only payload deliberately bypasses.
    private static final class SodiumLight {
        static void ready(ClientLevel level, int count) {
            var tracker = ChunkTrackerHolder.get(level);
            for (int i = 0; i < count; i++) {
                long pos = LIGHT_BATCH[i];
                tracker.onChunkStatusAdded(ChunkPos.getX(pos), ChunkPos.getZ(pos), ChunkStatus.FLAG_HAS_LIGHT_DATA);
            }
        }

        static void remove(ClientLevel level, ChunkPos pos) {
            ChunkTrackerHolder.get(level).onChunkStatusRemoved(pos.x, pos.z, ChunkStatus.FLAG_HAS_LIGHT_DATA);
        }
    }

    private static boolean mountSingleStagedChunk(
            Minecraft mc,
            ClientLevel level,
            LevelLightEngine lightEngine,
            SceneryNetwork.ChunkPayload payload
    ) {
        int cx = payload.stageChunkX() + stageOffsetX;
        int cz = payload.stageChunkZ() + stageOffsetZ;
        long packedPos = ChunkPos.asLong(cx, cz);
        ChunkPos pos = new ChunkPos(cx, cz);

        // Slots are immutable for a generation. A duplicate must not reset lighting or
        // invalidate a neighborhood that has already been queued for compilation.
        if (STAGED_CHUNKS.contains(packedPos)) return true;

        ClientboundLevelChunkPacketData data = payload.chunkData();
        LevelChunk mounted = level.getChunkSource().replaceWithPacketData(
                cx,
                cz,
                data.getReadBuffer(),
                data.getHeightmaps(),
                data.getBlockEntitiesTagsConsumer(cx, cz)
        );
        if (mounted == null) {
            return false;
        }

        STAGED_CHUNKS.add(packedPos);
        IntOpenHashSet dirtySections = new IntOpenHashSet();

        IntOpenHashSet currentNonEmpty = new IntOpenHashSet();
        LevelChunkSection[] sections = mounted.getSections();
        for (int i = 0; i < sections.length; i++) {
            int secY = mounted.getSectionYFromSectionIndex(i);
            boolean onlyAir = sections[i].hasOnlyAir();
            lightEngine.updateSectionStatus(SectionPos.of(pos, secY), onlyAir);
            if (!onlyAir) {
                currentNonEmpty.add(secY);
                if (fullyOpaque(level, sections[i])) OPAQUE.add(SectionPos.asLong(cx, secY, cz));
                dirtySections.add(secY);
                if (secY - 1 >= level.getMinSection()) dirtySections.add(secY - 1);
                if (secY + 1 < level.getMaxSection()) dirtySections.add(secY + 1);
            }
        }
        STAGED_NON_EMPTY_SECTIONS.put(packedPos, currentNonEmpty);
        // Only this generation's packets count, even if the original world is loaded.
        for (int x = cx - 1; x <= cx + 1; x++) {
            for (int z = cz - 1; z <= cz + 1; z++) {
                long key = ChunkPos.asLong(x, z);
                if (MESHABLE.containsKey(key) || !hasNeighborhood(x, z)) continue;
                var nonEmpty = STAGED_NON_EMPTY_SECTIONS.get(key);
                var exposed = new IntOpenHashSet();
                for (var it = nonEmpty.iterator(); it.hasNext();) {
                    int y = it.nextInt();
                    if (!buried(level, x, y, z)) exposed.add(y);
                }
                MESHABLE.put(key, exposed);
            }
        }

        lightEngine.setLightEnabled(pos, true);
        lightEngine.propagateLightSources(pos);

        var it = dirtySections.iterator();
        while (it.hasNext()) {
            mc.levelRenderer.setSectionDirty(cx, it.nextInt(), cz);
        }
        return true;
    }

    private static boolean fullyOpaque(ClientLevel level, LevelChunkSection section) {
        // The palette may retain AIR with zero occurrences. Count actual states once on mount.
        boolean[] solid = {true};
        section.getStates().count((state, count) -> {
            if (count > 0 && !opaque(level, state)) solid[0] = false;
        });
        return solid[0];
    }

    private static boolean opaque(ClientLevel level, BlockState state) {
        return !state.hasBlockEntity() && !state.getBlock().hasDynamicShape()
                && state.isSolidRender(level, BlockPos.ZERO);
    }

    private static boolean buried(ClientLevel level, int x, int y, int z) {
        if (!OPAQUE.contains(SectionPos.asLong(x, y, z))
                || !OPAQUE.contains(SectionPos.asLong(x - 1, y, z))
                || !OPAQUE.contains(SectionPos.asLong(x + 1, y, z))
                || !OPAQUE.contains(SectionPos.asLong(x, y, z - 1))
                || !OPAQUE.contains(SectionPos.asLong(x, y, z + 1))) return false;

        // Terrain usually begins and ends part way through a section. Only the two
        // touching faces need to be solid to rule out a visible floor or ceiling.
        LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
        return chunk != null && capped(level, chunk, y - 1, 15) && capped(level, chunk, y + 1, 0);
    }

    private static boolean capped(ClientLevel level, LevelChunk chunk, int y, int localY) {
        if (y < level.getMinSection() || y >= level.getMaxSection()) return false;
        if (OPAQUE.contains(SectionPos.asLong(chunk.getPos().x, y, chunk.getPos().z))) return true;
        var section = chunk.getSection(chunk.getSectionIndexFromSectionY(y));
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                if (!opaque(level, section.getBlockState(x, localY, z))) return false;
            }
        }
        return true;
    }

    private static boolean hasNeighborhood(int cx, int cz) {
        for (int x = cx - 1; x <= cx + 1; x++) {
            for (int z = cz - 1; z <= cz + 1; z++) {
                if (!STAGED_CHUNKS.contains(ChunkPos.asLong(x, z))) return false;
            }
        }
        return true;
    }

    // Sodium can reuse its render lists across many frames with a stationary camera.
    // Supply departure sections first, then keep the rest available for the GPU offsets.
    public static void visitSodiumSections(LongConsumer visitor) {
        var frame = currentFrame;
        if (frame == null) return;
        for (int pass = 0; pass < (preparingPreview() ? 1 : 2); pass++) {
            for (var kind : ScenerySegmentKind.values()) {
                for (int i = 0; i < kind.activeChunksX(); i++) {
                    var shift = frame.column(kind, i);
                    int x = anchorChunkX + kind.stageActiveStartRelChunkX() + i;
                    double dx = x * 16 + 8 + shift.deltaX() - frame.cameraWorldX();
                    boolean near = shift.visible() && (preparingPreview() ? departureColumn(dx)
                            : dx >= -SceneryScrollMath.VISIBLE_HALF_SPAN_METRES && dx <= 96);
                    if (near != (pass == 0)) continue;
                    for (int dz = -ScenerySegmentKind.VISIBLE_HALF_Z; dz <= ScenerySegmentKind.VISIBLE_HALF_Z; dz++) {
                        int z = anchorChunkZ + kind.stageBandCenterRelChunkZ() + dz;
                        var sections = meshSections(x, z);
                        if (sections == null) continue;
                        for (var it = sections.iterator(); it.hasNext();) {
                            visitor.accept(SectionPos.asLong(x, it.nextInt(), z));
                        }
                    }
                }
            }
        }
    }

    // Use the backend's own readiness API. Sodium replaces Vanilla's ViewArea and dispatcher.
    private static SceneryScrollMath.FrameContext prepareSodiumFrame(Minecraft mc, SceneryScrollMath.FrameContext frame) {
        int ready = 0, total = 0;
        double ahead = Double.POSITIVE_INFINITY, behind = Double.POSITIVE_INFINITY;
        boolean warming = preparingPreview();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (ScenerySegmentKind kind : frame.columns().keySet()) {
            for (int i = 0; i < kind.activeChunksX(); i++) {
                var shift = frame.column(kind, i);
                int x = anchorChunkX + kind.stageActiveStartRelChunkX() + i;
                double dx = x * 16 + 8 + shift.deltaX() - frame.cameraWorldX();
                if (!shift.visible() || (warming && !departureColumn(dx))) continue;
                if (!warming && (dx <= -ahead || dx >= behind)) continue;
                for (int dz = -ScenerySegmentKind.VISIBLE_HALF_Z; dz <= ScenerySegmentKind.VISIBLE_HALF_Z; dz++) {
                    int z = anchorChunkZ + kind.stageBandCenterRelChunkZ() + dz;
                    total++;
                    var sections = meshSections(x, z);
                    boolean complete = sections != null;
                    if (sections != null) {
                        for (var it = sections.iterator(); it.hasNext();) {
                            if (!mc.levelRenderer.isSectionCompiled(pos.set(x * 16, it.nextInt() * 16, z * 16))) {
                                complete = false;
                                break;
                            }
                        }
                    }
                    if (complete) ready++;
                    else if (dx < 0) ahead = Math.min(ahead, -dx);
                    else behind = Math.min(behind, dx);
                }
            }
        }
        limitPreviewAdvance(Math.min(ahead, SceneryScrollMath.VISIBLE_HALF_SPAN_METRES));
        if (warming) reportPreparation(ready, total);
        return frame.withDrawLimits(ahead, behind);
    }

    private static void primeClientViewCapacityOnce(Minecraft mc, ClientLevel level) {
        if (mc.options == null) return;

        boolean newlyPrimed = primedLevel != level;
        int priorEffective = mc.options.getEffectiveRenderDistance();
        primedLevel = level;
        int newEffective = mc.options.getEffectiveRenderDistance();

        level.getChunkSource().updateViewRadius(Math.max(storageRadius(), newEffective));
        if (mc.player != null) {
            level.getChunkSource().updateViewCenter(
                    SectionPos.blockToSectionCoord(mc.player.getBlockX()),
                    SectionPos.blockToSectionCoord(mc.player.getBlockZ())
            );
        }

        if (newlyPrimed && newEffective > priorEffective) {
            // Schedule non-reentrant ViewArea / Sodium RenderSectionManager resize on the next render frame
            waitingForViewAreaResize = true;
            mc.levelRenderer.needsUpdate();
        }
    }

    private static void onRenderFramePre(RenderFrameEvent.Pre event) {
        if (waitingForViewAreaResize) {
            waitingForViewAreaResize = false;
        }
        if (!active || envelope == null || STAGED_CHUNKS.isEmpty()) {
            currentFrame = null;
            currentTunnelEnclosure = 0.0f;
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.gameRenderer == null) {
            currentFrame = null;
            currentTunnelEnclosure = 0.0f;
            return;
        }

        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        double headDistance;
        if (standalonePreview) {
            if (!preparingPreview()) {
                double now = level.getGameTime() + partialTick;
                // The integrated server can deliver several seconds of catch-up ticks
                // just after loading. Keep that from skipping the departure view.
                double advance = Math.clamp(now - previewTick, 0.0, 5.0) * previewSpeedKmh / 72.0;
                previewDistance += Math.min(advance, previewAdvance);
                previewTick = now;
            }
            headDistance = previewDistance;
        } else {
            TrainState train = ClientStateCache.getTrainState();
            headDistance = train != null ? train.landscapeDistance(partialTick) : 0.0;
        }

        double camX = mc.gameRenderer.getMainCamera().getPosition().x;
        boolean hideLegacyBands = false;
        var train = ClientStateCache.getTrainState();
        var game = ClientStateCache.getGameState();
        if (train != null && !train.modular() && game != null && game.getMapEffect() instanceof HarpyExpressTrainMapEffect) {
            hideLegacyBands = true;
        }

        currentFrame = SceneryScrollMath.FrameContext.build(
                seed,
                tunnelProbability,
                envelope,
                anchorChunkX,
                anchorChunkZ,
                headDistance,
                camX,
                hideLegacyBands
        );
        if (sodium) currentFrame = prepareSodiumFrame(mc, currentFrame);

        double camRouteMetres = headDistance - (camX - envelope.origin().getX());
        currentTunnelEnclosure = SceneryLoopGraph.tunnelEnclosureAt(seed, tunnelProbability, camRouteMetres);
    }

    private static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        if (!isScrollingActive() || currentTunnelEnclosure <= 0.001f) {
            return;
        }
        float dark = Mth.clamp(currentTunnelEnclosure, 0.0f, 1.0f);
        event.setRed(Mth.lerp(dark, event.getRed(), 0.025f));
        event.setGreen(Mth.lerp(dark, event.getGreen(), 0.025f));
        event.setBlue(Mth.lerp(dark, event.getBlue(), 0.032f));
    }

    private static void onRenderFog(ViewportEvent.RenderFog event) {
        if (!isScrollingActive() || currentTunnelEnclosure <= 0.05f) {
            return;
        }
        float dark = Mth.clamp(currentTunnelEnclosure, 0.0f, 1.0f);
        float targetFar = Mth.lerp(dark, event.getFarPlaneDistance(), 128.0f);
        if (targetFar < event.getFarPlaneDistance()) {
            event.setFarPlaneDistance(targetFar);
            event.setNearPlaneDistance(Mth.lerp(dark, event.getNearPlaneDistance(), 24.0f));
            event.setCanceled(true);
        }
    }

    private static void resetChunkLightState(ClientLevel level, LevelLightEngine lightEngine, ChunkPos pos) {
        lightEngine.setLightEnabled(pos, false);
        for (int i = lightEngine.getMinLightSection(); i < lightEngine.getMaxLightSection(); i++) {
            SectionPos sectionPos = SectionPos.of(pos, i);
            lightEngine.queueSectionData(LightLayer.BLOCK, sectionPos, null);
            lightEngine.queueSectionData(LightLayer.SKY, sectionPos, null);
        }
        for (int secY = level.getMinSection(); secY < level.getMaxSection(); secY++) {
            lightEngine.updateSectionStatus(SectionPos.of(pos, secY), true);
        }
    }

    private static void dropStagedChunksWithLightReset(@Nullable ClientLevel level, @Nullable Minecraft mc) {
        if (level != null && !STAGED_CHUNKS.isEmpty()) {
            LevelLightEngine lightEngine = level.getChunkSource().getLightEngine();
            for (long packed : STAGED_CHUNKS) {
                ChunkPos pos = new ChunkPos(packed);
                if (sodium) SodiumLight.remove(level, pos);
                level.getChunkSource().drop(pos);
                resetChunkLightState(level, lightEngine, pos);
                IntOpenHashSet nonEmpty = STAGED_NON_EMPTY_SECTIONS.get(packed);
                if (mc != null && mc.levelRenderer != null) {
                    if (nonEmpty != null && !nonEmpty.isEmpty()) {
                        var it = nonEmpty.iterator();
                        while (it.hasNext()) {
                            mc.levelRenderer.setSectionDirty(pos.x, it.nextInt(), pos.z);
                        }
                    } else {
                        for (int secY = level.getMinSection(); secY < level.getMaxSection(); secY++) {
                            mc.levelRenderer.setSectionDirty(pos.x, secY, pos.z);
                        }
                    }
                }
            }
            lightEngine.runLightUpdates();
        }
        OPAQUE.clear();
        MESHABLE.clear();
        STAGED_CHUNKS.clear();
        STAGED_NON_EMPTY_SECTIONS.clear();
    }

    private static void stopActiveSessionAndRestoreVanilla() {
        active = false;
        generationId = 0L;
        envelope = null;
        currentFrame = null;
        currentTunnelEnclosure = 0.0f;
        PENDING_CHUNKS.clear();

        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc != null ? mc.level : null;
        dropStagedChunksWithLightReset(level, mc);

        if (mc != null && mc.getConnection() != null && level != null && !DEFERRED_VANILLA_CHUNKS.isEmpty()) {
            replayingDeferred = true;
            try {
                for (DeferredChunkEntry entry : DEFERRED_VANILLA_CHUNKS.values()) {
                    if (entry.level() == level) {
                        mc.getConnection().handleLevelChunkWithLight(entry.packet());
                    }
                }
            } finally {
                replayingDeferred = false;
            }
        }
        DEFERRED_VANILLA_CHUNKS.clear();
    }

    private static void onClientLevelUnload(ClientLevel unloaded) {
        DEFERRED_VANILLA_CHUNKS.values().removeIf(entry -> entry.level() == unloaded);
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.level == unloaded) {
            resetSessionStateWithoutReplay();
            if (primedLevel == unloaded) {
                primedLevel = null;
            }
        }
    }

    private static void resetSessionStateWithoutReplay() {
        active = false;
        generationId = 0L;
        envelope = null;
        currentFrame = null;
        currentTunnelEnclosure = 0.0f;
        waitingForViewAreaResize = false;
        PENDING_CHUNKS.clear();
        OPAQUE.clear();
        MESHABLE.clear();
        STAGED_CHUNKS.clear();
        STAGED_NON_EMPTY_SECTIONS.clear();
        DEFERRED_VANILLA_CHUNKS.clear();
    }

    private static void resetForDisconnectOrUnload() {
        resetSessionStateWithoutReplay();
        primedLevel = null;
    }

    public static void clear() {
        resetForDisconnectOrUnload();
    }
}
