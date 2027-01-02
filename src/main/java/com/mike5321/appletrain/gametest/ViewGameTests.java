package com.mike5321.appletrain.gametest;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.ModMapEffects;
import com.mike5321.appletrain.game.ColdExposure;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.game.PlayerStaminaAccess;
import com.mike5321.appletrain.game.gift.PlayerGiftService;
import com.mike5321.appletrain.game.story.JourneyState;
import com.mike5321.appletrain.game.story.StoryBook;
import com.mike5321.appletrain.game.view.PlayerViewService;
import com.mike5321.appletrain.gametest.Phase5MultiplayerGameTests.TestClient;
import com.mike5321.appletrain.network.GiftSyncS2CPayload;
import com.mike5321.appletrain.network.PlayerInspectionView;
import com.mike5321.appletrain.network.PresentationView;
import com.mike5321.appletrain.network.ViewSyncS2CPayload;
import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * End-to-end NeoForge GameTest verification for Hold-F {@code RootSlot.VIEW} (Inspect &amp; Present):
 * - Passive inspection of public occupation badge, sanitized held items (hiding held notes and poison),
 *   and qualitative physiological states (shivering, breathless panting, post-revive weakness)
 * - Darkness masking via {@link PlayerViewService#hasEnoughLight} ensuring zero unauthorized payload fields
 * - Active face-to-face presentation of passenger calling cards, letters, handwritten notes, and
 *   Baiyu proof props (e.g. 无尾鱼船票, 七分钟扣薪单) without transferring ownership
 * - Immediate view revocation upon moving &gt; 5 blocks apart, obstructing line-of-sight, or retracting
 */
@GameTestHolder(AppleTrainMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ViewGameTests {
    private ViewGameTests() {
    }

    private static TestClient connect(ServerLevel level, String name, Vec3 pos) {
        TestClient client = Phase5MultiplayerGameTests.connectTestClient(level, UUID.randomUUID(), name, pos, GameType.ADVENTURE);
        ChannelAttributes.getOrCreateAdHocChannels(client.player().connection.getConnection())
                .addAll(Set.of(GiftSyncS2CPayload.TYPE.id(), ViewSyncS2CPayload.TYPE.id()));
        return client;
    }

    private static void resetWorld(ServerLevel level) {
        PlayerGiftService.reset(level);
        PlayerViewService.reset(level);
        GameState game = level.getData(ModAttachments.GAME_STATE);
        game.setGameMode(ModGameModes.BAIYU);
        game.clearRoleMap();
        game.setGameStatus(GameState.GameStatus.INACTIVE);
        game.setFade(0);
        level.getData(ModAttachments.GAME_TIME).setTime(0);
    }

    private static int findPropSlot(ServerPlayer p, String nameContains) {
        var inv = p.getInventory();
        for (int i = 0; i < 9; i++) {
            ItemStack s = inv.getItem(i);
            if (s.is(ModItems.STORY_PROP.get()) && s.getHoverName().getString().contains(nameContains)) {
                return i;
            }
        }
        return -1;
    }

    private static int findPurseSlot(ServerPlayer p) {
        var inv = p.getInventory();
        for (int i = 0; i < 9; i++) {
            if (inv.getItem(i).is(ModItems.STORY_PURSE.get())) {
                return i;
            }
        }
        return -1;
    }

    private static void holdOwnProp(ServerPlayer p) {
        var inv = p.getInventory();
        for (int i = 0; i < 9; i++) {
            if (inv.getItem(i).is(ModItems.STORY_PROP.get())) {
                inv.selected = i;
                return;
            }
        }
    }

    private static void openFirstStepsAndMeet(GameTestHelper helper, JourneyState trip, Map<Integer, ServerPlayer> cast) {
        for (var p : cast.values()) {
            holdOwnProp(p);
            String firstCmd = trip.view(p.getUUID()).getCompound("case").getString("cmd0");
            helper.assertTrue(!firstCmd.isEmpty() && trip.act(p, firstCmd), "First step for " + trip.card(p.getUUID()).job());
        }
        List<ServerPlayer> list = new ArrayList<>(cast.values());
        for (int i = 0; i < list.size(); i++) {
            for (int j = i + 1; j < list.size(); j++) {
                trip.meet(list.get(i), list.get(j), false);
                trip.meet(list.get(j), list.get(i), false);
            }
        }
    }

    @GameTest(template = "empty", batch = "view_inspect")
    public static void passiveInspectionPhysiologyPrivacyAndDarknessMasking(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<TestClient> clients = new ArrayList<>();
        List<BlockPos> placedBlocks = new ArrayList<>();
        try {
            resetWorld(level);
            long prevDayTime = level.getDayTime();
            level.setDayTime(6000L); // Daytime sky light = 15 in open air

            BlockPos origin = helper.absolutePos(new BlockPos(4, 2, 4));
            // Solid floor under test players
            for (int dx = -3; dx <= 5; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    BlockPos floor = origin.offset(dx, -1, dz);
                    level.setBlock(floor, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
                    placedBlocks.add(floor);
                }
            }

            Vec3 p0 = new Vec3(origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5);
            Vec3 p1 = new Vec3(origin.getX() + 2.5, origin.getY(), origin.getZ() + 0.5);
            Vec3 p2 = new Vec3(origin.getX() + 2.5, origin.getY(), origin.getZ() + 2.0);
            clients.add(connect(level, "ViewC07_0", p0));
            clients.add(connect(level, "ViewC07_1", p1));
            clients.add(connect(level, "ViewC07_2", p2));

            List<ServerPlayer> players = clients.stream().map(TestClient::player).toList();
            GameState game = level.getData(ModAttachments.GAME_STATE);
            var time = level.getData(ModAttachments.GAME_TIME);
            JourneyState trip = level.getData(ModAttachments.JOURNEY);

            // Rehearsal C07: 七分钟的差额 (22 校钟员, 23 退役司机, 24 理赔员 holding 七分钟扣薪单)
            trip.requestRehearsal(new StoryBook.Rehearsal(2, 7));
            game.setMapEffect(ModMapEffects.HARPY_EXPRESS_DAY);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            time.setTime(12000);
            ModGameModes.BAIYU.initializeGame(level, game, players);

            Map<Integer, ServerPlayer> cast = new TreeMap<>();
            Map<ServerPlayer, TestClient> byPlayer = new java.util.HashMap<>();
            for (TestClient c : clients) {
                cast.put(trip.card(c.player().getUUID()).id(), c.player());
                byPlayer.put(c.player(), c);
            }

            ServerPlayer driver = cast.get(23);
            ServerPlayer adjuster = cast.get(24);
            driver.teleportTo(p0.x, p0.y, p0.z);
            adjuster.teleportTo(p1.x, p1.y, p1.z);
            holdOwnProp(adjuster);

            helper.assertTrue(PlayerViewService.hasEnoughLight(driver), "Open daytime platform must have enough light");

            // 1. Lit passive inspection shows public badge + sanitized prop, no private ledger CUSTOM_DATA
            TestClient driverClient = byPlayer.get(driver);
            driverClient.clearOutbound();
            helper.assertTrue(PlayerViewService.openInspection(driver, adjuster).success(), "Open inspection should succeed");
            List<ViewSyncS2CPayload> syncs = driverClient.drainPayloads().stream()
                    .filter(p -> p instanceof ViewSyncS2CPayload)
                    .map(p -> (ViewSyncS2CPayload) p)
                    .toList();
            helper.assertTrue(!syncs.isEmpty() && syncs.getLast().inspection() != null, "Must receive ViewSyncS2CPayload");
            PlayerInspectionView snap = syncs.getLast().inspection();
            helper.assertTrue(snap.lit(), "Lit snapshot must be marked lit");
            helper.assertTrue(snap.roleBadge().contains("理赔员") && snap.roleBadge().contains("祁衡"),
                    "Passive inspection must expose public occupation badge, got: " + snap.roleBadge());
            helper.assertTrue(snap.mainHand().getHoverName().getString().contains("七分钟扣薪单"),
                    "Passive inspection must show held 七分钟扣薪单");
            helper.assertTrue(snap.mainHand().get(DataComponents.CUSTOM_DATA) == null
                            && snap.mainHand().get(DataComponents.LORE) == null,
                    "Passive inspection must strip private ledger CUSTOM_DATA and LORE");

            // 2. Hidden Note & Poison privacy in passive inspection
            int emptySlot = 5;
            ItemStack secretNote = new ItemStack(ModItems.NOTE.get());
            adjuster.getData(ModAttachments.PLAYER_NOTE).setNote("机密暗语", "不可外泄", "", "");
            adjuster.getInventory().setItem(emptySlot, secretNote);
            adjuster.getInventory().selected = emptySlot;
            PlayerInspectionView noteSnap = PlayerViewService.buildInspection(driver, adjuster);
            helper.assertTrue(noteSnap.mainHand().isEmpty(),
                    "Held NoteItem is invisible in hand and must appear empty-handed in passive inspection");

            ItemStack poisonedDrink = new ItemStack(ModItems.MARTINI.get());
            poisonedDrink.set(ModDataComponents.POISONER.get(), adjuster.getStringUUID());
            adjuster.getInventory().setItem(emptySlot, poisonedDrink);
            PlayerInspectionView drinkSnap = PlayerViewService.buildInspection(driver, adjuster);
            helper.assertTrue(drinkSnap.mainHand().is(ModItems.MARTINI.get())
                            && drinkSnap.mainHand().get(ModDataComponents.POISONER.get()) == null,
                    "Passive inspection must strip hidden POISONER component from held drinks");
            adjuster.getInventory().setItem(emptySlot, ItemStack.EMPTY);
            holdOwnProp(adjuster);

            // 3. Physiological states: shivering, breathless exhaustion, and post-revive weakness
            adjuster.getData(ModAttachments.PLAYER_VARS).setCold(ColdExposure.SHIVER + 6f, false);
            ((PlayerStaminaAccess) adjuster).appletrain$setStaminaTicks(8f);
            PlayerInspectionView stressedSnap = PlayerViewService.buildInspection(driver, adjuster);
            boolean sawShiver = stressedSnap.cues().stream().anyMatch(c -> c.tag().contains("寒冷发抖"));
            boolean sawPant = stressedSnap.cues().stream().anyMatch(c -> c.tag().contains("力竭气喘"));
            helper.assertTrue(sawShiver && sawPant,
                    "Passive inspection must report shivering and breathless panting cues, got: " + stressedSnap.cues());

            // Put adjuster through downed -> barehanded rescue -> rising -> WEAK phase
            GameplayHooks.killPlayer(adjuster, true, null, GameConstants.DeathReasons.HYPOTHERMIA);
            PlayerDownedState driverDowned = driver.getData(ModAttachments.PLAYER_DOWNED);
            PlayerDownedState adjusterDowned = adjuster.getData(ModAttachments.PLAYER_DOWNED);
            helper.assertTrue(PlayerDownedState.startRescue(driver, adjuster), "Driver starts reviving adjuster");
            for (int t = 0; t < GameConstants.RESCUE_NORMAL_TICKS + GameConstants.RESCUE_RISE_TICKS; t++) {
                driverDowned.serverTick();
                adjusterDowned.serverTick();
            }
            helper.assertTrue(adjusterDowned.isWeak(), "Adjuster must be in post-revive WEAK state");
            PlayerInspectionView weakSnap = PlayerViewService.buildInspection(driver, adjuster);
            boolean sawWeak = weakSnap.cues().stream().anyMatch(c -> c.tag().contains("初醒"));
            helper.assertTrue(sawWeak, "Passive inspection must report post-revive weakness, got: " + weakSnap.cues());

            // Clear WEAK so normal standing interactions work for darkness test
            for (int t = 0; t < GameConstants.RESCUE_WEAKNESS_TICKS + 2; t++) {
                adjusterDowned.serverTick();
            }

            // 4. Darkness masking: enclose both players inside an unlit opaque stone chamber
            for (int dx = -1; dx <= 3; dx++) {
                for (int dy = 0; dy <= 3; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        boolean shell = dx == -1 || dx == 3 || dy == 3 || dz == -1 || dz == 1;
                        if (shell) {
                            BlockPos wall = origin.offset(dx, dy, dz);
                            level.setBlock(wall, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
                            placedBlocks.add(wall);
                        }
                    }
                }
            }

            helper.startSequence().thenWaitUntil(() -> {
                level.getChunkSource().getLightEngine().tryScheduleUpdate();
                helper.assertFalse(PlayerViewService.hasEnoughLight(driver),
                        "Enclosed unlit chamber must drop light below RoleNameRenderer.hasEnoughLight threshold");
            }).thenExecute(() -> {
                try {
                    PlayerInspectionView darkSnap = PlayerViewService.buildInspection(driver, adjuster);
                    helper.assertTrue(!darkSnap.lit()
                                    && darkSnap.displayName().isEmpty()
                                    && darkSnap.roleBadge().isEmpty()
                                    && darkSnap.mainHand().isEmpty()
                                    && darkSnap.cues().isEmpty(),
                            "Darkness must mask all identity, badge, held-item, and physiological fields on the server");
                } finally {
                    for (BlockPos pos : placedBlocks) {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                    }
                    placedBlocks.clear();
                    Phase5MultiplayerGameTests.disconnectTestClients(level, clients);
                    resetWorld(level);
                    level.setDayTime(prevDayTime);
                }
            }).thenSucceed();
        } catch (RuntimeException | Error ex) {
            for (BlockPos pos : placedBlocks) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
            Phase5MultiplayerGameTests.disconnectTestClients(level, clients);
            resetWorld(level);
            throw ex;
        }
    }

    @GameTest(template = "empty", batch = "view_present")
    public static void activePresentationStoryProofsOwnershipAndImmediateRevocation(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<TestClient> clients = new ArrayList<>();
        List<BlockPos> placedBlocks = new ArrayList<>();
        try {
            resetWorld(level);
            BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
            Vec3 base = new Vec3(origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5);
            for (int i = 0; i < 4; i++) {
                clients.add(connect(level, "ViewB02_" + i, base.add(i * 0.6, 0, 0)));
            }

            List<ServerPlayer> players = clients.stream().map(TestClient::player).toList();
            GameState game = level.getData(ModAttachments.GAME_STATE);
            var time = level.getData(ModAttachments.GAME_TIME);
            JourneyState trip = level.getData(ModAttachments.JOURNEY);

            // Rehearsal B02: 船票背面 (5 渡船女掌舵, 6 船匠, 7 码头代售员 holding 无尾鱼船票, 8 航运律师)
            trip.requestRehearsal(new StoryBook.Rehearsal(1, 2));
            game.setMapEffect(ModMapEffects.HARPY_EXPRESS_DAY);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            time.setTime(12000);
            ModGameModes.BAIYU.initializeGame(level, game, players);

            Map<Integer, ServerPlayer> cast = new TreeMap<>();
            Map<ServerPlayer, TestClient> byPlayer = new java.util.HashMap<>();
            for (TestClient c : clients) {
                cast.put(trip.card(c.player().getUUID()).id(), c.player());
                byPlayer.put(c.player(), c);
            }
            openFirstStepsAndMeet(helper, trip, cast);

            ServerPlayer helmswoman = cast.get(5);
            ServerPlayer boatwright = cast.get(6);
            ServerPlayer clerk = cast.get(7);

            // Transfer 无尾鱼船票 from clerk (7) to helmswoman (5) so she holds the proof prop
            JourneyState.GiftOutcome handoff = trip.initiateStoryGift(clerk, helmswoman, "B02_7b_1");
            helper.assertTrue(handoff.success(), "Clerk initiates ticket handoff: " + handoff.message());
            String billToken = trip.view(helmswoman.getUUID()).getCompound("wallet").getString("bill");
            helper.assertTrue(trip.respondStoryGift(helmswoman, clerk, billToken, true).success(),
                    "Helmswoman signs for 无尾鱼船票");

            // Verify helmswoman's story projection flags 无尾鱼船票 as a proof prop for boatwright
            CompoundTag helmsView = trip.view(helmswoman.getUUID());
            ListTag presentableProps = helmsView.getList("presentableProps", Tag.TAG_COMPOUND);
            boolean markedAsProof = false;
            for (int i = 0; i < presentableProps.size(); i++) {
                CompoundTag p = presentableProps.getCompound(i);
                if ("无尾鱼船票".equals(p.getString("name"))) {
                    markedAsProof = p.getString("proofTitles").contains("接船清偿泊位费")
                            && p.getString("proofTitles").contains("合伙分摊泊位费");
                }
            }
            helper.assertTrue(markedAsProof, "Helmswoman view must mark 无尾鱼船票 as proof for B02 boat settlement");

            // Position helmswoman & boatwright 2.5 blocks apart with clear LOS
            helmswoman.teleportTo(base.x, base.y, base.z);
            boatwright.teleportTo(base.x + 2.5, base.y, base.z);

            // Purse must be rejected from active presentation
            int purseSlot = findPurseSlot(helmswoman);
            helper.assertTrue(purseSlot >= 0 && !PlayerViewService.presentSlot(helmswoman, boatwright, purseSlot).success(),
                    "Presenting Baiyu purse must be rejected to protect private coin balance");

            // 1. Present 无尾鱼船票 face-to-face without transferring ownership
            int ticketSlot = findPropSlot(helmswoman, "无尾鱼船票");
            helper.assertTrue(ticketSlot >= 0, "Helmswoman must hold 无尾鱼船票 in hotbar");
            TestClient boatwrightClient = byPlayer.get(boatwright);
            boatwrightClient.clearOutbound();

            PlayerViewService.Outcome presentTicket = PlayerViewService.presentSlot(helmswoman, boatwright, ticketSlot);
            helper.assertTrue(presentTicket.success(), "Presenting 无尾鱼船票 must succeed: " + presentTicket.message());
            helper.assertTrue(PlayerViewService.activeSessionCount(level) == 1, "One active presentation session expected");

            List<ViewSyncS2CPayload> audiencePayloads = boatwrightClient.drainPayloads().stream()
                    .filter(p -> p instanceof ViewSyncS2CPayload)
                    .map(p -> (ViewSyncS2CPayload) p)
                    .toList();
            helper.assertTrue(!audiencePayloads.isEmpty(), "Boatwright must receive ViewSyncS2CPayload");
            List<PresentationView> incomingViews = audiencePayloads.getLast().presentations();
            helper.assertTrue(incomingViews.size() == 1 && incomingViews.getFirst().incoming(),
                    "Boatwright must see exactly one incoming presentation");
            PresentationView pv = incomingViews.getFirst();
            helper.assertTrue(pv.kind() == PresentationView.KIND_STORY_PROP
                            && "剧情证明物".equals(pv.categoryTag())
                            && "无尾鱼船票".equals(pv.title())
                            && pv.lines().stream().anyMatch(l -> l.contains("接船清偿泊位费")),
                    "Boatwright presentation view must identify 无尾鱼船票 as verified story proof, got: " + pv);

            // Ownership conservation: helmswoman keeps ticket, boatwright does not gain it
            helper.assertTrue(findPropSlot(helmswoman, "无尾鱼船票") == ticketSlot,
                    "Presenting 无尾鱼船票 must NOT transfer ownership out of helmswoman's slot");
            helper.assertTrue(findPropSlot(boatwright, "无尾鱼船票") < 0,
                    "Boatwright must NOT receive physical ownership of presented ticket");

            // 2. Calling card, handwritten note, and letter presentations
            PlayerViewService.Outcome cardOut = PlayerViewService.presentCard(helmswoman, boatwright);
            helper.assertTrue(cardOut.success(), "Presenting passenger calling card must succeed");
            List<ViewSyncS2CPayload> cardSyncs = boatwrightClient.drainPayloads().stream()
                    .filter(p -> p instanceof ViewSyncS2CPayload)
                    .map(p -> (ViewSyncS2CPayload) p)
                    .toList();
            PresentationView cardView = cardSyncs.getLast().presentations().getFirst();
            String privateTask = trip.view(helmswoman.getUUID()).getString("task");
            helper.assertTrue(cardView.kind() == PresentationView.KIND_CARD
                            && cardView.title().contains("渡船女掌舵")
                            && cardView.lines().stream().noneMatch(l -> l.equals(privateTask)),
                    "Calling card must expose public identity without leaking private wish text");

            int noteSlot = 6;
            helmswoman.getInventory().setItem(noteSlot, new ItemStack(ModItems.NOTE.get()));
            helmswoman.getData(ModAttachments.PLAYER_NOTE).reset();
            helper.assertFalse(PlayerViewService.presentSlot(helmswoman, boatwright, noteSlot).success(),
                    "Blank unwritten note must not be presentable");
            helmswoman.getData(ModAttachments.PLAYER_NOTE).setNote("两短一长", "雁尾码头见", "", "");
            helper.assertTrue(PlayerViewService.presentSlot(helmswoman, boatwright, noteSlot).success(),
                    "Written note must be presentable face-to-face");
            helper.assertTrue(helmswoman.getInventory().getItem(noteSlot).getCount() == 1,
                    "Presenting note must not consume NoteItem");

            int letterSlot = 7;
            ItemStack letter = new ItemStack(ModItems.LETTER.get());
            letter.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("雾港航运通知函"))));
            helmswoman.getInventory().setItem(letterSlot, letter);
            boatwrightClient.clearOutbound();
            helper.assertTrue(PlayerViewService.presentSlot(helmswoman, boatwright, letterSlot).success(),
                    "Presenting letter must succeed");
            PresentationView letterView = boatwrightClient.drainPayloads().stream()
                    .filter(p -> p instanceof ViewSyncS2CPayload)
                    .map(p -> (ViewSyncS2CPayload) p)
                    .reduce((a, b) -> b).orElseThrow()
                    .presentations().getFirst();
            helper.assertTrue(letterView.kind() == PresentationView.KIND_LETTER
                            && letterView.lines().stream().anyMatch(l -> l.contains("雾港航运通知函")),
                    "Audience must see letter lore contents");

            // 3. Immediate revocation upon moving > 5 blocks apart
            boatwrightClient.clearOutbound();
            boatwright.teleportTo(base.x + 5.6, base.y, base.z);
            PlayerViewService.tick(level);
            helper.assertTrue(PlayerViewService.activeSessionCount(level) == 0,
                    "Moving beyond 5 blocks must immediately revoke active presentation");
            ViewSyncS2CPayload distRevoke = boatwrightClient.drainPayloads().stream()
                    .filter(p -> p instanceof ViewSyncS2CPayload)
                    .map(p -> (ViewSyncS2CPayload) p)
                    .reduce((a, b) -> b).orElse(null);
            helper.assertTrue(distRevoke != null && distRevoke.presentations().isEmpty(),
                    "Audience client must immediately receive empty presentation list when > 5 blocks");

            // 4. Immediate revocation upon obstructing line-of-sight with an opaque wall
            boatwright.teleportTo(base.x + 3.0, base.y, base.z);
            helper.assertTrue(PlayerViewService.presentSlot(helmswoman, boatwright, ticketSlot).success(),
                    "Re-presenting ticket within 3 blocks with clear LOS must succeed");
            helper.assertTrue(PlayerViewService.activeSessionCount(level) == 1, "Session active before wall");
            boatwrightClient.clearOutbound();

            for (int dy = 0; dy <= 2; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos wall = BlockPos.containing(base.x + 1.5, base.y + dy, base.z + dz);
                    level.setBlock(wall, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
                    placedBlocks.add(wall);
                }
            }
            PlayerViewService.tick(level);
            helper.assertTrue(PlayerViewService.activeSessionCount(level) == 0,
                    "Blocking line of sight must immediately revoke active presentation");
            ViewSyncS2CPayload losRevoke = boatwrightClient.drainPayloads().stream()
                    .filter(p -> p instanceof ViewSyncS2CPayload)
                    .map(p -> (ViewSyncS2CPayload) p)
                    .reduce((a, b) -> b).orElse(null);
            helper.assertTrue(losRevoke != null && losRevoke.presentations().isEmpty(),
                    "Audience client must immediately clear presentation view when LOS is blocked");

            // Clear wall and verify manual retract also revokes cleanly
            for (BlockPos pos : placedBlocks) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
            placedBlocks.clear();
            helper.assertTrue(PlayerViewService.presentCard(helmswoman, boatwright).success(), "Re-present card");
            helper.assertTrue(PlayerViewService.retract(helmswoman).success()
                            && PlayerViewService.activeSessionCount(level) == 0,
                    "Manual retract must immediately close active presentation");

            helper.succeed();
        } finally {
            for (BlockPos pos : placedBlocks) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
            Phase5MultiplayerGameTests.disconnectTestClients(level, clients);
            resetWorld(level);
        }
    }
}
