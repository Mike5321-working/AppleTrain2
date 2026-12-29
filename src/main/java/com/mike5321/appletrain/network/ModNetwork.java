package com.mike5321.appletrain.network;

import com.mike5321.appletrain.state.sync.SetWeaponSkinPayload;
import com.mike5321.appletrain.train.TrainNetwork;
import com.mike5321.appletrain.state.sync.SyncPlayerSkinsPayload;
import com.mike5321.appletrain.state.sync.SyncPlayerStatePayload;
import com.mike5321.appletrain.state.sync.SyncServerConfigPayload;
import com.mike5321.appletrain.state.sync.SyncWorldStatePayload;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Registers all 11 original gameplay payloads plus the 5 state/config/skin synchronization payloads
 * via NeoForge {@link RegisterPayloadHandlersEvent}.
 */
public final class ModNetwork {
    public static final String PROTOCOL_VERSION = "2";

    private ModNetwork() {
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(ModNetwork::onRegisterPayloads);
    }

    private static void onRegisterPayloads(final RegisterPayloadHandlersEvent event) {
        final PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION);
        TrainNetwork.register(registrar);

        // ---- State, Skin & Server Config Sync Payloads ----
        registrar.playToClient(
                SyncWorldStatePayload.TYPE,
                SyncWorldStatePayload.STREAM_CODEC,
                SyncWorldStatePayload::handleClient
        );
        registrar.playToClient(
                SyncPlayerStatePayload.TYPE,
                SyncPlayerStatePayload.STREAM_CODEC,
                SyncPlayerStatePayload::handleClient
        );
        registrar.playToClient(
                SyncPlayerSkinsPayload.TYPE,
                SyncPlayerSkinsPayload.STREAM_CODEC,
                SyncPlayerSkinsPayload::handleClient
        );
        registrar.playToClient(
                SyncServerConfigPayload.TYPE,
                SyncServerConfigPayload.STREAM_CODEC,
                SyncServerConfigPayload::handleClient
        );
        registrar.playToServer(
                SetWeaponSkinPayload.TYPE,
                SetWeaponSkinPayload.STREAM_CODEC,
                SetWeaponSkinPayload::handleServer
        );

        // ---- 6 Original Gameplay S2C Payloads ----
        registrar.playToClient(
                ShootMuzzleS2CPayload.TYPE,
                ShootMuzzleS2CPayload.STREAM_CODEC,
                ShootMuzzleS2CPayload::handleClient
        );
        registrar.playToClient(
                PoisonOverlayPayload.TYPE,
                PoisonOverlayPayload.STREAM_CODEC,
                PoisonOverlayPayload::handleClient
        );
        registrar.playToClient(
                GunDropPayload.TYPE,
                GunDropPayload.STREAM_CODEC,
                GunDropPayload::handleClient
        );
        registrar.playToClient(
                TaskCompletePayload.TYPE,
                TaskCompletePayload.STREAM_CODEC,
                TaskCompletePayload::handleClient
        );
        registrar.playToClient(
                AnnounceWelcomePayload.TYPE,
                AnnounceWelcomePayload.STREAM_CODEC,
                AnnounceWelcomePayload::handleClient
        );
        registrar.playToClient(
                AnnounceEndingPayload.TYPE,
                AnnounceEndingPayload.STREAM_CODEC,
                AnnounceEndingPayload::handleClient
        );

        // ---- 5 Original Gameplay C2S Payloads ----
        registrar.playToServer(
                KnifeStabPayload.TYPE,
                KnifeStabPayload.STREAM_CODEC,
                KnifeStabPayload::handleServer
        );
        registrar.playToServer(
                GunShootPayload.TYPE,
                GunShootPayload.STREAM_CODEC,
                GunShootPayload::handleServer
        );
        registrar.playToServer(
                StoreBuyPayload.TYPE,
                StoreBuyPayload.STREAM_CODEC,
                StoreBuyPayload::handleServer
        );
        registrar.playToServer(
                NoteEditPayload.TYPE,
                NoteEditPayload.STREAM_CODEC,
                NoteEditPayload::handleServer
        );
        registrar.playToServer(
                AttackUsePayload.TYPE,
                AttackUsePayload.STREAM_CODEC,
                AttackUsePayload::handleServer
        );
    }
}
