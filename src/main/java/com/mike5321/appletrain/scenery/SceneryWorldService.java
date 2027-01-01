package com.mike5321.appletrain.scenery;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.config.ServerConfig;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.train.TrainData;
import com.mike5321.appletrain.train.TrainPlan;
import com.mike5321.appletrain.train.TrainRun;
import com.mike5321.appletrain.train.TrainService;
import com.mike5321.appletrain.train.Yard;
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
 * across fine-grained tick slices (zero server TPS spikes), lights them cleanly across consecutive
 * regenerations, and streams them into passengers' client staging bands.
 */
public final class SceneryWorldService {
    public static final ResourceKey<Level> SCENERY_DIMENSION =
            ResourceKey.create(Registries.DIMENSION, AppleTrainMod.id("scenery"));

    private static final String VISIT_RETURN_TAG = "appletrain:scenery_visit_return";
    private static final int CHUNKS_PER_TICK_PER_PLAYER = 16;
    private static final int CHUNKS_X_PER_GENERATION_SLICE = 4;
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
    private static long cachedScenerySeed = Long.MIN_VALUE;
    private static @Nullable TrainEnvelope cachedSceneryEnvelope = null;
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

    /** Begins pre-generating real chunks for a modular {@link TrainPlan} before dispatch finishes. */
    public static void beginForModularPlan(ServerLevel railwayLevel, TrainData data, TrainPlan plan, long rawSeed) {
        if (!Yard.railway(railwayLevel)) return;
        boolean dual = ServerConfig.isSceneryDualTrackPassing();
        TrainEnvelope envelope = TrainEnvelope.fromPlan(data, plan, dual);
        long resolvedSeed = ServerConfig.resolveScenerySeed(rawSeed);
        float tunnelProb = ServerConfig.getSceneryTunnelProbability();
        startSession(railwayLevel, resolvedSeed, tunnelProb, envelope, false, 0);
    }

