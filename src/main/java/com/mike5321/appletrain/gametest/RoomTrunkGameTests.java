package com.mike5321.appletrain.gametest;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.mapeffect.HarpyExpressTrainMapEffect;
import com.mike5321.appletrain.network.TrunkAction;
import com.mike5321.appletrain.network.TrunkView;
import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;

import static com.mike5321.appletrain.network.TrunkAction.Kind.*;
import static com.mike5321.appletrain.network.TrunkView.Event;
import static com.mike5321.appletrain.gametest.Phase6CompatGameTests.connectDummyPlayer;

@GameTestHolder(AppleTrainMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RoomTrunkGameTests {
    private static TrunkView read(ServerPlayer user, Event event) {
        EmbeddedChannel channel = (EmbeddedChannel)user.connection.getConnection().channel();
        channel.runPendingTasks();
        TrunkView last = null;
        Object packet;
        while ((packet = channel.readOutbound()) != null) {
            if (packet instanceof ClientboundCustomPayloadPacket data && data.payload() instanceof TrunkView view
                    && (event == null || view.event() == event)) last = view;
        }
        return last;
    }

    private static void command(ServerPlayer user, long token, TrunkAction.Kind kind, int index) {
        user.serverLevel().getData(ModAttachments.TRUNKS).act(user, new TrunkAction(token, kind, index, 747, 148, -90));
    }

    @GameTest(template = "empty", batch = "room_trunk")
    public static void rummageTogether(GameTestHelper test) {
        var level = test.getLevel();
        var box = test.absolutePos(new BlockPos(1, 1, 1));
        var game = level.getData(ModAttachments.GAME_STATE);
        var old = game.getGameStatus();
        var block = level.getBlockState(box);
        var above = level.getBlockState(box.above());
        var trunks = level.getData(ModAttachments.TRUNKS);
        var users = new ArrayList<ServerPlayer>();
        try {
            level.removeBlock(box.above(), false);
            level.setBlockAndUpdate(box, ModBlocks.ROOM_TRUNK.get().defaultBlockState());
            for (String name : new String[]{"Rummager", "Roommate", "Visitor", "Late"}) {
                users.add(connectDummyPlayer(level, name, box.getCenter().add(0, .5, 1)));
            }
            var a = users.get(0);
            var b = users.get(1);
            var visitor = users.get(2);
            var late = users.get(3);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            for (var player : users) {
                HarpyExpressTrainMapEffect.giveRoom(player, player == visitor ? "Room 4" : "Room 3", player == visitor ? 4 : 3);
                player.getInventory().clearContent();
            }
            level.getBlockState(box).useWithoutItem(level, a, new BlockHitResult(box.getCenter(), Direction.UP, box, false));
            var initial = read(a, Event.OPEN);
            test.assertTrue(initial != null && initial.props().get(3).height() > 0, "Letters should cover the key");
            long first = initial.session();
            trunks.open(visitor, box);
            trunks.open(b, box);
            long second = read(b, Event.OPEN).session();
            command(a, first, GRAB, 3);
            command(b, second, GRAB, 3);
            test.assertTrue(read(b, Event.BUSY) != null, "Two hands cannot grab the same object");
            command(b, second, GRAB, 0);
            command(a, first, MOVE, 3);
            var moved = read(b, Event.UPDATE);
            test.assertTrue(moved.props().get(3).x() == 747 && moved.props().get(0).hand().equals("Roommate"),
                    "The other player's drag and our own hand should coexist");
            test.assertTrue(read(late, Event.UPDATE) != null, "Roommates must see the world animation without opening");
            test.assertTrue(read(visitor, null) == null, "No cross-room open or action packets");
            command(a, first, RELEASE, 3);
            command(b, second, TAKE, 0);
            command(a, first, TAKE, 0);
            test.assertTrue(b.getInventory().getItem(0).is(ModItems.MEDKIT.get()) && a.getInventory().isEmpty(), "Exactly one medkit");
            trunks.open(late, box);
            var joined = read(late, Event.OPEN);
            test.assertTrue(joined.props().get(0).gone() && joined.props().get(3).x() == 747, "Late viewer sees current tray");
            command(b, second, RETURN, -1);
            test.assertTrue(b.getInventory().isEmpty() && !read(a, Event.RETURN).props().get(0).gone(), "Return removes the real stack");
            command(a, first, GRAB, 2);
            trunks.leave(a);
            command(a, first, TAKE, 2);
            test.assertTrue(a.getInventory().isEmpty(), "Expired session must fail");
            command(b, second, GRAB, 2);
            command(b, second, TAKE, 2);
            test.assertTrue(b.getInventory().getItem(0).is(ModItems.KEY.get()), "Abandoned hand should release its claim");
            b.getInventory().setItem(0, new ItemStack(ModItems.KEY.get()));
            command(b, second, RETURN, -1);
            test.assertTrue(read(b, Event.MISSING) != null, "An unrelated key cannot restore the room key");
            var saved = trunks.serializeNBT(level.registryAccess());
            trunks.reset();
            trunks.deserializeNBT(level.registryAccess(), saved);
            trunks.open(a, box);
            var restored = read(a, Event.OPEN);
            test.assertTrue(restored.props().get(2).gone() && restored.props().get(3).x() == 747, "No refill on reload");
            for (int i = 0; i < 9; i++) a.getInventory().setItem(i, new ItemStack(ModItems.LETTER.get()));
            command(a, restored.session(), GRAB, 0);
            command(a, restored.session(), TAKE, 0);
            test.assertTrue(!read(a, Event.FULL).props().get(0).gone(), "Full hotbar must leave the medkit available");
            command(a, restored.session(), GRAB, 0);
            a.teleportTo(box.getX() + 12, box.getY(), box.getZ());
            trunks.tick();
            test.assertTrue(read(a, Event.CLOSE) != null, "Moving away closes the camera and releases the hand");
            a.teleportTo(box.getX() + .5, box.getY() + 1, box.getZ() + 1);
            trunks.open(a, box);
            var again = read(a, Event.OPEN);
            test.assertTrue(again.props().get(0).hand().isEmpty(), "A distant player must not keep a claim");
            level.removeBlock(box, false);
            test.assertTrue(read(a, Event.CLOSE) != null, "Removing block closes session");
        } finally {
            trunks.reset();
            game.setGameStatus(old);
            level.setBlockAndUpdate(box, block);
            level.setBlockAndUpdate(box.above(), above);
            for (var player : users) level.getServer().getPlayerList().remove(player);
        }
        test.succeed();
    }
}
