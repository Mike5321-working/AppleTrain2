package com.mike5321.appletrain.gametest;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.gamemode.JourneyGameMode;
import com.mike5321.appletrain.journey.DoctorRound;
import com.mike5321.appletrain.journey.DoctorRound.Outcome;
import com.mike5321.appletrain.journey.DoctorRound.Reply;
import com.mike5321.appletrain.journey.DoctorRound.Story;
import com.mike5321.appletrain.journey.PersonalCard;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Random;
import java.util.UUID;

@GameTestHolder(AppleTrainMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DoctorGameTests {
    private DoctorGameTests() {}

    @GameTest(template = "empty", batch = "doctor_cards")
    public static void storiesAndScores(GameTestHelper test) {
        test.assertTrue(ModGameModes.fromId(ModGameModes.MURDER_ID) == null
                && ModGameModes.fromId(ModGameModes.JOURNEY_ID) == ModGameModes.JOURNEY, "Old faction mode remains selectable");
        var people = new LinkedHashMap<UUID, String>();
        var random = new Random(315);
        int families = 0, debts = 0;
        for (int count = 1; count <= 40; count++) {
            people.put(new UUID(10, count), "Test" + count);
            if (count < 2) continue;
            DoctorRound round = new DoctorRound();
            round.deal(people, random);
            var d = round.doctor();
            var other = round.counterpart();
            test.assertTrue(!d.equals(other) && people.containsKey(other), "Missing real counterpart");
            for (UUID id : people.keySet()) {
                var card = round.card(id);
                test.assertTrue(card.score() == 0 && card.goals().stream().mapToInt(PersonalCard.Goal::max).sum() == 100,
                        "Bad opening score");
                test.assertTrue(card.equals(PersonalCard.load(card.save())), "Inventory and server disagree");
            }
            var fresh = round.save();
            test.assertTrue(round.preventKnife(d, other, 0) && !round.preventKnife(d, other, 99), "Knife roll");
            if (round.story() == Story.FAMILY) {
                families++;
                test.assertTrue(round.interact(d, other, true, false, 0) == Reply.REQUEST
                        && round.interact(d, other, true, false, 1) == Reply.REQUEST, "Self-confirmation");
                test.assertTrue(round.interact(other, d, true, false, 400) == Reply.REQUEST, "Expired offer accepted");
                round.disconnect(other);
                test.assertTrue(round.interact(d, other, true, false, 405) == Reply.REQUEST, "Stale offer survived logout");
                test.assertTrue(round.interact(other, d, true, false, 406) == Reply.DONE, "Mutual confirmation failed");
                test.assertTrue(round.card(d).score() == 60 && round.card(other).score() == 60
                        && round.interact(d, other, true, false, 407) == Reply.NONE, "Non-atomic or repeat recognition");
                var recognized = round.save();
                round.finish(Outcome.ARRIVED);
                test.assertTrue(!round.card(d).won() && !round.card(other).won(), "Exactly 60 must lose");
                round.load(recognized);
                consult(test, round, d, other);
                round.finish(Outcome.ARRIVED);
                test.assertTrue(round.card(d).won() && round.card(other).won(), "Should allow two winners");
                round.load(recognized);
                round.eliminate(other);
                test.assertTrue(round.card(d).score() == 30, "Death must remove only the living-relative bonus");
            } else {
                debts++;
                test.assertTrue(round.interact(d, other, true, false, 0) == Reply.FRONT, "Front theft accepted");
                test.assertTrue(round.interact(d, other, true, true, 0) == Reply.TAKEN
                        && round.interact(d, other, true, true, 1) == Reply.NONE, "Watch duplication");
                test.assertTrue(round.card(d).score() == 40 && round.card(other).note().contains("不见"), "Lost ownership");
                round.load(fresh);
                consult(test, round, d, other);
                test.assertTrue(round.interact(d, other, false, false, 3) == Reply.WAIT, "Instant follow-up");
                test.assertTrue(round.interact(d, other, false, false, 220) == Reply.REQUEST
                        && round.interact(other, d, false, false, 221) == Reply.DONE, "Could not settle without theft");
                test.assertTrue(round.interact(d, other, true, true, 222) == Reply.NONE, "Second settlement");
                test.assertTrue(round.card(d).score() == 80 && !round.card(d).won(), "Premature victory");
                var reviewed = round.save();
                round.finish(Outcome.TIMEOUT);
                round.finish(Outcome.ARRIVED);
                test.assertTrue(!round.card(d).won(), "Late arrival overrode timeout");
                round.load(reviewed);
                round.eliminate(d);
                round.finish(Outcome.ARRIVED);
                test.assertTrue(!round.card(d).won(), "Dead doctor won");
                round.load(reviewed);
                round.finish(Outcome.ARRIVED);
                test.assertTrue(round.card(d).won() && round.card(d).score() == 100, "Valid debt victory");
            }
            round.load(fresh);
            test.assertTrue(!round.rescue(d, other, d), "Attacker earned rescue credit");
            test.assertTrue(round.rescue(d, other, null) && !round.rescue(d, other, null), "Repeated rescue");
            round.clear();
            test.assertTrue(round.people().isEmpty() && round.card(d) == null, "Carried a card into a new round");
        }
        test.assertTrue(families > 0 && debts > 0, "Did not exercise both branches");
        test.succeed();
    }

    private static void consult(GameTestHelper test, DoctorRound round, UUID d, UUID patient) {
        test.assertTrue(round.interact(d, patient, false, false, 1) == Reply.REQUEST
                && round.interact(patient, d, false, false, 2) == Reply.DONE, "No bilateral consultation");
    }

    @GameTest(template = "empty", batch = "doctor_actions")
    public static void privateCardsAndMedicalCare(GameTestHelper test) {
        var level = test.getLevel();
        var game = level.getData(ModAttachments.GAME_STATE);
        var old = game.serializeNBT(level.registryAccess());
        var clients = new ArrayList<Phase5MultiplayerGameTests.TestClient>();
        try {
            Vec3 origin = Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(4, 2, 4)));
            game.clearRoleMap();
            game.setGameStatus(GameState.GameStatus.INACTIVE);
            for (int i = 0; i < 3; i++) {
                clients.add(Phase5MultiplayerGameTests.connectTestClient(level, UUID.randomUUID(),
                        "Care" + i, origin.add(i, 0, 0), GameType.ADVENTURE));
            }
            List<ServerPlayer> players = clients.stream().map(Phase5MultiplayerGameTests.TestClient::player).toList();
            game.setGameMode(ModGameModes.JOURNEY);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            ModGameModes.JOURNEY.initializeGame(level, game, players);
            var round = game.journey();
            ServerPlayer doctor = players.stream().filter(p -> p.getUUID().equals(round.doctor())).findFirst().orElseThrow();
            ServerPlayer patient = players.stream().filter(p -> p.getUUID().equals(round.counterpart())).findFirst().orElseThrow();
            ServerPlayer other = players.stream().filter(p -> p != doctor && p != patient).findFirst().orElseThrow();
            test.assertTrue(game.getAllWithRole(ModRoles.TRAVELER).size() == 3, "Faction assigned");
            var own = game.writeSyncTag(doctor);
            test.assertTrue(own.contains("PersonalCard") && !own.contains("DoctorRound")
                    && !game.writeSyncTag(null).contains("PersonalCard")
                    && !game.writeSyncTag(other).getCompound("PersonalCard").getString("Title").contains("医生"),
                    "Private data leaked");
            var receiver = new GameState(level);
            receiver.deserializeNBT(level.registryAccess(), own);
            test.assertTrue(round.card(round.doctor()).equals(receiver.privateCard()), "Private sync mismatch");
            receiver.deserializeNBT(level.registryAccess(), game.writeSyncTag(null));
            test.assertTrue(receiver.privateCard() == null, "Stale private card");
            doctor.teleportTo(origin.x, origin.y, origin.z);
            patient.teleportTo(origin.x + 1.3, origin.y, origin.z);
            doctor.setYRot(-90);
            patient.setYRot(90);
            if (round.story() == Story.FAMILY) {
                doctor.setShiftKeyDown(true);
                patient.setShiftKeyDown(true);
                test.assertTrue(JourneyGameMode.interact(doctor, patient) && JourneyGameMode.interact(patient, doctor)
                        && round.card(round.doctor()).score() == 60, "In-world recognition");
                doctor.setShiftKeyDown(false);
                patient.setShiftKeyDown(false);
            }
            test.assertTrue(JourneyGameMode.interact(doctor, patient) && JourneyGameMode.interact(patient, doctor),
                    "In-world consultation");
            GameFunctions.killPlayer(patient, true, other, GameConstants.DeathReasons.KNIFE);
            test.assertTrue(!GameFunctions.isPlayerDowned(patient), "First knife bypassed the dressing");
            var saved = game.serializeNBT(level.registryAccess());
            receiver.deserializeNBT(level.registryAccess(), saved);
            test.assertTrue(receiver.journey().card(round.doctor()).equals(round.card(round.doctor())), "Save lost medical facts");
            GameFunctions.killPlayer(patient, true, other, GameConstants.DeathReasons.KNIFE);
            test.assertTrue(GameFunctions.isPlayerDowned(patient), "Dressing protected twice");
            test.assertTrue(PlayerDownedState.startRescue(doctor, patient), "Failed to start F rescue");
            for (int i = 0; i < GameConstants.RESCUE_NORMAL_TICKS; i++) {
                doctor.getData(ModAttachments.PLAYER_DOWNED).serverTick();
                patient.getData(ModAttachments.PLAYER_DOWNED).serverTick();
            }
            test.assertTrue(!GameFunctions.isPlayerDowned(patient) && round.save().getBoolean("Rescued"), "Missing F rescue");
            round.halfway(patient.getUUID());
            GameFunctions.downPlayer(patient, other, GameConstants.DeathReasons.BAT);
            round.finish(Outcome.ARRIVED);
            test.assertTrue(round.card(patient.getUUID()).won(), "Downed passenger counted as dead");
        } finally {
            game.clearRoleMap();
            game.setGameStatus(GameState.GameStatus.INACTIVE);
            Phase5MultiplayerGameTests.disconnectTestClients(level, clients);
            game.deserializeNBT(level.registryAccess(), old);
        }
        test.succeed();
    }
}
