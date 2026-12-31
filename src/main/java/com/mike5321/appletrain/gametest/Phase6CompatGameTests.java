package com.mike5321.appletrain.gametest;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.ModMapEffects;
import com.mike5321.appletrain.block.TelephoneBlock;
import com.mike5321.appletrain.compat.IrisHelper;
import com.mike5321.appletrain.compat.SodiumSceneryHelper;
import com.mike5321.appletrain.compat.TrainVoicePlugin;
import com.mike5321.appletrain.compat.VoiceChatCompat;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.mixin.ModMixinPlugin;
import com.mike5321.appletrain.network.OpenTelephonePayload;
import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.TelephoneExchange;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.MapVariablesState;
import com.mojang.authlib.GameProfile;
import de.maxhenkel.voicechat.api.Group;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

import java.util.List;
import java.util.UUID;

/**
 * Phase 6 ecosystem compatibility GameTest suite:
 * - Conditional Mixin gating matrix across Vanilla, Sodium-only, and Sodium+Iris
 * - Sodium vertex shader GLSL UBO patching & idempotence
 * - Sodium/Iris per-section UBO scrolling math (train anchoring vs scenery band lifting & wrapping)
 * - Simple Voice Chat safe no-op when absent AND live @ForgeVoicechatPlugin / spectator group
 *   isolation when Simple Voice Chat is loaded
 */
