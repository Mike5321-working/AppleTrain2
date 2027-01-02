package com.mike5321.appletrain.scenery;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.config.ServerConfig;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.train.Journey;
import com.mike5321.appletrain.train.TrainData;
import com.mike5321.appletrain.train.TrainPlan;
import com.mike5321.appletrain.train.TrainRun;
import com.mike5321.appletrain.train.TrainService;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Server-side coordinator that owns {@code ServerLevel(appletrain:scenery)}, incrementally
 * pre-generates the 7 interconnected real-chunk segments ({@code A, B, C, D, T_IN, T_MID, T_OUT})
 * across time-budgeted server ticks, lights them cleanly across consecutive
 * regenerations, and streams them into passengers' client staging bands.
 */
public final class SceneryWorldService {
    public static final ResourceKey<Level> SCENERY_DIMENSION =
            ResourceKey.create(Registries.DIMENSION, AppleTrainMod.id("scenery"));

    private static final String VISIT_RETURN_TAG = "appletrain:scenery_visit_return";
    private static final int CHUNKS_PER_TICK_PER_PLAYER = 16;
    private static final int SEGMENT_STRIDE_CHUNKS_X = 16;

    /** Priority generation & streaming order so A, D, and B around departure mileage 0 are ready first! */
    public static final List<ScenerySegmentKind> GENERATION_ORDER = List.of(
            ScenerySegmentKind.A,
            ScenerySegmentKind.D,
            ScenerySegmentKind.B,
            ScenerySegmentKind.TUNNEL_ENTER,
            ScenerySegmentKind.TUNNEL_BODY,
            ScenerySegmentKind.TUNNEL_EXIT,
            ScenerySegmentKind.C
    );

    private static final Map<ResourceKey<Level>, LevelSession> SESSIONS = new HashMap<>();
    private static long nextGenerationCounter = 1L;
    private static long lastGeneratedSeed = Long.MIN_VALUE;
    private static long cachedScenerySeed = Long.MIN_VALUE;
    private static @Nullable TrainEnvelope cachedSceneryEnvelope = null;
    private static @Nullable SeamlessTerrainField cachedSceneryField = null;
    private static boolean cachedSceneryComplete = false;

