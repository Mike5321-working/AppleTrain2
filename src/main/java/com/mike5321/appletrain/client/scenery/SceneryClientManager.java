package com.mike5321.appletrain.client.scenery;

import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.game.mapeffect.HarpyExpressTrainMapEffect;
import com.mike5321.appletrain.scenery.SceneryLoopGraph;
import com.mike5321.appletrain.scenery.SceneryNetwork;
import com.mike5321.appletrain.scenery.SceneryScrollMath;
import com.mike5321.appletrain.scenery.TrainEnvelope;
import com.mike5321.appletrain.state.world.TrainState;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Client-side real-chunk staging manager, per-frame chunk-offset context builder, and smooth
 * tunnel sky/fog/skylight darkening controller.
 */
public final class SceneryClientManager {
    private static final int MIN_SCENERY_RENDER_DISTANCE = 26;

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

    private static final LongOpenHashSet STAGED_CHUNKS = new LongOpenHashSet();
    private static final Long2ObjectLinkedOpenHashMap<ClientboundLevelChunkWithLightPacket> DEFERRED_VANILLA_CHUNKS =
            new Long2ObjectLinkedOpenHashMap<>();

    private static @Nullable Integer savedRenderDistance;
    private static @Nullable SceneryScrollMath.FrameContext currentFrame;
    private static float currentTunnelEnclosure;
    private static boolean replayingDeferred;

    private SceneryClientManager() {
    }

    public static void register() {
        SceneryNetwork.installClientHandlers(SceneryClientManager::onSession, SceneryClientManager::onChunk);
        NeoForge.EVENT_BUS.addListener(SceneryClientManager::onRenderFramePre);
        NeoForge.EVENT_BUS.addListener(SceneryClientManager::onComputeFogColor);
        NeoForge.EVENT_BUS.addListener(SceneryClientManager::onRenderFog);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> clear());
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload e) -> {
            if (e.getLevel().isClientSide()) clear();
        });
    }

    public static boolean isScrollingActive() {
        return active && envelope != null && !STAGED_CHUNKS.isEmpty() && currentFrame != null;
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

    /** Stores a vanilla chunk packet displaced by an active staging slot so it can be restored cleanly on exit. */
    public static void deferVanillaChunkPacket(ClientboundLevelChunkWithLightPacket packet) {
        long key = ChunkPos.asLong(packet.getX(), packet.getZ());
        DEFERRED_VANILLA_CHUNKS.put(key, packet);
    }

    public static void removeDeferredVanillaChunk(int chunkX, int chunkZ) {
        DEFERRED_VANILLA_CHUNKS.remove(ChunkPos.asLong(chunkX, chunkZ));
    }

    private static void onSession(SceneryNetwork.SessionPayload payload) {
        if (!payload.active()) {
            clear();
            return;
        }
        if (active && generationId != payload.generationId()) {
            dropStagedChunksOnly();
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

        ensureClientChunkCapacity();
    }

    private static void onChunk(SceneryNetwork.ChunkPayload payload) {
        if (!active || payload.generationId() != generationId) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }

        ensureClientChunkCapacity();
        int cx = payload.stageChunkX();
        int cz = payload.stageChunkZ();
        ClientboundLevelChunkPacketData data = payload.chunkData();

        LevelChunk mounted = level.getChunkSource().replaceWithPacketData(
                cx,
                cz,
                data.getReadBuffer(),
                data.getHeightmaps(),
                data.getBlockEntitiesTagsConsumer(cx, cz)
        );
        if (mounted == null) {
            return;
        }

        STAGED_CHUNKS.add(ChunkPos.asLong(cx, cz));

        // Prime local client LevelLightEngine across all sections so staged chunks render with full sky + block light!
        LevelLightEngine lightEngine = level.getChunkSource().getLightEngine();
        ChunkPos pos = mounted.getPos();
        LevelChunkSection[] sections = mounted.getSections();
        for (int i = 0; i < sections.length; i++) {
            int secY = mounted.getSectionYFromSectionIndex(i);
            lightEngine.updateSectionStatus(SectionPos.of(pos, secY), sections[i].hasOnlyAir());
        }
        lightEngine.setLightEnabled(pos, true);
        lightEngine.propagateLightSources(pos);
        lightEngine.runLightUpdates();

        for (int secY = level.getMinSection(); secY < level.getMaxSection(); secY++) {
            mc.levelRenderer.setSectionDirty(cx, secY, cz);
        }
    }

    private static void ensureClientChunkCapacity() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.options == null) return;

        int currentOpt = mc.options.renderDistance().get();
        if (currentOpt < MIN_SCENERY_RENDER_DISTANCE) {
            if (savedRenderDistance == null) {
                savedRenderDistance = currentOpt;
            }
            mc.options.renderDistance().set(MIN_SCENERY_RENDER_DISTANCE);
            mc.levelRenderer.allChanged();
        }
        level.getChunkSource().updateViewRadius(Math.max(28, mc.options.renderDistance().get()));
        if (mc.player != null) {
            level.getChunkSource().updateViewCenter(
                    SectionPos.blockToSectionCoord(mc.player.getBlockX()),
                    SectionPos.blockToSectionCoord(mc.player.getBlockZ())
            );
        }
    }

    private static void onRenderFramePre(RenderFrameEvent.Pre event) {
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
        // Gently pull far fog plane inward inside deep tunnels so distant horizon never bleeds past the bore
        float dark = Mth.clamp(currentTunnelEnclosure, 0.0f, 1.0f);
        float targetFar = Mth.lerp(dark, event.getFarPlaneDistance(), 128.0f);
        if (targetFar < event.getFarPlaneDistance()) {
            event.setFarPlaneDistance(targetFar);
            event.setNearPlaneDistance(Mth.lerp(dark, event.getNearPlaneDistance(), 24.0f));
            event.setCanceled(true);
        }
    }

    private static void dropStagedChunksOnly() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc != null ? mc.level : null;
        if (level != null && !STAGED_CHUNKS.isEmpty()) {
            for (long packed : STAGED_CHUNKS) {
                ChunkPos pos = new ChunkPos(packed);
                level.getChunkSource().drop(pos);
                for (int secY = level.getMinSection(); secY < level.getMaxSection(); secY++) {
                    mc.levelRenderer.setSectionDirty(pos.x, secY, pos.z);
                }
            }
        }
        STAGED_CHUNKS.clear();
    }

    public static void clear() {
        active = false;
        generationId = 0L;
        envelope = null;
        currentFrame = null;
        currentTunnelEnclosure = 0.0f;

        dropStagedChunksOnly();

        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getConnection() != null && mc.level != null && !DEFERRED_VANILLA_CHUNKS.isEmpty()) {
            replayingDeferred = true;
            try {
                for (ClientboundLevelChunkWithLightPacket packet : DEFERRED_VANILLA_CHUNKS.values()) {
                    mc.getConnection().handleLevelChunkWithLight(packet);
                }
            } finally {
                replayingDeferred = false;
            }
        }
        DEFERRED_VANILLA_CHUNKS.clear();

        if (savedRenderDistance != null && mc != null && mc.options != null) {
            mc.options.renderDistance().set(savedRenderDistance);
            savedRenderDistance = null;
            if (mc.levelRenderer != null) {
                mc.levelRenderer.allChanged();
            }
        }
    }
}
