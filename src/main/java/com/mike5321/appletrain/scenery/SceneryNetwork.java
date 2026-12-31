package com.mike5321.appletrain.scenery;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.function.Consumer;

/**
 * S2C network payloads streaming the active {@link TrainEnvelope} session and real generated
 * {@link LevelChunk} data from {@code ServerLevel(appletrain:scenery)} to passenger clients.
 */
public final class SceneryNetwork {
    private static volatile Consumer<SessionPayload> sessionHandler = payload -> {};
    private static volatile Consumer<ChunkPayload> chunkHandler = payload -> {};

    private SceneryNetwork() {
    }

    public static void installClientHandlers(
            Consumer<SessionPayload> onSession,
            Consumer<ChunkPayload> onChunk
    ) {
        sessionHandler = onSession;
        chunkHandler = onChunk;
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(SessionPayload.TYPE, SessionPayload.STREAM_CODEC, SessionPayload::handleClient);
        registrar.playToClient(ChunkPayload.TYPE, ChunkPayload.STREAM_CODEC, ChunkPayload::handleClient);
    }

    public static void sendToPlayerSafe(ServerPlayer player, CustomPacketPayload payload) {
        if (player.connection != null && player.connection.hasChannel(payload.type())) {
            PacketDistributor.sendToPlayer(player, payload);
        }
    }

    /** Activates, updates, or clears the scrolling real-chunk scenery session on a client. */
    public record SessionPayload(
            boolean active,
            long generationId,
            long seed,
            float tunnelProbability,
            int anchorChunkX,
            int anchorChunkZ,
            TrainEnvelope envelope,
            boolean standalonePreview,
            int previewSpeedKmh,
            long startGameTick
    ) implements CustomPacketPayload {
        public static final Type<SessionPayload> TYPE = new Type<>(AppleTrainMod.id("scenery_session"));

        public static final StreamCodec<RegistryFriendlyByteBuf, SessionPayload> STREAM_CODEC =
                StreamCodec.of(SessionPayload::write, SessionPayload::read);

        public static SessionPayload inactive() {
            return new SessionPayload(false, 0L, 0L, 0f, 0, 0,
                    TrainEnvelope.defaultAt(net.minecraft.core.BlockPos.ZERO, false), false, 0, 0L);
        }

        private static void write(RegistryFriendlyByteBuf buf, SessionPayload p) {
            buf.writeBoolean(p.active);
            buf.writeVarLong(p.generationId);
            if (!p.active) return;
            buf.writeLong(p.seed);
            buf.writeFloat(p.tunnelProbability);
            buf.writeVarInt(p.anchorChunkX);
            buf.writeVarInt(p.anchorChunkZ);
            buf.writeNbt(p.envelope.save());
            buf.writeBoolean(p.standalonePreview);
            buf.writeVarInt(p.previewSpeedKmh);
            buf.writeVarLong(p.startGameTick);
        }

        private static SessionPayload read(RegistryFriendlyByteBuf buf) {
            boolean active = buf.readBoolean();
            long genId = buf.readVarLong();
            if (!active) {
                return new SessionPayload(false, genId, 0L, 0f, 0, 0,
                        TrainEnvelope.defaultAt(net.minecraft.core.BlockPos.ZERO, false), false, 0, 0L);
            }
            long seed = buf.readLong();
            float tunnelProb = buf.readFloat();
            int anchorX = buf.readVarInt();
            int anchorZ = buf.readVarInt();
            CompoundTag envTag = buf.readNbt();
            TrainEnvelope env = envTag != null
                    ? TrainEnvelope.load(envTag)
                    : TrainEnvelope.defaultAt(net.minecraft.core.BlockPos.ZERO, true);
            boolean preview = buf.readBoolean();
            int previewSpeed = buf.readVarInt();
            long startTick = buf.readVarLong();
            return new SessionPayload(true, genId, seed, tunnelProb, anchorX, anchorZ, env, preview, previewSpeed, startTick);
        }

        private static void handleClient(SessionPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> sessionHandler.accept(payload));
        }

        @Override
        public Type<SessionPayload> type() {
            return TYPE;
        }
    }

    /** Streams a single real {@link LevelChunk} from {@code appletrain:scenery} into a client staging slot. */
    public record ChunkPayload(
            long generationId,
            int stageChunkX,
            int stageChunkZ,
            ClientboundLevelChunkPacketData chunkData
    ) implements CustomPacketPayload {
        public static final Type<ChunkPayload> TYPE = new Type<>(AppleTrainMod.id("scenery_chunk"));

        public static final StreamCodec<RegistryFriendlyByteBuf, ChunkPayload> STREAM_CODEC =
                StreamCodec.of(ChunkPayload::write, ChunkPayload::read);

        public static ChunkPayload fromSceneryChunk(long generationId, int stageChunkX, int stageChunkZ, LevelChunk chunk) {
            return new ChunkPayload(generationId, stageChunkX, stageChunkZ, new ClientboundLevelChunkPacketData(chunk));
        }

        private static void write(RegistryFriendlyByteBuf buf, ChunkPayload p) {
            buf.writeVarLong(p.generationId);
            buf.writeInt(p.stageChunkX);
            buf.writeInt(p.stageChunkZ);
            p.chunkData.write(buf);
        }

        private static ChunkPayload read(RegistryFriendlyByteBuf buf) {
            long genId = buf.readVarLong();
            int x = buf.readInt();
            int z = buf.readInt();
            ClientboundLevelChunkPacketData data = new ClientboundLevelChunkPacketData(buf, x, z);
            return new ChunkPayload(genId, x, z, data);
        }

        private static void handleClient(ChunkPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> chunkHandler.accept(payload));
        }

        @Override
        public Type<ChunkPayload> type() {
            return TYPE;
        }
    }
}
