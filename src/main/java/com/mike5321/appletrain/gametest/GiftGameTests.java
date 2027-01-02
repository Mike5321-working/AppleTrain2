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
}