    private SceneryWorldService() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(SceneryWorldService::onLevelTick);
        NeoForge.EVENT_BUS.addListener(SceneryWorldService::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(SceneryWorldService::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(SceneryWorldService::onPlayerChangedDimension);
        NeoForge.EVENT_BUS.addListener(SceneryWorldService::onServerStopped);
    }

    /** Canonical start X chunk in {@code appletrain:scenery} for {@code segment} (including West halo). */
    public static int sceneryRegionStartChunkX(ScenerySegmentKind segment) {
        return segment.ordinal() * SEGMENT_STRIDE_CHUNKS_X;
    }

    public static @Nullable ServerLevel sceneryLevel(MinecraftServer server) {
        return server.getLevel(SCENERY_DIMENSION);
    }

    /** Generates a fresh non-zero random scenery seed guaranteed to differ from the previous run. */
    public static long nextRandomSeed(ServerLevel level) {
        long s = mixSeed(level.random.nextLong() ^ System.nanoTime() ^ (nextGenerationCounter * 0x9E3779B97F4A7C15L));
        while (s == 0L || s == lastGeneratedSeed || s == cachedScenerySeed) {
            s = mixSeed(s + 0x9E3779B97F4A7C15L);
        }
        return s;
    }

    private static long mixSeed(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** Active session seed for diagnostics and tests (0 if no session is active). */
    public static long activeSeed(ServerLevel railwayLevel) {
        LevelSession session = SESSIONS.get(railwayLevel.dimension());
        return session != null ? session.seed : 0L;
    }

    /** Begins pre-generating fresh real chunks for a modular {@link TrainPlan} before dispatch finishes. */
    public static void beginForModularPlan(ServerLevel railwayLevel, TrainData data, TrainPlan plan, long rawSeed) {
        if (railwayLevel.dimension() != Level.OVERWORLD) return;
        boolean dual = ServerConfig.isSceneryDualTrackPassing();
        TrainEnvelope envelope = TrainEnvelope.fromPlan(data, plan, dual);
        long candidate = rawSeed != 0L ? rawSeed : nextRandomSeed(railwayLevel);
        long resolvedSeed = ServerConfig.resolveScenerySeed(candidate);
        float tunnelProb = ServerConfig.getSceneryTunnelProbability();
        startSession(railwayLevel, resolvedSeed, tunnelProb, envelope, false, 0, true);
    }

    /** Begins or updates real-chunk scenery for an assembled {@link TrainRun} preserving its pre-generation seed. */
    public static void beginForModularRun(ServerLevel railwayLevel, TrainRun run, long preferredRawSeed) {
        if (railwayLevel.dimension() != Level.OVERWORLD) return;
        boolean dual = ServerConfig.isSceneryDualTrackPassing();
        TrainEnvelope envelope = TrainEnvelope.fromCars(run.cars().isEmpty()
                ? BlockPos.ZERO : run.view(railwayLevel).origin(), run.cars(), dual, run.sceneryBounds());
        long fallbackSeed = run.view(railwayLevel).run().getMostSignificantBits()
                ^ run.view(railwayLevel).run().getLeastSignificantBits();
        long resolvedSeed = ServerConfig.resolveScenerySeed(preferredRawSeed != 0L ? preferredRawSeed : fallbackSeed);
        float tunnelProb = ServerConfig.getSceneryTunnelProbability();
        boolean startingGame = run.mode() == Journey.Mode.GAME && run.phase() == Journey.Phase.PREPARING;
        startSession(railwayLevel, resolvedSeed, tunnelProb, envelope, false, 0, startingGame);
    }

    /** Recovery overload when reconstructing a scenery session after a server reload. */
    public static void beginForModularRun(ServerLevel railwayLevel, TrainRun run) {
        LevelSession existing = SESSIONS.get(railwayLevel.dimension());
        long fallbackSeed = existing != null && !existing.standalonePreview
                ? existing.seed
                : (run.view(railwayLevel).run().getMostSignificantBits()
                        ^ run.view(railwayLevel).run().getLeastSignificantBits());
        beginForModularRun(railwayLevel, run, fallbackSeed);
    }

    /** Use actual scenery subscriptions so even distant observers get the moving odometer. */
    public static boolean isWatchingTrain(ServerPlayer player) {
        LevelSession session = SESSIONS.get(player.serverLevel().dimension());
        return session != null && !session.standalonePreview && session.streamers.containsKey(player.getUUID());
    }

    /** True once all 7 segments of the active session on {@code railwayLevel} have finished generating in {@code appletrain:scenery}. */
    public static boolean isGenerationComplete(ServerLevel railwayLevel) {
        LevelSession session = SESSIONS.get(railwayLevel.dimension());
        return session == null || session.isComplete();
    }

    /** Advances 1 tick-slice of pre-generation if still in progress; returns true when all 7 segments are ready. */
    public static boolean tickGeneration(ServerLevel railwayLevel) {
        LevelSession session = SESSIONS.get(railwayLevel.dimension());
        if (session == null) return true;
        session.stepGeneration(railwayLevel);
        return session.isComplete();
    }

    /** Synchronously generates all 7 segments immediately into {@code appletrain:scenery}. */
    public static void generateAllImmediately(
            MinecraftServer server,
            long seed,
            TrainEnvelope envelope
    ) {
        ServerLevel scenery = Objects.requireNonNull(sceneryLevel(server), "Missing appletrain:scenery dimension");
        SeamlessTerrainField field = generateAllIntoLevel(scenery, 0, seed, envelope);
        lastGeneratedSeed = seed;
        cachedScenerySeed = seed;
        cachedSceneryEnvelope = envelope;
        cachedSceneryField = field;
        cachedSceneryComplete = true;
    }

    /** Generates all 7 segments into {@code targetLevel} starting at {@code baseChunkX} (used by both live scenery & GameTests). */
    public static SeamlessTerrainField generateAllIntoLevel(
            ServerLevel targetLevel,
            int baseChunkX,
            long seed,
            TrainEnvelope envelope
    ) {
        SeamlessTerrainField field = new SeamlessTerrainField(seed, envelope);
        SceneryTerrainBuilder terrainBuilder = new SceneryTerrainBuilder(field);
        SceneryBuildingPlacer buildingPlacer = new SceneryBuildingPlacer(targetLevel);
        for (ScenerySegmentKind seg : GENERATION_ORDER) {
            generateSingleSegmentAt(targetLevel, baseChunkX + sceneryRegionStartChunkX(seg), field, terrainBuilder, buildingPlacer, seg);
        }
        return field;
    }

    public static void stopSession(ServerLevel railwayLevel) {
        LevelSession removed = SESSIONS.remove(railwayLevel.dimension());
        if (removed != null) {
            for (ServerPlayer player : railwayLevel.players()) {
                removed.stopStreaming(player);
            }
        }
        cachedSceneryComplete = false;
    }

    /** Test hook exercising the exact production session lifecycle when GameTestServer omits appletrain:scenery. */
    public static void beginForTesting(
            ServerLevel railwayLevel,
            ServerLevel targetScenery,
            TrainEnvelope envelope,
            long rawSeed,
            boolean forceRegenerate
    ) {
        long candidate = rawSeed != 0L ? rawSeed : nextRandomSeed(railwayLevel);
        long resolvedSeed = ServerConfig.resolveScenerySeed(candidate);
        startSession(railwayLevel, targetScenery, resolvedSeed, ServerConfig.getSceneryTunnelProbability(),
                envelope, false, 0, forceRegenerate);
    }

    /** Test hook simulating a completed cached generation for reuse/invalidation verification. */
    public static void markCachedForTesting(long seed, TrainEnvelope envelope, SeamlessTerrainField field) {
        lastGeneratedSeed = seed;
        cachedScenerySeed = seed;
        cachedSceneryEnvelope = envelope;
        cachedSceneryField = field;
        cachedSceneryComplete = true;
    }

    private static void startSession(
            ServerLevel railwayLevel,
            long seed,
            float tunnelProb,
            TrainEnvelope envelope,
            boolean standalonePreview,
            int previewSpeedKmh,
            boolean forceRegenerate
    ) {
        ServerLevel scenery = sceneryLevel(railwayLevel.getServer());
        if (scenery == null) {
            AppleTrainMod.LOGGER.debug("Dimension appletrain:scenery is unavailable; skipping scenery generation.");
            return;
        }
        startSession(railwayLevel, scenery, seed, tunnelProb, envelope, standalonePreview, previewSpeedKmh, forceRegenerate);
    }

    private static void startSession(
            ServerLevel railwayLevel,
            ServerLevel scenery,
            long seed,
            float tunnelProb,
            TrainEnvelope envelope,
            boolean standalonePreview,
            int previewSpeedKmh,
            boolean forceRegenerate
    ) {
        if (!envelope.fitsTunnel()) tunnelProb = 0;
        LevelSession existing = SESSIONS.get(railwayLevel.dimension());
        if (!forceRegenerate
                && existing != null
                && existing.seed == seed
                && Float.compare(existing.tunnelProbability, tunnelProb) == 0
                && existing.standalonePreview == standalonePreview
                && existing.previewSpeedKmh == previewSpeedKmh) {
            if (existing.envelope.equals(envelope)) {
                return;
            }
            // If clearance geometry matches (e.g. fromPlan -> fromCars), keep in-progress generation!
            if (envelopeSameSceneryGeometry(existing.envelope, envelope) && existing.sameAnchor(envelope)) {
                existing.envelope = envelope;
                existing.resendEnvelope = true;
                return;
            }
        }

        // Only reuse already-generated chunks on non-forced recovery of the exact same seed & geometry.
        // Every new match/dispatch/preview passes forceRegenerate=true to recreate terrain from scratch.
        boolean reuseChunks = !forceRegenerate
                && cachedSceneryComplete
                && cachedScenerySeed == seed
                && envelopeSameSceneryGeometry(cachedSceneryEnvelope, envelope);

        long genId = nextGenerationCounter++;
        lastGeneratedSeed = seed;
        LevelSession session = new LevelSession(
                genId,
                seed,
                tunnelProb,
                envelope,
                standalonePreview,
                previewSpeedKmh,
                railwayLevel.getGameTime(),
                scenery,
                reuseChunks
        );
        // Retire the old footprint even for direct preview -> preview transitions.
        // The new generation can have a different anchor or fewer segments.
        if (existing != null) stopSession(railwayLevel);
        SESSIONS.put(railwayLevel.dimension(), session);
    }

    private static boolean envelopeSameSceneryGeometry(@Nullable TrainEnvelope a, TrainEnvelope b) {
        if (a == null) return false;
        return a.minTrainRelZ() == b.minTrainRelZ()
                && a.maxTrainRelZ() == b.maxTrainRelZ()
                && a.trainHeight() == b.trainHeight()
                && a.dualTrack() == b.dualTrack()
                && a.parallelTrackRelZ() == b.parallelTrackRelZ()
                && a.minCorridorRelZ() == b.minCorridorRelZ()
                && a.maxCorridorRelZ() == b.maxCorridorRelZ()
                && a.clearanceHeight() == b.clearanceHeight();
    }

    private static void generateSingleSegmentAt(
            ServerLevel scenery,
            int startChunkX,
            SeamlessTerrainField field,
            SceneryTerrainBuilder terrainBuilder,
            SceneryBuildingPlacer buildingPlacer,
            ScenerySegmentKind seg
    ) {
        RailwayProfile profile = RailwayProfile.sample(field, seg);
        terrainBuilder.buildSegmentTerrain(scenery, seg, startChunkX, profile);
        List<SceneryTerrainBuilder.PlacedSiteMask> buildingMasks =
                buildingPlacer.placeSegmentBuildings(scenery, field, seg, startChunkX, profile);
        terrainBuilder.populateVegetation(scenery, seg, startChunkX, profile, buildingMasks);

        primeHeightmapsAndLighting(scenery, startChunkX, seg.totalGeneratedChunksX());
    }

    static void primeHeightmapsAndLighting(ServerLevel scenery, int startChunkX, int countChunksX) {
        ThreadedLevelLightEngine lightEngine = scenery.getChunkSource().getLightEngine();
        for (int dx = 0; dx < countChunksX; dx++) {
            int cx = startChunkX + dx;
            for (int cz = -ScenerySegmentKind.HALF_CHUNKS_Z; cz <= ScenerySegmentKind.HALF_CHUNKS_Z; cz++) {
                LevelChunk chunk = scenery.getChunk(cx, cz);
                primeChunk(lightEngine, chunk);
            }
        }
        lightEngine.tryScheduleUpdate();
    }

    static void primeChunk(ThreadedLevelLightEngine lightEngine, LevelChunk chunk) {
        var heightmapTypes = EnumSet.of(
                Heightmap.Types.MOTION_BLOCKING,
                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                Heightmap.Types.OCEAN_FLOOR,
                Heightmap.Types.WORLD_SURFACE
        );
        Heightmap.primeHeightmaps(chunk, heightmapTypes);
        ChunkPos pos = chunk.getPos();
        LevelChunkSection[] sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            int secY = chunk.getSectionYFromSectionIndex(i);
            lightEngine.updateSectionStatus(SectionPos.of(pos, secY), sections[i].hasOnlyAir());
        }
        lightEngine.setLightEnabled(pos, true);
        lightEngine.propagateLightSources(pos);
    }

    private static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) {
            return;
        }
        LevelSession session = SESSIONS.get(level.dimension());
        if (session == null) {
            TrainRun activeRun = TrainService.active(level);
            if (activeRun != null && activeRun.phase() != Journey.Phase.RECYCLING
                    && activeRun.phase() != Journey.Phase.RECOVERY) {
                beginForModularRun(level, activeRun);
                session = SESSIONS.get(level.dimension());
            }
            if (session == null) return;
        }

