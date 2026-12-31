package com.mike5321.appletrain.compat;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.compat.voice.ClientVoiceEffects;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import de.maxhenkel.voicechat.api.ForgeVoicechatPlugin;
import de.maxhenkel.voicechat.api.Group;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.events.CreateGroupEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.GroupEvent;
import de.maxhenkel.voicechat.api.events.JoinGroupEvent;
import de.maxhenkel.voicechat.api.events.LeaveGroupEvent;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.events.PlayerConnectedEvent;
import de.maxhenkel.voicechat.api.events.PlayerDisconnectedEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStartedEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStoppedEvent;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * NeoForge Simple Voice Chat plugin isolating eliminated players and spectators into a hidden
 * persistent {@value #SPECTATOR_GROUP_NAME} voice group during active rounds, muting outgoing
 * microphone audio from downed players while letting them still hear nearby players, and
 * resetting isolation when rounds end.
 * Answered calls route outgoing speech only to the other handset.
 */
@ForgeVoicechatPlugin
public class TrainVoicePlugin implements VoicechatPlugin {
    public static final UUID GROUP_ID = UUID.randomUUID();
    public static final String SPECTATOR_GROUP_NAME = "Train Spectators";

    public static volatile @Nullable VoicechatServerApi SERVER_API;
    public static volatile @Nullable Group GROUP;

    // Publish both directions together. Voice Chat processes microphone packets off the game thread.
    private record Route(UUID listener, UUID channel) {}
    private static volatile Map<UUID, Route> routes = Map.of();

    private static boolean ready(@Nullable VoicechatConnection connection) {
        if (connection == null || !connection.isConnected() || connection.isDisabled()) {
            return false;
        }
        Group group = connection.getGroup();
        return group == null || (!GROUP_ID.equals(group.getId()) && group.getType() != Group.Type.ISOLATED);
    }

    static boolean canCall(UUID player) {
        VoicechatServerApi api = SERVER_API;
        return api != null && ready(api.getConnectionOf(player));
    }

    static synchronized boolean connect(UUID caller, UUID receiver) {
        if (caller.equals(receiver) || routes.containsKey(caller) || routes.containsKey(receiver)
                || !canCall(caller) || !canCall(receiver)) {
            return false;
        }
        Map<UUID, Route> updated = new HashMap<>(routes);
        updated.put(caller, new Route(receiver, UUID.randomUUID()));
        updated.put(receiver, new Route(caller, UUID.randomUUID()));
        routes = Map.copyOf(updated);
        return true;
    }

    static boolean linked(UUID caller, UUID receiver) {
        Route route = routes.get(caller);
        return route != null && receiver.equals(route.listener());
    }

    static synchronized void disconnect(UUID player) {
        Route route = routes.get(player);
        if (route != null) {
            Map<UUID, Route> updated = new HashMap<>(routes);
            updated.remove(player);
            updated.remove(route.listener());
            routes = Map.copyOf(updated);
        }
    }

    private void onMicrophone(MicrophonePacketEvent event) {
        VoicechatConnection sender = event.getSenderConnection();
        if (sender == null || event.isCancelled() || routes.isEmpty()) {
            return;
        }
        UUID id = sender.getPlayer().getUuid();
        Route route = routes.get(id);
        if (route == null || !event.cancel()) {
            return;
        }
        // Suppress the original proximity/group broadcast even if the other end just went away.
        // Only this player's Opus packet is relayed. Incoming proximity audio stays untouched.
        VoicechatServerApi api = event.getVoicechat();
        VoicechatConnection listener = api.getConnectionOf(route.listener());
        if (ready(sender) && ready(listener) && routes.get(id) == route) {
            api.sendStaticSoundPacketTo(listener, event.getPacket().staticSoundPacketBuilder()
                    .channelId(route.channel()).build());
        }
    }

    public TrainVoicePlugin() {
    }

    public static boolean isVoiceChatMissing() {
        return SERVER_API == null;
    }

    public static synchronized @Nullable Group getOrCreateSpectatorGroup(@NotNull VoicechatServerApi api) {
        if (GROUP == null) {
            GROUP = api.groupBuilder()
                    .setHidden(true)
                    .setId(GROUP_ID)
                    .setName(SPECTATOR_GROUP_NAME)
                    .setPersistent(true)
                    .setType(Group.Type.ISOLATED)
                    .build();
        }
        return GROUP;
    }

    public static void addPlayer(@NotNull UUID player) {
        disconnect(player);
        VoicechatServerApi api = SERVER_API;
        if (api == null) {
            return;
        }
        VoicechatConnection connection = api.getConnectionOf(player);
        if (connection != null) {
            Group group = getOrCreateSpectatorGroup(api);
            if (group != null) {
                connection.setGroup(group);
            }
        }
    }

    public static void resetPlayer(@NotNull UUID player) {
        VoicechatServerApi api = SERVER_API;
        if (api == null) {
            return;
        }
        VoicechatConnection connection = api.getConnectionOf(player);
        if (connection != null) {
            connection.setGroup(null);
        }
    }

    @Override
    public void registerEvents(@NotNull EventRegistration registration) {
        if (FMLEnvironment.dist == Dist.CLIENT) {
            ClientVoiceEffects.register(registration);
        }
        registration.registerEvent(VoicechatServerStartedEvent.class, event -> {
            SERVER_API = event.getVoicechat();
            GROUP = null;
            AppleTrainMod.LOGGER.info("AppleTrain Simple Voice Chat integration initialized.");
        });
        registration.registerEvent(VoicechatServerStoppedEvent.class, event -> {
            SERVER_API = null;
            routes = Map.of();
            GROUP = null;
        });
        registration.registerEvent(PlayerConnectedEvent.class, this::onVoicechatPlayerConnected);
        registration.registerEvent(PlayerDisconnectedEvent.class, event -> disconnect(event.getPlayerUuid()));
        registration.registerEvent(MicrophonePacketEvent.class, TrainVoicePlugin::onMicrophonePacket);
        registration.registerEvent(MicrophonePacketEvent.class, this::onMicrophone, -100);
        registration.registerEvent(JoinGroupEvent.class, TrainVoicePlugin::guardGroupChange);
        registration.registerEvent(CreateGroupEvent.class, TrainVoicePlugin::guardGroupChange);
        registration.registerEvent(LeaveGroupEvent.class, TrainVoicePlugin::guardGroupChange);
    }

    // Downed players cannot speak over voice chat, but remain in proximity audio so they can still hear others.
    public static boolean shouldMuteOutgoingVoice(@Nullable ServerPlayer player) {
        return GameFunctions.isPlayerDowned(player);
    }

    private static void onMicrophonePacket(MicrophonePacketEvent event) {
        VoicechatConnection sender = event.getSenderConnection();
        if (sender == null || sender.getPlayer() == null) {
            return;
        }
        if (sender.getPlayer().getPlayer() instanceof ServerPlayer player && shouldMuteOutgoingVoice(player)) {
            event.cancel();
        }
    }

    // The voice chat UI allows leaving even a hidden group. Keep spectators isolated until reset.
    private static void guardGroupChange(GroupEvent event) {
        VoicechatConnection connection = event.getConnection();
        if (connection == null || connection.getPlayer() == null
                || !(connection.getPlayer().getPlayer() instanceof ServerPlayer player)
                || !player.serverLevel().getData(ModAttachments.GAME_STATE).isRunning()) {
            return;
        }
        Group group = event.getGroup();
        boolean enteringSpectators = !(event instanceof LeaveGroupEvent)
                && group != null && GROUP_ID.equals(group.getId());
        if (player.isSpectator() != enteringSpectators) {
            event.cancel();
        }
    }

    private void onVoicechatPlayerConnected(@NotNull PlayerConnectedEvent event) {
        VoicechatConnection connection = event.getConnection();
        if (connection == null || connection.getPlayer() == null) {
            return;
        }
        Object rawPlayer = connection.getPlayer().getPlayer();
        if (!(rawPlayer instanceof ServerPlayer serverPlayer)) {
            return;
        }
        GameState gameState = serverPlayer.serverLevel().getData(ModAttachments.GAME_STATE);
        if (gameState.isRunning() && serverPlayer.isSpectator()) {
            Group group = getOrCreateSpectatorGroup(event.getVoicechat());
            if (group != null) {
                connection.setGroup(group);
            }
        } else {
            Group currentGroup = connection.getGroup();
            if (currentGroup != null && GROUP_ID.equals(currentGroup.getId())) {
                connection.setGroup(null);
            }
        }
    }

    @Override
    public String getPluginId() {
        return AppleTrainMod.MOD_ID;
    }
}
