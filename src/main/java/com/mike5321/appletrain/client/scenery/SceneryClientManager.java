package com.mike5321.appletrain.client.scenery;

import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.game.mapeffect.HarpyExpressTrainMapEffect;
import com.mike5321.appletrain.scenery.SceneryLoopGraph;
import com.mike5321.appletrain.scenery.SceneryNetwork;
import com.mike5321.appletrain.scenery.SceneryScrollMath;
import com.mike5321.appletrain.scenery.TrainEnvelope;
import com.mike5321.appletrain.state.world.TrainState;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;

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
    private static long startGameTick;

    private static @Nullable ClientLevel primedLevel;
    private static boolean waitingForViewAreaResize;

    private static final LongOpenHashSet STAGED_CHUNKS = new LongOpenHashSet();
    private static final Long2ObjectOpenHashMap<IntOpenHashSet> STAGED_NON_EMPTY_SECTIONS = new Long2ObjectOpenHashMap<>();
    private static final ArrayDeque<SceneryNetwork.ChunkPayload> PENDING_CHUNKS = new ArrayDeque<>(900);
    private static final Long2ObjectLinkedOpenHashMap<DeferredChunkEntry> DEFERRED_VANILLA_CHUNKS =
            new Long2ObjectLinkedOpenHashMap<>();

    private static @Nullable SceneryScrollMath.FrameContext currentFrame;
    private static float currentTunnelEnclosure;
    private static boolean replayingDeferred;

    private record DeferredChunkEntry(ClientLevel level, ClientboundLevelChunkWithLightPacket packet) {}

    private SceneryClientManager() {
    }

    public static void register() {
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
        startGameTick = payload.startGameTick();

        primeClientViewCapacityOnce(mc, level);
    }

    private static void onChunk(SceneryNetwork.ChunkPayload payload) {
        if (!active || payload.generationId() != generationId) {
            return;
        }
        PENDING_CHUNKS.addLast(payload);
    }

    private static void onClientTickPost(ClientTickEvent.Post event) {
        if (!active || PENDING_CHUNKS.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            PENDING_CHUNKS.clear();
            return;
        }

        primeClientViewCapacityOnce(mc, level);
        // Wait 1 render frame if ViewArea / Sodium RenderSectionManager just scheduled a view-radius expansion
        if (waitingForViewAreaResize) {
            return;
        }

        LevelLightEngine lightEngine = level.getChunkSource().getLightEngine();
        int mountedCount = 0;

        while (!PENDING_CHUNKS.isEmpty() && mountedCount < MAX_MOUNTED_CHUNKS_PER_TICK) {
            SceneryNetwork.ChunkPayload payload = PENDING_CHUNKS.pollFirst();
            if (payload == null || payload.generationId() != generationId) {
                continue;
            }
            if (mountSingleStagedChunk(mc, level, lightEngine, payload)) {
                mountedCount++;
            }
        }

        if (mountedCount > 0) {
            lightEngine.runLightUpdates();
        }
    }

    private static boolean mountSingleStagedChunk(
            Minecraft mc,
            ClientLevel level,
            LevelLightEngine lightEngine,
            SceneryNetwork.ChunkPayload payload
    ) {
        int cx = payload.stageChunkX();
        int cz = payload.stageChunkZ();
        long packedPos = ChunkPos.asLong(cx, cz);
        ChunkPos pos = new ChunkPos(cx, cz);

        // If replacing a slot directly, clear its previous light nibble arrays first so 2nd+ gen re-lights cleanly
        IntOpenHashSet previousSections = STAGED_NON_EMPTY_SECTIONS.remove(packedPos);
        if (STAGED_CHUNKS.contains(packedPos)) {
            resetChunkLightState(level, lightEngine, pos);
        }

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
        if (previousSections != null) {
            dirtySections.addAll(previousSections);
        }

        IntOpenHashSet currentNonEmpty = new IntOpenHashSet();
        LevelChunkSection[] sections = mounted.getSections();
        for (int i = 0; i < sections.length; i++) {
            int secY = mounted.getSectionYFromSectionIndex(i);
            boolean onlyAir = sections[i].hasOnlyAir();
            lightEngine.updateSectionStatus(SectionPos.of(pos, secY), onlyAir);
            if (!onlyAir) {
                currentNonEmpty.add(secY);
                dirtySections.add(secY);
                if (secY - 1 >= level.getMinSection()) dirtySections.add(secY - 1);
                if (secY + 1 < level.getMaxSection()) dirtySections.add(secY + 1);
            }
        }
        STAGED_NON_EMPTY_SECTIONS.put(packedPos, currentNonEmpty);

        lightEngine.setLightEnabled(pos, true);
        lightEngine.propagateLightSources(pos);

        var it = dirtySections.iterator();
        while (it.hasNext()) {
            mc.levelRenderer.setSectionDirty(cx, it.nextInt(), cz);
        }
        return true;
    }

    private static void primeClientViewCapacityOnce(Minecraft mc, ClientLevel level) {
        if (mc.options == null) return;

        boolean newlyPrimed = primedLevel != level;
        int priorEffective = mc.options.getEffectiveRenderDistance();
        primedLevel = level;
        int newEffective = mc.options.getEffectiveRenderDistance();

        level.getChunkSource().updateViewRadius(Math.max(MIN_CLIENT_CHUNK_STORAGE_RADIUS, newEffective));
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
            double elapsedTicks = Math.max(0.0, (level.getGameTime() - startGameTick) + partialTick);
            headDistance = (elapsedTicks * previewSpeedKmh) / 72.0;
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

        double camRouteMetres = headDistance - (camX - envelope.origin().getX());
        float nextEnclosure = SceneryLoopGraph.tunnelEnclosureAt(seed, tunnelProbability, camRouteMetres);
        if (Math.abs(nextEnclosure - currentTunnelEnclosure) > 0.002f) {
            currentTunnelEnclosure = nextEnclosure;
        }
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
