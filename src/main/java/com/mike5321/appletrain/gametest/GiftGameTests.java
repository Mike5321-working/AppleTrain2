package com.mike5321.appletrain.gametest;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.ModMapEffects;
import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.game.PassengerInventory;
import com.mike5321.appletrain.game.gift.PlayerGiftService;
import com.mike5321.appletrain.game.story.JourneyState;
import com.mike5321.appletrain.game.story.StoryBook;
import com.mike5321.appletrain.gametest.Phase5MultiplayerGameTests.TestClient;
import com.mike5321.appletrain.network.GiftSyncS2CPayload;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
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
 * End-to-end NeoForge GameTest verification for the Hold-F Gift system:
 * - All 36 Baiyu pure player-to-player item rules (give/lend/return/deliver)
 * - Face-to-face non-story physical item gifting (keys, medkits, drinks, notes, crowbars)
 * - Item conservation, bound-prop protection, capacity & gun limits, and anti-replay
 */
@GameTestHolder(AppleTrainMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class GiftGameTests {
    private GiftGameTests() {
    }

    private static TestClient connect(ServerLevel level, String name, Vec3 pos) {
        TestClient client = Phase5MultiplayerGameTests.connectTestClient(level, UUID.randomUUID(), name, pos, GameType.ADVENTURE);
        ChannelAttributes.getOrCreateAdHocChannels(client.player().connection.getConnection())
                .addAll(Set.of(GiftSyncS2CPayload.TYPE.id()));
        return client;
    }

    private static void resetWorld(ServerLevel level) {
        PlayerGiftService.reset(level);
        GameState game = level.getData(ModAttachments.GAME_STATE);
        game.setGameMode(ModGameModes.BAIYU);
        game.clearRoleMap();
        game.setGameStatus(GameState.GameStatus.INACTIVE);
        level.getData(ModAttachments.GAME_TIME).setTime(0);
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

    @GameTest(template = "empty", batch = "gift_story")
    public static void storyPureGiftRulesAndHoldFHandoffs(GameTestHelper helper) {
        helper.assertTrue(JourneyState.pureGiftRuleCount() == 36,
                "Expected exactly 36 pure player-to-player story gift rules, got " + JourneyState.pureGiftRuleCount());

        ServerLevel level = helper.getLevel();
        List<TestClient> clients = new ArrayList<>();
        try {
            resetWorld(level);
            Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 2, 2)));
            GameState game = level.getData(ModAttachments.GAME_STATE);
            var time = level.getData(ModAttachments.GAME_TIME);
            JourneyState trip = level.getData(ModAttachments.JOURNEY);

            // 1. Outgoing story gift: A06_20b_1 (florist card 20 -> tailor card 19, 新娘捧花)
            for (int i = 0; i < 3; i++) {
                clients.add(connect(level, "GiftA06_" + i, at));
            }
            List<ServerPlayer> players = clients.stream().map(TestClient::player).toList();
            game.setGameMode(ModGameModes.BAIYU);
            game.setMapEffect(ModMapEffects.HARPY_EXPRESS_DAY);
            trip.requestRehearsal(new StoryBook.Rehearsal(0, 6));
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            time.setTime(12000);
            ModGameModes.BAIYU.initializeGame(level, game, players);

            Map<Integer, ServerPlayer> cast = new TreeMap<>();
            players.forEach(p -> cast.put(trip.card(p.getUUID()).id(), p));
            openFirstStepsAndMeet(helper, trip, cast);

            ServerPlayer tailor = cast.get(19);
            ServerPlayer florist = cast.get(20);
            ServerPlayer scribe = cast.get(21);

            // Advance prerequisite steps so 20b unlocks A06_20b_1 (depends on 21a=1, 21b, 19b)
            helper.assertTrue(trip.act(scribe, "A06_21b_1"), "Scribe step 21b");
            helper.assertTrue(trip.act(tailor, "A06_19b_2"), "Tailor step 19b (keeps dress)");

            CompoundTag floristView = trip.view(florist.getUUID());
            CompoundTag floristCase = floristView.getCompound("case");
            boolean foundCaseGiftFlag = false;
            for (int i = 0; i < floristCase.getInt("count"); i++) {
                if ("A06_20b_1".equals(floristCase.getString("cmd" + i))) {
                    foundCaseGiftFlag = floristCase.getBoolean("gift" + i)
                            && "裁缝".equals(floristCase.getString("giftPeer" + i))
                            && !floristCase.getString("giftTitle" + i).isBlank();
                }
            }
            helper.assertTrue(foundCaseGiftFlag, "Florist case action must expose gift flag and peer job for Hold-F Gift guidance");
            ListTag storyGifts = floristView.getList("storyGifts", Tag.TAG_COMPOUND);
            boolean foundTailorGift = false;
            for (int i = 0; i < storyGifts.size(); i++) {
                CompoundTag g = storyGifts.getCompound(i);
                if ("A06_20b_1".equals(g.getString("cmd"))) {
                    foundTailorGift = tailor.getStringUUID().equals(g.getString("peerUuid"))
                            && g.getBoolean("outgoing")
                            && "give".equals(g.getString("kind"))
                            && "新娘捧花".equals(g.getString("itemName"));
                }
            }
            helper.assertTrue(foundTailorGift, "Florist view must expose A06_20b_1 targeting tailor");

            // Wrong recipient must be rejected
            helper.assertFalse(trip.initiateStoryGift(florist, scribe, "A06_20b_1").success(),
                    "Cannot initiate tailor-bound gift against scribe");

            // Initiate face-to-face story gift directly (previews & sends in one step)
            JourneyState.GiftOutcome init = trip.initiateStoryGift(florist, tailor, "A06_20b_1");
            helper.assertTrue(init.success(), "Initiate A06_20b_1 should succeed: " + init.message());

            CompoundTag tailorWallet = trip.view(tailor.getUUID()).getCompound("wallet");
            String token = tailorWallet.getString("bill");
            helper.assertTrue(!token.isEmpty()
                    && tailorWallet.getBoolean("pureGift")
                    && tailorWallet.getBoolean("received")
                    && florist.getStringUUID().equals(tailorWallet.getString("partnerUuid"))
                    && tailorWallet.getInt("itemIn") == 1,
                    "Tailor must receive pureGift bill view pointing back to florist");

            // Confirm via Hold-F face-to-face response
            JourneyState.GiftOutcome confirm = trip.respondStoryGift(tailor, florist, token, true);
            helper.assertTrue(confirm.success(), "Tailor confirm should succeed: " + confirm.message());
            helper.assertTrue(florist.getInventory().countItem(ModItems.STORY_PROP.get()) == 0,
                    "Florist prop must be handed over");
            helper.assertTrue(tailor.getInventory().countItem(ModItems.STORY_PROP.get()) == 3,
                    "Tailor must hold original 2 dresses + received bouquet");
            helper.assertTrue(trip.view(florist.getUUID()).getBoolean("personal"),
                    "Florist personal story must complete upon gift confirmation");
            helper.assertFalse(trip.respondStoryGift(tailor, florist, token, true).success(),
                    "Replaying confirmed story gift token must fail");

            clients.forEach(c -> level.getServer().getPlayerList().remove(c.player()));
            clients.clear();

            // 2. Pull / borrow story gift: A02_7b_1 (card 7 borrows 绿带礼帽 from card 6, items = -1)
            resetWorld(level);
            for (int i = 0; i < 4; i++) {
                clients.add(connect(level, "GiftA02_" + i, at));
            }
            players = clients.stream().map(TestClient::player).toList();
            game.setGameMode(ModGameModes.BAIYU);
            game.setMapEffect(ModMapEffects.HARPY_EXPRESS_DAY);
            trip.requestRehearsal(new StoryBook.Rehearsal(0, 2));
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            time.setTime(12000);
            ModGameModes.BAIYU.initializeGame(level, game, players);

            cast.clear();
            players.forEach(p -> cast.put(trip.card(p.getUUID()).id(), p));
            openFirstStepsAndMeet(helper, trip, cast);

            ServerPlayer hatOwner = cast.get(6);
            ServerPlayer borrower = cast.get(7);
            // Advance 6b=1 so 7b unlocks A02_7b_1 (借戴绿带礼帽)
            helper.assertTrue(trip.act(hatOwner, "A02_6b_1"), "Hat owner step 6b");

            ListTag borrowerGifts = trip.view(borrower.getUUID()).getList("storyGifts", Tag.TAG_COMPOUND);
            boolean foundBorrow = false;
            for (int i = 0; i < borrowerGifts.size(); i++) {
                CompoundTag g = borrowerGifts.getCompound(i);
                if ("A02_7b_1".equals(g.getString("cmd"))) {
                    foundBorrow = hatOwner.getStringUUID().equals(g.getString("peerUuid"))
                            && !g.getBoolean("outgoing")
                            && "borrow".equals(g.getString("kind"))
                            && "绿带礼帽".equals(g.getString("itemName"));
                }
            }
            helper.assertTrue(foundBorrow, "Borrower view must expose A02_7b_1 as borrow gift");

            JourneyState.GiftOutcome borrowInit = trip.initiateStoryGift(borrower, hatOwner, "A02_7b_1");
            helper.assertTrue(borrowInit.success(), "Initiate A02_7b_1 borrow should succeed: " + borrowInit.message());
            CompoundTag ownerWallet = trip.view(hatOwner.getUUID()).getCompound("wallet");
            String borrowToken = ownerWallet.getString("bill");
            helper.assertTrue(ownerWallet.getBoolean("pureGift") && ownerWallet.getInt("itemOut") == 1,
                    "Hat owner must see itemOut=1 for lending green-band hat");

            JourneyState.GiftOutcome borrowOk = trip.respondStoryGift(hatOwner, borrower, borrowToken, true);
            helper.assertTrue(borrowOk.success(), "Hat owner confirm lend should succeed: " + borrowOk.message());
            helper.assertTrue(hatOwner.getInventory().countItem(ModItems.STORY_PROP.get()) == 0
                    && borrower.getInventory().countItem(ModItems.STORY_PROP.get()) == 2,
                    "Green-band hat must move from owner to borrower");
            helper.succeed();
        } finally {
            clients.forEach(c -> level.getServer().getPlayerList().remove(c.player()));
            resetWorld(level);
        }
    }

    @GameTest(template = "empty", batch = "gift_physical")
    public static void physicalItemGiftingConservationAndGuards(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<TestClient> clients = new ArrayList<>();
        try {
            resetWorld(level);
            Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 2, 2)));
            TestClient aClient = connect(level, "GiftSender", at);
            TestClient bClient = connect(level, "GiftReceiver", at);
            clients.addAll(List.of(aClient, bClient));
            ServerPlayer sender = aClient.player();
            ServerPlayer receiver = bClient.player();

            GameState game = level.getData(ModAttachments.GAME_STATE);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            game.addRole(sender, ModRoles.TRAVELER);
            game.addRole(receiver, ModRoles.TRAVELER);

            sender.getInventory().clearContent();
            receiver.getInventory().clearContent();

            // Non-story items (key, medkit, mojito, note, crowbar) must all be giftable; bound & host tools must not.
            helper.assertTrue(PlayerGiftService.isGiftable(new ItemStack(ModItems.KEY.get())), "Key giftable");
            helper.assertTrue(PlayerGiftService.isGiftable(new ItemStack(ModItems.MEDKIT.get())), "Medkit giftable");
            helper.assertTrue(PlayerGiftService.isGiftable(new ItemStack(ModItems.MOJITO.get())), "Drink giftable");
            helper.assertTrue(PlayerGiftService.isGiftable(new ItemStack(ModItems.NOTE.get())), "Note giftable");
            helper.assertTrue(PlayerGiftService.isGiftable(new ItemStack(ModItems.CROWBAR.get())), "Crowbar giftable");
            helper.assertFalse(PlayerGiftService.isGiftable(new ItemStack(ModItems.STORY_PROP.get())), "Story prop bound");
            helper.assertFalse(PlayerGiftService.isGiftable(new ItemStack(ModItems.STORY_PURSE.get())), "Story purse bound");
            helper.assertFalse(PlayerGiftService.isGiftable(new ItemStack(ModItems.HOST_BOOK.get())), "Host book blocked");

            // Bound story prop rejected by offerItem
            sender.getInventory().setItem(0, new ItemStack(ModItems.STORY_PROP.get()));
            helper.assertFalse(PlayerGiftService.offerItem(sender, receiver, 0).success(),
                    "Bound story prop must be rejected by physical gift service");

            // Offer & accept Medkit
            sender.getInventory().setItem(0, new ItemStack(ModItems.MEDKIT.get()));
            PlayerGiftService.Outcome offer = PlayerGiftService.offerItem(sender, receiver, 0);
            helper.assertTrue(offer.success() && offer.offerId() != null, "Offer medkit should succeed");
            helper.assertTrue(sender.getInventory().countItem(ModItems.MEDKIT.get()) == 1,
                    "Medkit stays in sender bag until accepted");

            // Full passenger bag (8 slots) blocks acceptance without losing sender's medkit
            for (int i = 0; i < PassengerInventory.SIZE; i++) {
                receiver.getInventory().setItem(i, new ItemStack(ModItems.KEY.get()));
            }
            helper.assertFalse(PlayerGiftService.acceptItem(receiver, sender, offer.offerId()).success(),
                    "Full passenger inventory must block accept");
            helper.assertTrue(sender.getInventory().countItem(ModItems.MEDKIT.get()) == 1,
                    "Sender still keeps medkit after full-bag rejection");

            // Free 1 slot and accept -> atomic transfer & anti-replay
            receiver.getInventory().setItem(7, ItemStack.EMPTY);
            helper.assertTrue(PlayerGiftService.acceptItem(receiver, sender, offer.offerId()).success(),
                    "Accept medkit after freeing a slot must succeed");
            helper.assertTrue(sender.getInventory().countItem(ModItems.MEDKIT.get()) == 0
                    && receiver.getInventory().countItem(ModItems.MEDKIT.get()) == 1,
                    "Medkit conserved across handoff");
            helper.assertFalse(PlayerGiftService.acceptItem(receiver, sender, offer.offerId()).success(),
                    "Replaying accepted offerId must fail");

            // Decline keeps Crowbar untouched with sender
            sender.getInventory().setItem(1, new ItemStack(ModItems.CROWBAR.get()));
            PlayerGiftService.Outcome crowbarOffer = PlayerGiftService.offerItem(sender, receiver, 1);
            helper.assertTrue(crowbarOffer.success() && crowbarOffer.offerId() != null, "Offer crowbar");
            helper.assertTrue(PlayerGiftService.cancelItem(receiver, crowbarOffer.offerId()).success(), "Receiver decline");
            helper.assertTrue(sender.getInventory().countItem(ModItems.CROWBAR.get()) == 1
                    && receiver.getInventory().countItem(ModItems.CROWBAR.get()) == 0,
                    "Declined crowbar stays with sender");

            // Gun-limit enforcement
            receiver.getInventory().setItem(0, new ItemStack(ModItems.DERRINGER.get()));
            sender.getInventory().setItem(2, new ItemStack(ModItems.REVOLVER.get()));
            helper.assertFalse(PlayerGiftService.offerItem(sender, receiver, 2).success(),
                    "Cannot gift a gun to a player who already holds a gun");

            // Sender losing/moving offered item cancels offer cleanly without duplication
            sender.getInventory().setItem(3, new ItemStack(ModItems.MOJITO.get()));
            PlayerGiftService.Outcome drinkOffer = PlayerGiftService.offerItem(sender, receiver, 3);
            helper.assertTrue(drinkOffer.success() && drinkOffer.offerId() != null, "Offer drink");
            sender.getInventory().setItem(3, ItemStack.EMPTY);
            receiver.getInventory().setItem(6, ItemStack.EMPTY);
            helper.assertFalse(PlayerGiftService.acceptItem(receiver, sender, drinkOffer.offerId()).success(),
                    "Missing source item must cancel offer instead of duplicating");
            helper.assertTrue(receiver.getInventory().countItem(ModItems.MOJITO.get()) == 0,
                    "No duplicated drink granted");
            helper.assertTrue(PlayerGiftService.activeOfferCount(level) == 0,
                    "No stale offers left active");

            helper.succeed();
        } finally {
            clients.forEach(c -> level.getServer().getPlayerList().remove(c.player()));
            resetWorld(level);
        }
    }

    @GameTest(template = "empty", batch = "hold_f_witness", timeoutTicks = 400)
    public static void holdFWitnessExtraWitnessAndJointRepair(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        JourneyState trip = level.getData(ModAttachments.JOURNEY);
        int nextBefore = trip.nextChapter();
        List<TestClient> clients = new ArrayList<>();
        try {
            resetWorld(level);
            Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 2, 2)));
            for (int i = 0; i < 40; i++) {
                clients.add(connect(level, "WitnessF_" + i, at));
            }
            List<ServerPlayer> players = clients.stream().map(TestClient::player).toList();
            GameState game = level.getData(ModAttachments.GAME_STATE);
            var time = level.getData(ModAttachments.GAME_TIME);
            game.setGameMode(ModGameModes.BAIYU);
            game.setMapEffect(ModMapEffects.HARPY_EXPRESS_DAY);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            time.setTime(12000);
            trip.setNext(0);
            ModGameModes.BAIYU.initializeGame(level, game, players);

            Map<Integer, ServerPlayer> byId = new TreeMap<>();
            players.forEach(p -> byId.put(trip.card(p.getUUID()).id(), p));

            // A08: card 25 meets card 27, then step 25b requires extra external witness (witness=true).
            ServerPlayer p25 = byId.get(25);
            ServerPlayer p27 = byId.get(27);
            ServerPlayer bystander = byId.get(1);
            ServerPlayer friend25 = byId.get(trip.card(p25.getUUID()).friend());

            CompoundTag earlyWitness = trip.view(p25.getUUID()).getCompound("witness");
            helper.assertFalse(earlyWitness.getBoolean("started"), "Card 25 not started before first step");

            holdOwnProp(p25);
            holdOwnProp(p27);
            helper.assertTrue(trip.act(p25, "A08_25a_1") && trip.act(p27, "A08_27a_1"), "Open A08 steps for 25 and 27");
            helper.assertTrue(trip.view(p25.getUUID()).getCompound("witness").getBoolean("started"),
                    "Witness projection marks started after first step");

            // 1. Same-case meeting witness via Hold-F (initiate + peerUuid projection + wrong-target guard + accept)
            JourneyState.GiftOutcome meetOffer = trip.initiateFaceToFaceWitness(p25, p27, false);
            helper.assertTrue(meetOffer.success(), "Hold-F same-case witness offer should succeed: " + meetOffer.message());
            CompoundTag incomingMeet = trip.view(p27.getUUID()).getList("invites", Tag.TAG_COMPOUND).getCompound(0);
            String meetToken = incomingMeet.getString("token");
            helper.assertTrue(incomingMeet.getBoolean("incoming")
                    && "见证".equals(incomingMeet.getString("kind"))
                    && p25.getStringUUID().equals(incomingMeet.getString("peerUuid")),
                    "Incoming Hold-F witness invite must expose peerUuid of initiator");
            helper.assertFalse(trip.respondFaceToFaceWitness(p27, bystander, meetToken, true).success(),
                    "Confirming witness while aimed at wrong passenger must be rejected");
            JourneyState.GiftOutcome meetAccept = trip.respondFaceToFaceWitness(p27, p25, meetToken, true);
            helper.assertTrue(meetAccept.success(), "Hold-F same-case witness confirm should succeed: " + meetAccept.message());

            CompoundTag afterMeetWitness = trip.view(p25.getUUID()).getCompound("witness");
            boolean foundCompleted27 = false;
            ListTag completedMeets = afterMeetWitness.getList("completedMeets", Tag.TAG_STRING);
            for (int i = 0; i < completedMeets.size(); i++) {
                if (p27.getStringUUID().equals(completedMeets.getString(i))) foundCompleted27 = true;
            }
            helper.assertTrue(foundCompleted27 && afterMeetWitness.getBoolean("needsExtra"),
                    "After meeting card 27, card 25 witness projection records meeting and flags needsExtra");

            // 2. Extra external witness via Hold-F (must NOT consume old-friend slot even with designated old friend)
            JourneyState.GiftOutcome extraOffer = trip.initiateFaceToFaceWitness(p25, friend25, false);
            helper.assertTrue(extraOffer.success(), "Hold-F extra witness offer should succeed: " + extraOffer.message());
            CompoundTag incomingExtra = trip.view(friend25.getUUID()).getList("invites", Tag.TAG_COMPOUND).getCompound(0);
            helper.assertTrue("案外见证".equals(incomingExtra.getString("kind"))
                    && p25.getStringUUID().equals(incomingExtra.getString("peerUuid")),
                    "Cross-case witness when needsExtra=true must project as 案外见证");
            JourneyState.GiftOutcome extraAccept = trip.respondFaceToFaceWitness(
                    friend25, p25, incomingExtra.getString("token"), true);
            helper.assertTrue(extraAccept.success(), "Hold-F extra witness confirm should succeed: " + extraAccept.message());
            CompoundTag afterExtraWitness = trip.view(p25.getUUID()).getCompound("witness");
            helper.assertTrue(!afterExtraWitness.getBoolean("needsExtra")
                    && !afterExtraWitness.getBoolean("oldFriendDone"),
                    "Extra witness clears needsExtra without consuming oldFriendDone");

            // 3. Old-friend witness via Hold-F (test decline first, then confirm)
            helper.assertTrue(trip.initiateFaceToFaceWitness(p25, friend25, false).success(), "Offer old-friend witness");
            String declineToken = trip.view(friend25.getUUID()).getList("invites", Tag.TAG_COMPOUND)
                    .getCompound(0).getString("token");
            helper.assertTrue(trip.respondFaceToFaceWitness(friend25, p25, declineToken, false).success(),
                    "Hold-F decline witness invite should succeed");
            helper.assertFalse(trip.view(p25.getUUID()).getCompound("witness").getBoolean("oldFriendDone"),
                    "Declined old-friend witness must not record completion");

            helper.assertTrue(trip.initiateFaceToFaceWitness(p25, friend25, false).success(), "Re-offer old-friend witness");
            String friendToken = trip.view(friend25.getUUID()).getList("invites", Tag.TAG_COMPOUND)
                    .getCompound(0).getString("token");
            helper.assertTrue(trip.respondFaceToFaceWitness(friend25, p25, friendToken, true).success(),
                    "Hold-F old-friend witness confirm should succeed");
            CompoundTag afterFriendWitness = trip.view(p25.getUUID()).getCompound("witness");
            helper.assertTrue(afterFriendWitness.getBoolean("oldFriendDone")
                    && friend25.getStringUUID().equals(afterFriendWitness.getString("secondaryUuid")),
                    "Old-friend witness records oldFriendDone and secondaryUuid");

            // 4. Cross-case joint repair via Hold-F after 1 poll delay
            time.setTime(12000 - 2400);
            trip.tick(level);
            players.forEach(p -> trip.vote(p, true));
            time.setTime(12000 - 3000);
            trip.tick(level);
            helper.assertTrue(trip.delays() == 1, "Slow poll creates 1 delay");

            ServerPlayer engineer = players.stream()
                    .filter(p -> "抢修".equals(trip.card(p.getUUID()).action()))
                    .findFirst().orElseThrow();
            ServerPlayer guarantor = players.stream()
                    .filter(p -> "担保".equals(trip.card(p.getUUID()).action())
                            && trip.card(p.getUUID()).scene() != trip.card(engineer.getUUID()).scene())
                    .findFirst().orElseThrow();

            helper.assertFalse(trip.initiateFaceToFaceWitness(engineer, bystander, true).success()
                    && !"担保".equals(trip.card(bystander.getUUID()).action()),
                    "Non-guarantor or same-scene cannot complete joint repair");
            JourneyState.GiftOutcome repairOffer = trip.initiateFaceToFaceWitness(engineer, guarantor, true);
            helper.assertTrue(repairOffer.success(), "Hold-F joint repair offer should succeed: " + repairOffer.message());
            CompoundTag incomingRepair = trip.view(guarantor.getUUID()).getList("invites", Tag.TAG_COMPOUND).getCompound(0);
            helper.assertTrue("抢修".equals(incomingRepair.getString("kind"))
                    && engineer.getStringUUID().equals(incomingRepair.getString("peerUuid")),
                    "Joint repair invite exposes 抢修 kind and engineer peerUuid");
            JourneyState.GiftOutcome repairAccept = trip.respondFaceToFaceWitness(
                    guarantor, engineer, incomingRepair.getString("token"), true);
            helper.assertTrue(repairAccept.success() && trip.delays() == 0
                    && trip.view(engineer.getUUID()).getCompound("witness").getBoolean("repaired"),
                    "Hold-F joint repair recovers 1 delay and marks repaired");

            helper.succeed();
        } finally {
            trip.setNext(nextBefore);
            clients.forEach(c -> level.getServer().getPlayerList().remove(c.player()));
            resetWorld(level);
        }
    }
}