@GameTestHolder(AppleTrainMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class Phase6CompatGameTests {
    private static final String SAMPLE_SODIUM_BLOCK_LAYER_VSH = """
            #version 330 core
            #import <sodium:include/fog.glsl>
            #import <sodium:include/chunk_vertex.glsl>
            #import <sodium:include/chunk_matrices.glsl>
            out vec4 v_Color;
            out vec2 v_TexCoord;
            flat out uint v_Material;
            uniform int u_FogShape;
            uniform vec3 u_RegionOffset;
            void main() {
                _vert_init();
                vec3 translation = u_RegionOffset + _get_draw_translation(_draw_id);
                vec3 position = _vert_position + translation;
                gl_Position = u_ProjectionMatrix * u_ModelViewMatrix * vec4(position, 1.0);
                v_Material = _material_params;
            }
            """;

    private Phase6CompatGameTests() {
    }

    @GameTest(template = "empty", batch = "phase6_compat")
    public static void mixinPluginGatingMatrix(GameTestHelper helper) {
        String vanillaScenery = ModMixinPlugin.VANILLA_SCENERY_MIXIN;
        String alwaysOnMixin = "com.mike5321.appletrain.mixin.client.scenery.LevelRendererEffectsMixin";
        List<String> sodiumOnlyMixins = List.of(
                ModMixinPlugin.SODIUM_COMPAT_PACKAGE + "DefaultChunkRendererMixin",
                ModMixinPlugin.SODIUM_COMPAT_PACKAGE + "DefaultShaderInterfaceMixin",
                ModMixinPlugin.SODIUM_COMPAT_PACKAGE + "ShaderLoaderMixin"
        );
        List<String> irisSodiumMixins = List.of(
                ModMixinPlugin.SODIUM_COMPAT_PACKAGE + "SodiumShaderMixin",
                ModMixinPlugin.SODIUM_COMPAT_PACKAGE + "SodiumTransformerMixin"
        );

        // 1. Pure Vanilla (sodium=false, iris=false)
        assertTrue(helper, ModMixinPlugin.shouldApplyMixinForMods(vanillaScenery, false, false),
                "Vanilla scenery mixin must be enabled without Sodium");
        assertTrue(helper, ModMixinPlugin.shouldApplyMixinForMods(alwaysOnMixin, false, false),
                "Always-on LevelRendererEffectsMixin must stay enabled in vanilla");
        for (String mixin : sodiumOnlyMixins) {
            assertFalse(helper, ModMixinPlugin.shouldApplyMixinForMods(mixin, false, false),
                    "Sodium mixin must be disabled without Sodium: " + mixin);
        }
        for (String mixin : irisSodiumMixins) {
            assertFalse(helper, ModMixinPlugin.shouldApplyMixinForMods(mixin, false, false),
                    "Iris+Sodium mixin must be disabled without Sodium/Iris: " + mixin);
        }

        // 2. Sodium only (sodium=true, iris=false)
        assertFalse(helper, ModMixinPlugin.shouldApplyMixinForMods(vanillaScenery, true, false),
                "Vanilla scenery mixin must be disabled when Sodium is loaded");
        assertTrue(helper, ModMixinPlugin.shouldApplyMixinForMods(alwaysOnMixin, true, false),
                "Always-on LevelRendererEffectsMixin must stay enabled with Sodium");
        for (String mixin : sodiumOnlyMixins) {
            assertTrue(helper, ModMixinPlugin.shouldApplyMixinForMods(mixin, true, false),
                    "Sodium-only mixin must be enabled when Sodium is loaded: " + mixin);
        }
        for (String mixin : irisSodiumMixins) {
            assertFalse(helper, ModMixinPlugin.shouldApplyMixinForMods(mixin, true, false),
                    "Iris+Sodium mixin must remain disabled when Iris is absent: " + mixin);
        }

        // 3. Sodium + Iris (sodium=true, iris=true)
        assertFalse(helper, ModMixinPlugin.shouldApplyMixinForMods(vanillaScenery, true, true),
                "Vanilla scenery mixin must be disabled with Sodium + Iris");
        for (String mixin : sodiumOnlyMixins) {
            assertTrue(helper, ModMixinPlugin.shouldApplyMixinForMods(mixin, true, true),
                    "Sodium mixin must be enabled with Sodium + Iris: " + mixin);
        }
        for (String mixin : irisSodiumMixins) {
            assertTrue(helper, ModMixinPlugin.shouldApplyMixinForMods(mixin, true, true),
                    "Iris+Sodium mixin must be enabled with Sodium + Iris: " + mixin);
        }

        // IrisHelper must never crash when Iris is absent on the dedicated/GameTest server
        if (!IrisHelper.isIrisLoaded()) {
            assertFalse(helper, IrisHelper.isIrisShaderPackInUse(),
                    "IrisHelper.isIrisShaderPackInUse() must safely return false when Iris is not loaded");
        }

        helper.succeed();
    }

    @GameTest(template = "empty", batch = "phase6_compat")
    public static void sodiumShaderPatchingAndUboMath(GameTestHelper helper) {
        // 1. Verify Sodium 0.8.x GLSL shader patching & idempotence
        String patched = SodiumSceneryHelper.patchSodiumVertexShader(SAMPLE_SODIUM_BLOCK_LAYER_VSH);
        int structIdx = patched.indexOf(SodiumSceneryHelper.GLSL_STRUCT_DECL);
        int uboIdx = patched.indexOf(SodiumSceneryHelper.GLSL_UBO_DECL);
        int uniformIdx = patched.indexOf("uniform int u_FogShape;");
        int vertInitIdx = patched.indexOf("_vert_init();");
        int offsetStmtIdx = patched.indexOf(SodiumSceneryHelper.GLSL_SODIUM_OFFSET_STMT);
        int positionIdx = patched.indexOf("vec3 position = _vert_position + translation;");

        assertTrue(helper, structIdx >= 0 && uboIdx > structIdx && uboIdx < uniformIdx,
                "Struct and ubo_SectionOffsets must be injected in order before existing uniforms");
        assertTrue(helper, vertInitIdx >= 0 && offsetStmtIdx > vertInitIdx && offsetStmtIdx < positionIdx,
                "Vertex offset statement must be injected after _vert_init() and before position calculation");
        assertTrue(helper, patched.equals(SodiumSceneryHelper.patchSodiumVertexShader(patched)),
                "patchSodiumVertexShader must be idempotent");

        assertTrue(helper, !SodiumSceneryHelper.hidden(64, -112, 0), "Train must remain visible");
        assertTrue(helper, SodiumSceneryHelper.hidden(48, 0, 0), "Underground copies must be hidden");
        assertTrue(helper, SodiumSceneryHelper.hidden(128, -128, 0)
                && SodiumSceneryHelper.hidden(128, 128, 0), "Old backdrop strips must be hidden");

        helper.succeed();
    }

    @GameTest(template = "empty", batch = "phase6_compat")
    public static void voiceChatIntegrationAndFallback(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        if (!VoiceChatCompat.isVoiceChatLoaded()) {
            // Pure vanilla verification: no NoClassDefFoundError when Simple Voice Chat is absent
            assertFalse(helper, VoiceChatCompat.isVoiceChatActive(),
                    "VoiceChatCompat.isVoiceChatActive() must be false when Simple Voice Chat is absent");
            UUID randomId = UUID.randomUUID();
            VoiceChatCompat.addPlayer(randomId);
            VoiceChatCompat.resetPlayer(randomId);
            helper.succeed();
            return;
        }

        // Loaded verification: runs inside a separate inner class so voicechat API classes
        // are only resolved when Simple Voice Chat is actually present on the runtime classpath.
        VoiceChatLoadedVerifier.verifyLiveAndEndToEnd(helper, level);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "telephone")
    public static void telephoneCalls(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        TelephoneExchange exchange = level.getData(ModAttachments.TELEPHONES);
        BlockPos a = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos b = a.east(8);
        var oldA = level.getBlockState(a);
        var oldB = level.getBlockState(b);
        var phone = ModBlocks.TELEPHONE.get().defaultBlockState();
        ServerPlayer caller = null;
        ServerPlayer recipient = null;
        ServerPlayer third = null;
        try {
            level.setBlockAndUpdate(a, phone);
            level.setBlockAndUpdate(b, phone);
            int source = exchange.numberAt(a);
            int target = exchange.numberAt(b);
            helper.assertTrue(source != target, "Each extension must be unique");
            TelephoneExchange saved = new TelephoneExchange(level);
            saved.deserializeNBT(level.registryAccess(), exchange.serializeNBT(level.registryAccess()));
            helper.assertTrue(saved.numberAt(b) == target && saved.numberAt(a) == source, "Directory must persist");

            caller = connectDummyPlayer(level, "PhoneCaller", a.getCenter());
            recipient = connectDummyPlayer(level, "PhoneRecipient", b.getCenter());
            third = connectDummyPlayer(level, "PhoneOther", b.getCenter());
            if (VoiceChatCompat.isVoiceChatLoaded()) {
                VoiceChatLoadedVerifier.connectPhones(caller, recipient, third);
            }
            exchange.dial(caller, source, String.valueOf(target));
            helper.assertFalse(exchange.isBusy(a), "A fabricated dial without a right-click must fail");
            rightClickPhone(caller, a);
            exchange.dial(caller, source, "@PhoneRecipient");
            if (!VoiceChatCompat.isVoiceChatLoaded()) {
                helper.assertFalse(exchange.isBusy(a), "Without Voice Chat neither phone should be occupied");
            } else {
                UUID from = caller.getUUID();
                UUID to = recipient.getUUID();
                helper.assertTrue(exchange.isBusy(a) && exchange.isBusy(b) && level.getBlockState(b).getValue(TelephoneBlock.LIT),
                        "Both phones must be reserved while ringing");
                rightClickPhone(third, b);
                helper.assertFalse(VoiceChatCompat.isCallConnected(from, third.getUUID()), "Named calls cannot be intercepted");
                helper.assertFalse(VoiceChatCompat.isCallConnected(from, to), "No microphone link before pickup");
                rightClickPhone(recipient, b);
                helper.assertTrue(VoiceChatCompat.isCallConnected(from, to) && VoiceChatCompat.isCallConnected(to, from),
                        "Pickup must connect both directions");
                rightClickPhone(third, b);
                helper.assertTrue(VoiceChatCompat.isCallConnected(from, to), "A bystander cannot hang up");
                for (int i = 0; i < 10; i++) {
                    exchange.tick();
                }
                helper.assertTrue(VoiceChatCompat.isCallConnected(from, to), "Call stays connected near the phones");
                rightClickPhone(caller, a);
                helper.assertFalse(exchange.isBusy(b) || VoiceChatCompat.isCallConnected(to, from), "Hangup releases both ends");

                rightClickPhone(caller, a);
                exchange.dial(caller, source, String.valueOf(target));
                rightClickPhone(third, b);
                helper.assertTrue(VoiceChatCompat.isCallConnected(from, third.getUUID()), "Anyone may answer an extension");
                third.teleportTo(a.getX(), a.getY(), a.getZ());
                exchange.tick();
                helper.assertFalse(exchange.isBusy(a) || VoiceChatCompat.isCallConnected(from, third.getUUID()), "Walking away disconnects");

                rightClickPhone(caller, a);
                exchange.dial(caller, source, String.valueOf(target));
                recipient.setShiftKeyDown(true);
                rightClickPhone(recipient, b);
                recipient.setShiftKeyDown(false);
                helper.assertFalse(exchange.isBusy(a) || VoiceChatCompat.isCallConnected(from, to), "Declining never connects");

                rightClickPhone(caller, a);
                exchange.dial(caller, source, String.valueOf(target));
                for (int i = 0; i < 599; i++) {
                    exchange.tick();
                }
                helper.assertTrue(exchange.isBusy(b), "Ringing lasts for 30 seconds");
                exchange.tick();
                helper.assertFalse(exchange.isBusy(b), "Unanswered calls time out");
                rightClickPhone(caller, a);
                exchange.dial(caller, source, String.valueOf(target));
                rightClickPhone(recipient, b);
                helper.assertTrue(VoiceChatCompat.isCallConnected(from, to), "Phone can be dialed again after timeout");
                level.removeBlock(b, false);
                helper.assertFalse(VoiceChatCompat.isCallConnected(from, to) || exchange.isBusy(a), "Breaking a phone disconnects");
            }
        } finally {
            exchange.reset();
            level.setBlockAndUpdate(a, oldA);
            level.setBlockAndUpdate(b, oldB);
            if (caller != null) level.getServer().getPlayerList().remove(caller);
            if (recipient != null) level.getServer().getPlayerList().remove(recipient);
            if (third != null) level.getServer().getPlayerList().remove(third);
        }
        helper.succeed();
    }

    private static void rightClickPhone(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        level.getBlockState(pos).useWithoutItem(level, player, new BlockHitResult(pos.getCenter(), Direction.UP, pos, false));
    }

    static ServerPlayer connectDummyPlayer(ServerLevel level, String name, Vec3 pos) {
        CommonListenerCookie cookie = new CommonListenerCookie(
                new GameProfile(UUID.randomUUID(), name),
                0,
                ClientInformation.createDefault(),
                false,
                ConnectionType.NEOFORGE
        );
        ServerPlayer player = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(connection);
        ChannelAttributes.setConnectionType(connection, ConnectionType.NEOFORGE);
        ChannelAttributes.getOrCreateAdHocChannels(connection).addAll(java.util.Set.of(
                com.mike5321.appletrain.state.sync.SyncWorldStatePayload.TYPE.id(),
                com.mike5321.appletrain.state.sync.SyncPlayerStatePayload.TYPE.id(),
                com.mike5321.appletrain.state.sync.SyncServerConfigPayload.TYPE.id(),
                com.mike5321.appletrain.network.ShootMuzzleS2CPayload.TYPE.id(),
                com.mike5321.appletrain.network.PoisonOverlayPayload.TYPE.id(),
                com.mike5321.appletrain.network.GunDropPayload.TYPE.id(),
                com.mike5321.appletrain.network.AnnounceWelcomePayload.TYPE.id(),
                com.mike5321.appletrain.network.LuggagePayload.TYPE.id(),
                OpenTelephonePayload.TYPE.id(),
                com.mike5321.appletrain.network.TrunkView.TYPE.id(),
                com.mike5321.appletrain.network.AnnounceEndingPayload.TYPE.id()
        ));
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.ADVENTURE);
        player.teleportTo(pos.x, pos.y, pos.z);
        return player;
    }

    private static final class VoiceChatLoadedVerifier {
        private static void connectPhones(ServerPlayer... players) {
            // SVC supports simulating connected clients for players without a real voice socket.
            for (ServerPlayer player : players) {
                TrainVoicePlugin.SERVER_API.getConnectionOf(player.getUUID()).setConnected(true);
            }
        }

        private static void verifyLiveAndEndToEnd(GameTestHelper helper, ServerLevel level) {
            // 1. Verify NeoForge Simple Voice Chat discovered @ForgeVoicechatPlugin TrainVoicePlugin
            //    and delivered VoicechatServerStartedEvent.
            assertTrue(helper, VoiceChatCompat.isVoiceChatActive(),
                    "TrainVoicePlugin must be discovered by Simple Voice Chat and receive VoicechatServerStartedEvent");
            VoicechatServerApi realApi = TrainVoicePlugin.SERVER_API;
            assertTrue(helper, realApi != null, "TrainVoicePlugin.SERVER_API must be populated");

            // 2. Verify real Simple Voice Chat API builds the hidden persistent ISOLATED 'Train Spectators' group
            Group realGroup = TrainVoicePlugin.getOrCreateSpectatorGroup(realApi);
            assertTrue(helper, realGroup != null, "Spectator voice group must be created by real SVC API");
            assertTrue(helper, TrainVoicePlugin.SPECTATOR_GROUP_NAME.equals(realGroup.getName()),
                    "Spectator voice group name must be 'Train Spectators'");
            assertTrue(helper, TrainVoicePlugin.GROUP_ID.equals(realGroup.getId()),
                    "Spectator voice group ID must match TrainVoicePlugin.GROUP_ID");
            assertTrue(helper, realGroup.isHidden(), "Spectator voice group must be hidden");
            assertTrue(helper, realGroup.isPersistent(), "Spectator voice group must be persistent");
            assertTrue(helper, realGroup.getType() == Group.Type.ISOLATED, "Spectator voice group must be ISOLATED");

            // 3. Real end-to-end verification through GameFunctions (initializeGame -> killPlayer -> finalizeGame)
            //    inspecting Simple Voice Chat's live PlayerStateManager VoicechatConnection instances.
            GameState gameState = level.getData(ModAttachments.GAME_STATE);
            MapVariablesState mapVars = level.getData(ModAttachments.MAP_VARIABLES);
            var savedMap = mapVars.serializeNBT(level.registryAccess());
            java.util.List<ServerPlayer> readyPlayers = new java.util.ArrayList<>();
            ServerPlayer nonReadySpectator = null;
            try {
                mapVars.setReadyArea(new AABB(-10, 50, -10, 10, 80, 10));
                for (int i = 0; i < 6; i++) {
                    readyPlayers.add(connectDummyPlayer(level, "P6VoiceReady" + i, new Vec3(i, 64, 0)));
                }
                ServerPlayer readyA = readyPlayers.get(0);
                ServerPlayer readyB = readyPlayers.get(1);
                nonReadySpectator = connectDummyPlayer(level, "P6VoiceSpec", new Vec3(50, 64, 50));

                VoicechatConnection initialConnA = realApi.getConnectionOf(readyA.getUUID());
                assertTrue(helper, initialConnA != null
                                && realApi.getConnectionOf(readyB.getUUID()) != null
                                && realApi.getConnectionOf(nonReadySpectator.getUUID()) != null,
                        "Simple Voice Chat must register live VoicechatConnection entries for connected players");

                // Pre-place readyA in spectator group to verify round start removes stale group assignment
                initialConnA.setGroup(realGroup);
                Group preGroupA = realApi.getConnectionOf(readyA.getUUID()).getGroup();
                assertTrue(helper, preGroupA != null && TrainVoicePlugin.GROUP_ID.equals(preGroupA.getId()),
                        "Precondition: readyA starts in spectator group");

                // Initialize a round: ready players must be removed from spectator group; non-ready isolated
                var template = helper.absolutePos(new net.minecraft.core.BlockPos(1, 1, 1));
                mapVars.setResetTemplateArea(new AABB(template.getCenter(), template.getCenter()));
                mapVars.setResetPasteOffset(new net.minecraft.core.Vec3i(2, 0, 0));
                mapVars.setPlayArea(new AABB(template.east(2)));
                GameFunctions.startGame(level, ModGameModes.MURDER, ModMapEffects.HARPY_EXPRESS_DAY, 1200);
                GameFunctions.initializeGame(level);
                assertTrue(helper, gameState.isRunning(), "Voice test round must be active");

                assertTrue(helper, realApi.getConnectionOf(readyA.getUUID()).getGroup() == null,
                        "Ready player A must be removed from spectator voice group on round start");
                assertTrue(helper, realApi.getConnectionOf(readyB.getUUID()).getGroup() == null,
                        "Ready player B must have no spectator voice group on round start");
                Group specGroupAfterInit = realApi.getConnectionOf(nonReadySpectator.getUUID()).getGroup();
                assertTrue(helper, specGroupAfterInit != null
                                && TrainVoicePlugin.GROUP_ID.equals(specGroupAfterInit.getId())
                                && specGroupAfterInit.getType() == Group.Type.ISOLATED
                                && TrainVoicePlugin.SPECTATOR_GROUP_NAME.equals(specGroupAfterInit.getName()),
                        "Non-ready spectator must be placed into 'Train Spectators' group on round start");

                // Down readyA first: must NOT join spectator group (can still hear others), while outgoing mic is muted
                GameFunctions.killPlayer(readyA, true, readyB);
                assertTrue(helper, GameFunctions.isPlayerDowned(readyA), "First hit must down readyA");
                assertTrue(helper, realApi.getConnectionOf(readyA.getUUID()).getGroup() == null,
                        "Downed player must remain out of spectator voice group so they can still hear nearby players");
                assertTrue(helper, TrainVoicePlugin.shouldMuteOutgoingVoice(readyA)
                                && !TrainVoicePlugin.shouldMuteOutgoingVoice(readyB),
                        "Downed player outgoing microphone must be muted while standing players can speak");

                // Finish readyA: must automatically join hidden 'Train Spectators' voice group
                GameFunctions.killPlayer(readyA, false, readyB);
                Group groupAAfterKill = realApi.getConnectionOf(readyA.getUUID()).getGroup();
                assertTrue(helper, groupAAfterKill != null
                                && TrainVoicePlugin.GROUP_ID.equals(groupAAfterKill.getId())
                                && groupAAfterKill.isHidden()
                                && groupAAfterKill.getType() == Group.Type.ISOLATED,
                        "Killed player must be placed into hidden 'Train Spectators' voice group");

                realApi.getConnectionOf(readyA.getUUID()).setGroup(null);
                assertTrue(helper, realApi.getConnectionOf(readyA.getUUID()).isInGroup(),
                        "Spectators cannot leave the isolated group during play");
                realApi.getConnectionOf(readyB.getUUID()).setGroup(realGroup);
                assertTrue(helper, realApi.getConnectionOf(readyB.getUUID()).getGroup() == null,
                        "A living player cannot join the spectators during play");

                // Finalize round: all players must be removed from spectator voice group
                GameFunctions.finalizeGame(level);
                assertTrue(helper, realApi.getConnectionOf(readyA.getUUID()).getGroup() == null,
                        "Killed player must be removed from spectator voice group when round ends");
                assertTrue(helper, realApi.getConnectionOf(nonReadySpectator.getUUID()).getGroup() == null,
                        "Non-ready spectator must be removed from spectator voice group when round ends");
            } finally {
                gameState.cancelPendingMapReset();
                mapVars.deserializeNBT(level.registryAccess(), savedMap);
                for (ServerPlayer p : readyPlayers) {
                    if (p != null && !p.isRemoved()) {
                        level.getServer().getPlayerList().remove(p);
                    }
                }
                if (nonReadySpectator != null && !nonReadySpectator.isRemoved()) {
                    level.getServer().getPlayerList().remove(nonReadySpectator);
                }
            }
        }
    }

    private static void assertTrue(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static void assertFalse(GameTestHelper helper, boolean condition, String message) {
        if (condition) {
            helper.fail(message);
        }
    }

    private static void assertFloatNear(GameTestHelper helper, float actual, float expected, float epsilon, String message) {
        if (Math.abs(actual - expected) > epsilon) {
            helper.fail(message + " (expected=" + expected + ", actual=" + actual + ")");
        }
    }
}