    /** Begins or updates real-chunk scenery for an assembled {@link TrainRun} preserving its pre-generation seed. */
    public static void beginForModularRun(ServerLevel railwayLevel, TrainRun run, long preferredRawSeed) {
        if (!Yard.railway(railwayLevel)) return;
        boolean dual = ServerConfig.isSceneryDualTrackPassing();
        TrainEnvelope envelope = TrainEnvelope.fromCars(run.cars().isEmpty()
                ? BlockPos.ZERO : run.view(railwayLevel).origin(), run.cars(), dual, run.sceneryBounds());
        long fallbackSeed = run.view(railwayLevel).run().getMostSignificantBits()
                ^ run.view(railwayLevel).run().getLeastSignificantBits();
        long resolvedSeed = ServerConfig.resolveScenerySeed(preferredRawSeed != 0L ? preferredRawSeed : fallbackSeed);
        float tunnelProb = ServerConfig.getSceneryTunnelProbability();
        startSession(railwayLevel, resolvedSeed, tunnelProb, envelope, false, 0);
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

    /** Begins pre-generating real chunks for a legacy (non-modular) train round before boarding completes. */
    public static void beginForLegacyRound(ServerLevel overworld) {
        boolean dual = ServerConfig.isSceneryDualTrackPassing();
        TrainEnvelope envelope = TrainEnvelope.fromLegacyMap(overworld.getData(ModAttachments.MAP_VARIABLES), dual);
        long resolvedSeed = ServerConfig.resolveScenerySeed(overworld.random.nextLong());
        float tunnelProb = ServerConfig.getSceneryTunnelProbability();
        overworld.getData(ModAttachments.TRAIN_STATE).setLandscapeSeed(resolvedSeed);
        startSession(overworld, resolvedSeed, tunnelProb, envelope, false, 0);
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
        session.stepGeneration(railwayLevel.getServer());
        return session.isComplete();
    }

    /** Synchronously generates all 7 segments immediately into {@code appletrain:scenery}. */
    public static void generateAllImmediately(
            MinecraftServer server,
            long seed,
            TrainEnvelope envelope
    ) {
        ServerLevel scenery = Objects.requireNonNull(sceneryLevel(server), "Missing appletrain:scenery dimension");
        generateAllIntoLevel(scenery, 0, seed, envelope);
        cachedScenerySeed = seed;
        cachedSceneryEnvelope = envelope;
        cachedSceneryComplete = true;
    }

    /** Generates all 7 segments into {@code targetLevel} starting at {@code baseChunkX} (used by both live scenery & GameTests). */
    public static void generateAllIntoLevel(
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
    }

    public static void stopSession(ServerLevel railwayLevel) {
        LevelSession removed = SESSIONS.remove(railwayLevel.dimension());
        if (removed != null) {
            for (ServerPlayer player : railwayLevel.players()) {
                removed.stopStreaming(player);
            }
        }
    }

    private static void startSession(
            ServerLevel railwayLevel,
            long seed,
            float tunnelProb,
            TrainEnvelope envelope,
            boolean standalonePreview,
            int previewSpeedKmh
    ) {
        ServerLevel scenery = sceneryLevel(railwayLevel.getServer());
        if (scenery == null) {
            AppleTrainMod.LOGGER.debug("Dimension appletrain:scenery is unavailable; skipping scenery generation.");
            return;
        }

        if (!envelope.fitsTunnel()) tunnelProb = 0;
        LevelSession existing = SESSIONS.get(railwayLevel.dimension());
        if (existing != null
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

        // Reuse already-generated chunks in appletrain:scenery if seed & clearance geometry match!
        boolean reuseChunks = cachedSceneryComplete
                && cachedScenerySeed == seed
                && envelopeSameSceneryGeometry(cachedSceneryEnvelope, envelope);

        long genId = nextGenerationCounter++;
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

    private static void primeHeightmapsAndLighting(ServerLevel scenery, int startChunkX, int countChunksX) {
        ThreadedLevelLightEngine lightEngine = scenery.getChunkSource().getLightEngine();
        var heightmapTypes = EnumSet.of(
                Heightmap.Types.MOTION_BLOCKING,
                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                Heightmap.Types.OCEAN_FLOOR,
                Heightmap.Types.WORLD_SURFACE
        );
        for (int dx = 0; dx < countChunksX; dx++) {
            int cx = startChunkX + dx;
            for (int cz = -ScenerySegmentKind.HALF_CHUNKS_Z; cz <= ScenerySegmentKind.HALF_CHUNKS_Z; cz++) {
                LevelChunk chunk = scenery.getChunk(cx, cz);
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
        }
        lightEngine.tryScheduleUpdate();
    }

    private static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !Yard.railway(level)) {
            return;
        }
        LevelSession session = SESSIONS.get(level.dimension());
        if (session == null) {
            TrainRun activeRun = TrainService.active(level);
            if (activeRun != null) {
                beginForModularRun(level, activeRun);
                session = SESSIONS.get(level.dimension());
            } else if (level.dimension() == Level.OVERWORLD
                    && level.getData(ModAttachments.GAME_STATE).isRunning()) {
                beginForLegacyRound(level);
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

        session.stepGeneration(level.getServer());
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
        cachedSceneryComplete = false;
        cachedSceneryEnvelope = null;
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
                        .executes(c -> cmdVisitDimension(c.getSource(), ScenerySegmentKind.A))
                        .then(Commands.literal("falls").executes(c -> cmdVisitDimension(c.getSource(), ScenerySegmentKind.B)))
                        .then(Commands.literal("tunnel").executes(c -> cmdVisitDimension(c.getSource(), ScenerySegmentKind.TUNNEL_ENTER)))
                        .then(Commands.literal("meadow").executes(c -> cmdVisitDimension(c.getSource(), ScenerySegmentKind.C)))
                        .then(Commands.literal("highlands").executes(c -> cmdVisitDimension(c.getSource(), ScenerySegmentKind.C)))
                        .then(Commands.literal("cherry").executes(c -> cmdVisitDimension(c.getSource(), ScenerySegmentKind.D))))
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
        if (!Yard.railway(level)) {
            source.sendFailure(Component.literal("请在主世界或试跑线执行地形预览，或使用 /appletrain:scenery visit 进入实体地形维度查看"));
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
        long seed = requestedSeed != 0L ? requestedSeed : ServerConfig.resolveScenerySeed(level.random.nextLong());
        startSession(level, seed, tunnelProb, env, activeRun == null, speedKmh);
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

    private static int cmdVisitDimension(CommandSourceStack source, ScenerySegmentKind targetSeg) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel scenery = sceneryLevel(source.getServer());
        if (scenery == null) {
            source.sendFailure(Component.literal("未找到维度 appletrain:scenery"));
            return 0;
        }
        if (!cachedSceneryComplete) {
            long seed = ServerConfig.resolveScenerySeed(scenery.random.nextLong());
            TrainEnvelope env = TrainEnvelope.defaultAt(new BlockPos(0, TrainEnvelope.SCENERY_RAIL_Y + 2, TrainEnvelope.SCENERY_CENTER_Z),
                    ServerConfig.isSceneryDualTrackPassing());
            generateAllImmediately(source.getServer(), seed, env);
        }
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
        final SeamlessTerrainField field;
        final SceneryTerrainBuilder terrainBuilder;
        final SceneryBuildingPlacer buildingPlacer;
        final List<ScenerySegmentKind> generationOrder;
        final List<SceneryStream.Slot> chunkSlots;
        final Map<UUID, SceneryStream> streamers = new HashMap<>();

        boolean resendEnvelope;
        int completedSegments;
        int currentSegmentChunkXCursor;
        @Nullable RailwayProfile activeProfile;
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
            this.field = new SeamlessTerrainField(seed, envelope);
            this.terrainBuilder = new SceneryTerrainBuilder(field);
            this.buildingPlacer = new SceneryBuildingPlacer(sceneryLevel);
            // Generate and stream in the same order so the ready prefix is always valid.
            // The physical dimension still contains all seven segments for visits and later runs.
            var order = new ArrayList<>(GENERATION_ORDER);
            if (!SceneryLoopGraph.lapHasTunnel(seed, 0, tunnelProbability)) {
                order.remove(ScenerySegmentKind.C);
                order.add(3, ScenerySegmentKind.C);
            }
            this.generationOrder = List.copyOf(order);
            this.completedSegments = reuseExistingChunks ? generationOrder.size() : 0;
            this.currentSegmentChunkXCursor = 0;
            this.chunkSlots = buildOrderedSlots();
            if (!reuseExistingChunks) {
                cachedSceneryComplete = false;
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

        void stepGeneration(MinecraftServer server) {
            if (isComplete()) {
                return;
            }
            // Guard against double-stepping in the same server tick (e.g. TrainService.update + onLevelTick)
            long serverTick = server.getTickCount();
            if (serverTick == lastSteppedServerTick) {
                return;
            }
            lastSteppedServerTick = serverTick;

            ServerLevel scenery = sceneryLevel(server);
            if (scenery == null) {
                completedSegments = generationOrder.size();
                return;
            }

            ScenerySegmentKind seg = generationOrder.get(completedSegments);
            int startChunkX = sceneryRegionStartChunkX(seg);
            int totalChunksX = seg.totalGeneratedChunksX();

            if (activeProfile == null) {
                activeProfile = RailwayProfile.sample(field, seg);
                currentSegmentChunkXCursor = 0;
            }

            if (currentSegmentChunkXCursor < totalChunksX) {
                int nextCursor = Math.min(totalChunksX, currentSegmentChunkXCursor + CHUNKS_X_PER_GENERATION_SLICE);
                terrainBuilder.buildSegmentTerrainSlice(
                        scenery,
                        seg,
                        startChunkX,
                        currentSegmentChunkXCursor,
                        nextCursor,
                        activeProfile
                );
                currentSegmentChunkXCursor = nextCursor;
                return;
            }

            // Final sub-step for this segment: place supported Create/Vanilla buildings, flora & prime lighting!
            List<SceneryTerrainBuilder.PlacedSiteMask> buildingMasks =
                    buildingPlacer.placeSegmentBuildings(scenery, field, seg, startChunkX, activeProfile);
            terrainBuilder.populateVegetation(scenery, seg, startChunkX, activeProfile, buildingMasks);
            primeHeightmapsAndLighting(scenery, startChunkX, totalChunksX);

            activeProfile = null;
            currentSegmentChunkXCursor = 0;
            completedSegments++;

            if (isComplete()) {
                cachedScenerySeed = seed;
                cachedSceneryEnvelope = envelope;
                cachedSceneryComplete = true;
                AppleTrainMod.LOGGER.info(
                        "[Scenery] Generated A-B-C-D (seed={}, tunnelProb={}, train={}x{}, railY={}, buildings={})",
                        seed, tunnelProbability, envelope.trainWidth(), envelope.trainHeight(), envelope.railY(),
                        buildingPlacer.blueprints().size()
                );
            }
        }

        void streamToPlayers(ServerLevel railwayLevel) {
            ServerLevel scenery = sceneryLevel(railwayLevel.getServer());
            if (scenery == null) return;

            int readySlots = countReadySlots();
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
                stream.send(scenery, generationId, readySlots, CHUNKS_PER_TICK_PER_PLAYER,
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