        if (!session.standalonePreview) {
            boolean modularBusy = TrainService.active(level) != null || TrainService.occupied(level);
            boolean gameBusy = level.getData(ModAttachments.GAME_STATE).isRunning()
                    || level.getData(ModAttachments.GAME_STATE).getGameStatus() != com.mike5321.appletrain.state.world.GameState.GameStatus.INACTIVE;
            if (!modularBusy && !gameBusy) {
                stopSession(level);
                return;
            }
        }

        // During assembly TrainService owns generation, including rollback on failure.
        if (!TrainService.get(level).preparingGame()) session.stepGeneration(level);
        session.streamToPlayers(level);
    }

    private static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            SESSIONS.values().forEach(s -> s.streamers.remove(player.getUUID()));
        }
    }

    private static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            LevelSession from = SESSIONS.get(event.getFrom());
            if (from != null) {
                from.streamers.remove(player.getUUID());
            }
        }
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        SESSIONS.clear();
        lastGeneratedSeed = Long.MIN_VALUE;
        cachedSceneryComplete = false;
        cachedSceneryEnvelope = null;
        cachedSceneryField = null;
        cachedScenerySeed = Long.MIN_VALUE;
    }

    // --- Debug Preview, Physical Dimension Visit & Live Configuration Commands ---

    private static void onRegisterCommands(RegisterCommandsEvent event) {
        var root = Commands.literal("appletrain:scenery")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("preview")
                        .executes(c -> cmdPreview(c.getSource(), 0L, ServerConfig.getSceneryTunnelProbability(), 130))
                        .then(Commands.argument("seed", LongArgumentType.longArg())
                                .executes(c -> cmdPreview(c.getSource(),
                                        LongArgumentType.getLong(c, "seed"),
                                        ServerConfig.getSceneryTunnelProbability(), 130))
                                .then(Commands.argument("tunnelProb", FloatArgumentType.floatArg(0.0f, 1.0f))
                                        .executes(c -> cmdPreview(c.getSource(),
                                                LongArgumentType.getLong(c, "seed"),
                                                FloatArgumentType.getFloat(c, "tunnelProb"), 130))
                                        .then(Commands.argument("speedKmh", IntegerArgumentType.integer(0, 300))
                                                .executes(c -> cmdPreview(c.getSource(),
                                                        LongArgumentType.getLong(c, "seed"),
                                                        FloatArgumentType.getFloat(c, "tunnelProb"),
                                                        IntegerArgumentType.getInteger(c, "speedKmh")))))))
                .then(Commands.literal("stop")
                        .executes(c -> cmdStopPreview(c.getSource())))
                .then(Commands.literal("visit")
                        .executes(c -> cmdVisitDimension(c.getSource(), "glacier"))
                        .then(Commands.literal("glacier").executes(c -> cmdVisitDimension(c.getSource(), "glacier")))
                        .then(Commands.literal("rift").executes(c -> cmdVisitDimension(c.getSource(), "rift")))
                        .then(Commands.literal("tunnel").executes(c -> cmdVisitDimension(c.getSource(), "tunnel")))
                        .then(Commands.literal("snowfield").executes(c -> cmdVisitDimension(c.getSource(), "snowfield")))
                        .then(Commands.literal("lake").executes(c -> cmdVisitDimension(c.getSource(), "lake"))))
                .then(Commands.literal("leave")
                        .executes(c -> cmdLeaveDimension(c.getSource())))
                .then(Commands.literal("config")
                        .then(Commands.literal("seed")
                                .then(Commands.literal("random").executes(c -> {
                                    ServerConfig.setSceneryFixedSeed(0L);
                                    c.getSource().sendSuccess(() -> Component.literal("已恢复每次开局/发车自动随机生成全新地形种子"), true);
                                    return 1;
                                }))
                                .then(Commands.argument("seed", LongArgumentType.longArg()).executes(c -> {
                                    long s = LongArgumentType.getLong(c, "seed");
                                    ServerConfig.setSceneryFixedSeed(s);
                                    c.getSource().sendSuccess(() -> Component.literal("已固定地形生成种子为 " + s), true);
                                    return 1;
                                })))
                        .then(Commands.literal("tunnel")
                                .then(Commands.argument("probability", FloatArgumentType.floatArg(0.0f, 1.0f)).executes(c -> {
                                    float p = FloatArgumentType.getFloat(c, "probability");
                                    ServerConfig.setSceneryTunnelProbability(p);
                                    c.getSource().sendSuccess(() -> Component.literal(
                                            String.format(Locale.ROOT, "已设置每圈进入隧道分支概率为 %.0f%%", p * 100f)), true);
                                    return 1;
                                }))));

        event.getDispatcher().register(root);
    }

    private static int cmdPreview(CommandSourceStack source, long requestedSeed, float tunnelProb, int speedKmh) {
        ServerPlayer player = source.getPlayer();
        ServerLevel level = source.getLevel();
        if (level.dimension() != Level.OVERWORLD) {
            source.sendFailure(Component.literal("请在主世界执行地形预览，或使用 /appletrain:scenery visit 进入实体地形维度查看"));
            return 0;
        }
        TrainRun activeRun = TrainService.active(level);
        TrainEnvelope env;
        if (activeRun != null) {
            env = TrainEnvelope.fromCars(activeRun.view(level).origin(), activeRun.cars(),
                    ServerConfig.isSceneryDualTrackPassing(), activeRun.sceneryBounds());
        } else if (player != null) {
            env = TrainEnvelope.defaultAt(player.blockPosition(), ServerConfig.isSceneryDualTrackPassing());
        } else {
            env = TrainEnvelope.defaultAt(new BlockPos(0, 80, 0), ServerConfig.isSceneryDualTrackPassing());
        }
        long seed = requestedSeed != 0L ? requestedSeed : ServerConfig.resolveScenerySeed(nextRandomSeed(level));
        startSession(level, seed, tunnelProb, env, activeRun == null, speedKmh, true);
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "生成窗景 · 种子 %d · 车体宽 %d 高 %d · 轨面 Y=%d · 隧道净空宽 %d 高 %d (%.0f%%) · 谷地会车线%s",
                seed, env.trainWidth(), env.trainHeight(), env.railY(), env.mainMaxZ() - env.mainMinZ() + 1,
                env.clearanceHeight(), env.fitsTunnel() ? tunnelProb * 100f : 0f, env.dualTrack() ? "按地形生成" : "关闭")
                + (activeRun == null ? " · /appletrain:scenery stop 退出预览" : "")), false);
        return 1;
    }

    private static int cmdStopPreview(CommandSourceStack source) {
        LevelSession session = SESSIONS.get(source.getLevel().dimension());
        if (session == null || !session.standalonePreview) {
            source.sendFailure(Component.literal("当前没有独立地形预览会话"));
            return 0;
        }
        stopSession(source.getLevel());
        source.sendSuccess(() -> Component.literal("已关闭地形滚动预览并恢复周边区块显示"), false);
        return 1;
    }

    private static int cmdVisitDimension(CommandSourceStack source, String chapterKey) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel scenery = sceneryLevel(source.getServer());
        if (scenery == null) {
            source.sendFailure(Component.literal("未找到维度 appletrain:scenery"));
            return 0;
        }
        if (!cachedSceneryComplete) {
            long seed = ServerConfig.resolveScenerySeed(nextRandomSeed(scenery));
            TrainEnvelope env = TrainEnvelope.defaultAt(new BlockPos(0, TrainEnvelope.SCENERY_RAIL_Y + 2, TrainEnvelope.SCENERY_CENTER_Z),
                    ServerConfig.isSceneryDualTrackPassing());
            generateAllImmediately(source.getServer(), seed, env);
        }
        ScenerySegmentKind targetSeg = resolveVisitSegment(chapterKey);
        if (player.level().dimension() != SCENERY_DIMENSION) {
            CompoundTag back = new CompoundTag();
            back.putString("Dim", player.level().dimension().location().toString());
            back.putDouble("X", player.getX());
            back.putDouble("Y", player.getY());
            back.putDouble("Z", player.getZ());
            back.putFloat("Yaw", player.getYRot());
            back.putFloat("Pitch", player.getXRot());
            back.putInt("Mode", player.gameMode.getGameModeForPlayer().getId());
            player.getPersistentData().put(VISIT_RETURN_TAG, back);
        }
        int startBlockX = (sceneryRegionStartChunkX(targetSeg) + ScenerySegmentKind.HALO_CHUNKS_X) * 16 + targetSeg.lengthBlocks() / 2;
        if (!player.isCreative() && !player.isSpectator()) {
            player.setGameMode(GameType.SPECTATOR);
        }
        player.teleportTo(scenery, startBlockX + 0.5, TrainEnvelope.SCENERY_RAIL_Y + 6.0,
                TrainEnvelope.SCENERY_CENTER_Z + 0.5, 0f, 10f);
        source.sendSuccess(() -> Component.literal("已进入实体地形维度 appletrain:scenery (" + targetSeg.shortName()
                + ") · 使用 /appletrain:scenery leave 返回原处"), false);
        return 1;
    }

    private static ScenerySegmentKind resolveVisitSegment(String chapterKey) {
        if ("tunnel".equals(chapterKey)) return ScenerySegmentKind.TUNNEL_ENTER;
        SeamlessTerrainField field = cachedSceneryField;
        if (field == null) {
            return switch (chapterKey) {
                case "rift" -> ScenerySegmentKind.B;
                case "snowfield" -> ScenerySegmentKind.C;
                case "lake" -> ScenerySegmentKind.D;
                default -> ScenerySegmentKind.A;
            };
        }
        return switch (chapterKey) {
            case "rift" -> field.segmentForS(field.riftCenterS());
            case "snowfield" -> field.segmentForS(field.snowfieldCenterS());
            case "lake" -> field.segmentForS(field.frozenLakeCenterS());
            default -> field.segmentForS(field.glacierCenterS());
        };
    }

    private static int cmdLeaveDimension(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (player.level().dimension() != SCENERY_DIMENSION || !player.getPersistentData().contains(VISIT_RETURN_TAG)) {
            source.sendFailure(Component.literal("当前不在 appletrain:scenery 考察状态"));
            return 0;
        }
        CompoundTag back = player.getPersistentData().getCompound(VISIT_RETURN_TAG);
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(back.getString("Dim")));
        ServerLevel dest = source.getServer().getLevel(key);
        if (dest == null) dest = source.getServer().overworld();
        player.teleportTo(dest, back.getDouble("X"), back.getDouble("Y"), back.getDouble("Z"),
                back.getFloat("Yaw"), back.getFloat("Pitch"));
        player.setGameMode(GameType.byId(back.getInt("Mode")));
        player.getPersistentData().remove(VISIT_RETURN_TAG);
        source.sendSuccess(() -> Component.literal("已离开实体地形维度"), false);
        return 1;
    }

    // --- Per-Railway-Level Session, Sliced Generator & Per-Player Rate-Limited Chunk Streamer ---

    private static final class LevelSession {
        final long generationId;
        final long seed;
        final float tunnelProbability;
        TrainEnvelope envelope;
        final boolean standalonePreview;
        final int previewSpeedKmh;
        final long startGameTick;
        final int anchorChunkX;
        final int anchorChunkZ;
        @Nullable SeamlessTerrainField field;
        @Nullable SceneryGeneration generation;
        final long startedNanos = System.nanoTime();
        long slowestStepNanos;
        final List<ScenerySegmentKind> generationOrder;
        final List<SceneryStream.Slot> chunkSlots;
        final Map<UUID, SceneryStream> streamers = new HashMap<>();

        boolean resendEnvelope;
        int completedSegments;
        long lastSteppedServerTick = Long.MIN_VALUE;

        LevelSession(
                long generationId,
                long seed,
                float tunnelProbability,
                TrainEnvelope envelope,
                boolean standalonePreview,
                int previewSpeedKmh,
                long startGameTick,
                ServerLevel sceneryLevel,
                boolean reuseExistingChunks
        ) {
            this.generationId = generationId;
            this.seed = seed;
            this.tunnelProbability = tunnelProbability;
            this.envelope = envelope;
            this.standalonePreview = standalonePreview;
            this.previewSpeedKmh = previewSpeedKmh;
            this.startGameTick = startGameTick;
            this.anchorChunkX = SectionPos.blockToSectionCoord(envelope.origin().getX() + (standalonePreview ? 0 : envelope.trainLength() / 2));
            this.anchorChunkZ = SectionPos.blockToSectionCoord(envelope.centerZ());
            // Generate and stream in the same order so the ready prefix is always valid.
            // The physical dimension still contains all seven segments for visits and later runs.
            var order = new ArrayList<>(GENERATION_ORDER);
            if (!SceneryLoopGraph.lapHasTunnel(seed, 0, tunnelProbability)) {
                order.remove(ScenerySegmentKind.C);
                order.add(3, ScenerySegmentKind.C);
            }
            this.generationOrder = List.copyOf(order);
            this.completedSegments = reuseExistingChunks ? generationOrder.size() : 0;
            this.chunkSlots = buildOrderedSlots();
            if (!reuseExistingChunks) {
                cachedSceneryComplete = false;
                this.field = new SeamlessTerrainField(seed, envelope);
                generation = new SceneryGeneration(sceneryLevel, 0, generationOrder, this.field);
            } else {
                this.field = cachedSceneryField;
            }
        }

        boolean isComplete() {
            return completedSegments >= generationOrder.size();
        }

        boolean sameAnchor(TrainEnvelope other) {
            int ox = SectionPos.blockToSectionCoord(other.origin().getX() + (standalonePreview ? 0 : other.trainLength() / 2));
            int oz = SectionPos.blockToSectionCoord(other.centerZ());
            return ox == anchorChunkX && oz == anchorChunkZ;
        }

        void stepGeneration(ServerLevel railwayLevel) {
            if (isComplete()) {
                return;
            }
            // Guard against double-stepping in the same server tick (e.g. TrainService.update + onLevelTick)
            long serverTick = railwayLevel.getServer().getTickCount();
            if (serverTick == lastSteppedServerTick) {
                return;
            }
            lastSteppedServerTick = serverTick;

            if (generation == null) return;
            long start = System.nanoTime();
            int boardingTicks = standalonePreview ? 0 : railwayLevel.getData(ModAttachments.GAME_STATE).boarding().ticks();
            generation.step(boardingTicks);
            slowestStepNanos = Math.max(slowestStepNanos, System.nanoTime() - start);
            completedSegments = generation.completed();
            if (isComplete()) {
                cachedScenerySeed = seed;
                cachedSceneryEnvelope = envelope;
                cachedSceneryField = field;
                cachedSceneryComplete = true;
                AppleTrainMod.LOGGER.info(
                        "[Scenery] Generated A-B-C-D (seed={}, layout={}, tunnelProb={}, train={}x{}, railY={}, buildings={}, elapsedMs={}, maxStepMs={}, boardingTicksLeft={})",
                        seed, field != null ? field.describeLayout() : "unknown", tunnelProbability,
                        envelope.trainWidth(), envelope.trainHeight(), envelope.railY(),
                        generation.buildingCount(), (System.nanoTime() - startedNanos) / 1_000_000, slowestStepNanos / 1_000_000,
                        boardingTicks
                );
                generation = null;
            }
        }

        void streamToPlayers(ServerLevel railwayLevel) {
            ServerLevel scenery = sceneryLevel(railwayLevel.getServer());
            if (scenery == null) return;

            int readySlots = countReadySlots();
            // Match viewers share an anchor. Encode each slot once per tick for the whole lobby.
            boolean packing = !standalonePreview && railwayLevel.getData(ModAttachments.GAME_STATE).boarding().ticks() > 0;
            int budget = packing ? Math.clamp(120 / Math.max(1, railwayLevel.players().size()), 1, 4)
                    : CHUNKS_PER_TICK_PER_PLAYER;
            Map<Integer, SceneryNetwork.ChunkPayload> shared = packing && railwayLevel.players().size() > 1
                    ? new HashMap<>() : null;
            for (ServerPlayer player : railwayLevel.players()) {
                boolean nearCorridor = Math.abs(player.getX() - (envelope.origin().getX() + envelope.trainLength() * 0.5)) <= 220.0
                        && Math.abs(player.getZ() - envelope.centerZ()) <= 180.0;
                if (!nearCorridor) {
                    stopStreaming(player);
                    continue;
                }
                SceneryStream stream = streamers.get(player.getUUID());
                boolean joining = stream == null;
                if (joining) {
                    if (player.connection == null || !player.connection.hasChannel(SceneryNetwork.SessionPayload.TYPE)
                            || !player.connection.hasChannel(SceneryNetwork.ChunkPayload.TYPE)) continue;
                    // Freeze each viewer's preview anchor at subscription time. Mount and restore
                    // must agree even if the player crosses a chunk edge while packets are in flight.
                    ChunkPos anchor = standalonePreview ? player.chunkPosition() : new ChunkPos(anchorChunkX, anchorChunkZ);
                    stream = new SceneryStream(anchor, chunkSlots);
                    streamers.put(player.getUUID(), stream);
                }
                if (joining || resendEnvelope) {
                    SceneryNetwork.sendToPlayerSafe(player, new SceneryNetwork.SessionPayload(
                            true, generationId, seed, tunnelProbability, stream.anchor.x, stream.anchor.z,
                            envelope, standalonePreview, previewSpeedKmh, startGameTick));
                }
                stream.send(scenery, generationId, readySlots, budget, shared,
                        payload -> SceneryNetwork.sendToPlayerSafe(player, payload));
            }
            resendEnvelope = false;
        }

        private void stopStreaming(ServerPlayer player) {
            SceneryStream stream = streamers.remove(player.getUUID());
            if (stream == null || player.connection == null) return;
            // Release the client's staging slots before vanilla starts sending full chunks.
            SceneryNetwork.sendToPlayerSafe(player, SceneryNetwork.SessionPayload.inactive());
            int queued = stream.restore(player.serverLevel(), player.getChunkTrackingView(), player.connection.chunkSender);
            AppleTrainMod.LOGGER.info("[Scenery] Session {} ended for {}. Queued {} terrain chunks with light.",
                    generationId, player.getScoreboardName(), queued);
        }

        private int countReadySlots() {
            if (isComplete()) {
                return chunkSlots.size();
            }
            int count = 0;
            for (int i = 0; i < completedSegments; i++) {
                ScenerySegmentKind seg = generationOrder.get(i);
                count += seg.totalGeneratedChunksX() * ScenerySegmentKind.TOTAL_CHUNKS_Z;
            }
            return Math.min(count, chunkSlots.size());
        }

        private List<SceneryStream.Slot> buildOrderedSlots() {
            List<SceneryStream.Slot> list = new ArrayList<>(1000);
            for (ScenerySegmentKind seg : generationOrder) {
                if (tunnelProbability <= 0 && seg.isTunnelRelated()) continue;
                int sceneryBaseX = sceneryRegionStartChunkX(seg);
                int stageBaseX = seg.stageHaloStartRelChunkX();
                int stageCenterZ = seg.stageBandCenterRelChunkZ();
                int totalX = seg.totalGeneratedChunksX();
                // Approach A/B and the tunnel from their east end. D is behind the initial camera.
                for (int i = 0; i < totalX; i++) {
                    int dx = seg == ScenerySegmentKind.D ? i : totalX - 1 - i;
                    for (int j = 0; j < ScenerySegmentKind.TOTAL_CHUNKS_Z; j++) {
                        int cz = (j & 1) == 0 ? j / 2 : -(j + 1) / 2;
                        list.add(new SceneryStream.Slot(
                                sceneryBaseX + dx,
                                cz,
                                stageBaseX + dx,
                                stageCenterZ + cz
                        ));
                    }
                }
            }
            return List.copyOf(list);
        }
    }
}
