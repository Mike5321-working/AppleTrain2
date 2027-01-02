package com.mike5321.appletrain.network;

import com.mike5321.appletrain.train.TrainNetwork;
import com.mike5321.appletrain.state.sync.SyncPlayerStatePayload;
import com.mike5321.appletrain.state.sync.SyncServerConfigPayload;
import com.mike5321.appletrain.state.sync.SyncWorldStatePayload;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Registers gameplay, train and state synchronization payloads on the same required protocol. */
public final class ModNetwork {
    public static final String PROTOCOL_VERSION = "14";

    private ModNetwork() {
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(ModNetwork::onRegisterPayloads);
    }

    private static void onRegisterPayloads(final RegisterPayloadHandlersEvent event) {
        final PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION);
        registrar.playToServer(HostRequest.TYPE, HostRequest.CODEC, HostRequest::handle);
        registrar.playToClient(HostReport.TYPE, HostReport.CODEC, HostReport::handle);
        TrainNetwork.register(registrar);
        com.mike5321.appletrain.scenery.SceneryNetwork.register(registrar);

        // ---- State & Server Config Sync Payloads ----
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
                SyncServerConfigPayload.TYPE,
                SyncServerConfigPayload.STREAM_CODEC,
                SyncServerConfigPayload::handleClient
        );

        registrar.playToClient(LuggagePayload.TYPE, LuggagePayload.STREAM_CODEC, LuggagePayload::handleClient);
        registrar.playToServer(PackPayload.TYPE, PackPayload.STREAM_CODEC, PackPayload::handleServer);

        registrar.playToClient(TrunkView.TYPE, TrunkView.STREAM_CODEC, TrunkView::handleClient);
        registrar.playToServer(TrunkAction.TYPE, TrunkAction.STREAM_CODEC, TrunkAction::handleServer);
        registrar.playToClient(OpenTelephonePayload.TYPE, OpenTelephonePayload.STREAM_CODEC, OpenTelephonePayload::handleClient);
        registrar.playToServer(DialTelephonePayload.TYPE, DialTelephonePayload.STREAM_CODEC, DialTelephonePayload::handleServer);

        // ---- Gameplay S2C Payloads ----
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
                ShoveEventS2CPayload.TYPE,
                ShoveEventS2CPayload.STREAM_CODEC,
                ShoveEventS2CPayload::handleClient
        );
        registrar.playToClient(
                GiftSyncS2CPayload.TYPE,
                GiftSyncS2CPayload.STREAM_CODEC,
                GiftSyncS2CPayload::handleClient
        );
        registrar.playToClient(
                ViewSyncS2CPayload.TYPE,
                ViewSyncS2CPayload.STREAM_CODEC,
                ViewSyncS2CPayload::handleClient
        );

        // ---- Gameplay C2S Payloads ----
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
                NoteEditPayload.TYPE,
                NoteEditPayload.STREAM_CODEC,
                NoteEditPayload::handleServer
        );
        registrar.playToServer(
                AttackUsePayload.TYPE,
                AttackUsePayload.STREAM_CODEC,
                AttackUsePayload::handleServer
        );
        registrar.playToServer(
                DownedActionPayload.TYPE,
                DownedActionPayload.STREAM_CODEC,
                DownedActionPayload::handleServer
        );
        registrar.playToServer(
                ShoveRequestC2SPayload.TYPE,
                ShoveRequestC2SPayload.STREAM_CODEC,
                ShoveRequestC2SPayload::handleServer
        );
        registrar.playToServer(
                PlayerTradeActionPayload.TYPE,
                PlayerTradeActionPayload.STREAM_CODEC,
                PlayerTradeActionPayload::handleServer
        );
        registrar.playToServer(
                PlayerCommissionActionPayload.TYPE,
                PlayerCommissionActionPayload.STREAM_CODEC,
                PlayerCommissionActionPayload::handleServer
        );
        registrar.playToServer(
                GiftActionC2SPayload.TYPE,
                GiftActionC2SPayload.STREAM_CODEC,
                GiftActionC2SPayload::handleServer
        );
        registrar.playToServer(
                ViewActionC2SPayload.TYPE,
                ViewActionC2SPayload.STREAM_CODEC,
                ViewActionC2SPayload::handleServer
        );
    }
}
