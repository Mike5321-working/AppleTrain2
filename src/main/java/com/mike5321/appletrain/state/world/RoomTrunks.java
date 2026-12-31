package com.mike5321.appletrain.state.world;

import com.mike5321.appletrain.blockentity.SmallDoorBlockEntity;
import com.mike5321.appletrain.network.TrunkAction;
import com.mike5321.appletrain.network.TrunkView;
import com.mike5321.appletrain.network.TrunkView.Event;
import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.train.TrainService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.INBTSerializable;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/** One tray per assigned room and round. Only the server's room assignments grant access. */
public final class RoomTrunks implements INBTSerializable<CompoundTag> {
    private final Level level;
    private final Map<UUID, String> members = new HashMap<>();
    private final Map<String, TrunkContents> rooms = new HashMap<>();
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<BlockPos, String> bindings = new HashMap<>();
    private static final String PREVIEW = "#editor:";

    private static final class Session {
        final long token = UUID.randomUUID().getLeastSignificantBits();
        final String room;
        final BlockPos pos;
        long last;
        long moved = -1;
        int commands;

        Session(String room, BlockPos pos, long time) {
            this.room = room;
            this.pos = pos.immutable();
            this.last = time;
        }
    }

    public RoomTrunks(Level level) { this.level = level; }

    public void assign(UUID id, String room) { members.put(id, room); }

    private boolean preview() {
        return level.getData(ModAttachments.GAME_STATE).getGameStatus() == GameState.GameStatus.INACTIVE;
    }

    private @Nullable String roomAt(ServerPlayer player, BlockPos pos) {
        if (player.level() != level || !player.isAlive() || player.isSpectator()
                || player.getData(ModAttachments.PLAYER_DOWNED).isIncapacitated()
                || !player.canInteractWithBlock(pos, 0) || !level.hasChunkAt(pos)
                || !level.getBlockState(pos).is(ModBlocks.ROOM_TRUNK.get())) return null;
        if (preview() && player.isCreative()) return PREVIEW + pos.asLong();
        if (player.isCreative() || level.getData(ModAttachments.GAME_STATE).getGameStatus() != GameState.GameStatus.ACTIVE) return null;
        String room = members.get(player.getUUID());
        if (room == null || !room.equals(bindings.getOrDefault(pos, room))) return null;
        return room;
    }

    // Resolve once per block. The assembled train's lock names already include the carriage number.
    private boolean bind(ServerLevel server, BlockPos pos, String room) {
        if (preview() || bindings.containsKey(pos)) return true;
        var run = TrainService.active(server);
        var car = run == null ? null : run.carAt(pos);
        if (run != null && (car == null || !car.rooms().contains(room))) return false;
        double distance = Double.MAX_VALUE;
        String nearest = null;
        for (BlockPos at : BlockPos.betweenClosed(pos.offset(-6, -2, -6), pos.offset(6, 2, 6))) {
            double d = pos.distSqr(at);
            if (d >= distance || !level.hasChunkAt(at) || !(level.getBlockEntity(at) instanceof SmallDoorBlockEntity door)) continue;
            String key = door.getKeyName();
            if (car == null ? !members.containsValue(key) : !car.rooms().contains(key)) continue;
            distance = d;
            nearest = key;
        }
        if (nearest != null && !room.equals(nearest)) return false;
        bindings.put(pos.immutable(), room);
        return true;
    }

    public void open(ServerPlayer player, BlockPos pos) {
        String room = roomAt(player, pos);
        if (room == null || !bind(player.serverLevel(), pos, room)) {
            player.displayClientMessage(Component.translatable("appletrain.trunk.locked"), true);
            return;
        }
        if (!level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty()) {
            player.displayClientMessage(Component.translatable("appletrain.trunk.blocked"), true);
            return;
        }
        leave(player);
        Session s = new Session(room, pos, level.getGameTime());
        rooms.computeIfAbsent(room, TrunkContents::new);
        if (!isOpen(pos)) level.playSound(null, pos, SoundEvents.CHEST_OPEN, SoundSource.BLOCKS, .55f, .86f);
        sessions.put(player.getUUID(), s);
        send(player, s, Event.OPEN, "", -1);
        publish(s.room, Event.WATCH, player.getScoreboardName(), -1);
    }

    private boolean isOpen(BlockPos pos) {
        return sessions.values().stream().anyMatch(s -> pos.equals(s.pos));
    }

    private void send(ServerPlayer player, Session s, Event event, String actor, int i) {
        PacketDistributor.sendToPlayer(player, new TrunkView(s.pos, s.token, preview() ? "" : s.room, event, actor, i,
                rooms.get(s.room).snapshot()));
    }

    private void publish(String room, Event event, String actor, int i) {
        Set<BlockPos> anchors = new HashSet<>();
        for (Session s : sessions.values()) if (room.equals(s.room)) anchors.add(s.pos);
        for (BlockPos pos : anchors) broadcast(pos, room, event, actor, i);
    }

    private void broadcast(BlockPos pos, String room, Event event, String actor, int i) {
        TrunkView view = new TrunkView(pos, 0, preview() ? "" : room, event, actor, i, rooms.get(room).snapshot());
        for (ServerPlayer other : ((ServerLevel) level).players()) {
            boolean allowed = preview() ? other.isCreative() && pos.distToCenterSqr(other.position()) <= 64 * 64
                    : !other.isSpectator() && !other.isCreative() && other.isAlive() && room.equals(members.get(other.getUUID()));
            if (allowed) PacketDistributor.sendToPlayer(other, view);
        }
    }

    public void act(ServerPlayer player, TrunkAction action) {
        UUID id = player.getUUID();
        Session s = sessions.get(id);
        if (s == null || s.token != action.session()) return;
        if (action.kind() == TrunkAction.Kind.CLOSE || !s.room.equals(roomAt(player, s.pos))) {
            leave(player);
            return;
        }
        long time = level.getGameTime();
        if (s.last != time) s.commands = 0;
        if (++s.commands > 12) { leave(player); return; }
        s.last = time;
        if (action.kind() == TrunkAction.Kind.PING) return;
        TrunkContents contents = rooms.get(s.room);
        var held = contents.held(id);
        int i = action.piece();
        Event event;
        if (action.kind() == TrunkAction.Kind.RETURN) {
            if (held != null) return;
            i = contents.putBack(player, s.room);
            if (i < 0) {
                send(player, s, Event.MISSING, "", i);
                return;
            }
            event = Event.RETURN;
        } else {
            if (i < 0 || i >= TrunkPiece.ALL.size()) return;
            var piece = contents.get(i);
            if (action.kind() == TrunkAction.Kind.GRAB) {
                if (held != null || piece.holder != null || piece.stack.isEmpty()) {
                    send(player, s, Event.BUSY, "", i);
                    return;
                }
                piece.holder = id;
                piece.hand = player.getScoreboardName();
                piece.drag = piece.rest;
                event = Event.GRAB;
            } else {
                if (piece != held) return;
                var target = piece.type.fit(action.x(), action.z(), action.angle());
                switch (action.kind()) {
                    case MOVE -> {
                        if (s.moved == time) return;
                        s.moved = time;
                        piece.drag = target;
                        event = Event.UPDATE;
                    }
                    case CANCEL -> {
                        piece.clearHand();
                        event = Event.RELEASE;
                    }
                    case RELEASE -> {
                        contents.release(piece, target);
                        event = Event.RELEASE;
                    }
                    case TAKE -> {
                        if (contents.take(player, piece)) event = Event.TAKE;
                        else {
                            send(player, s, Event.FULL, "", i);
                            event = Event.RELEASE;
                        }
                    }
                    default -> { return; }
                }
            }
        }
        if (event == Event.TAKE || event == Event.RETURN || event == Event.RELEASE) {
            level.playSound(null, s.pos, event == Event.TAKE ? SoundEvents.ITEM_PICKUP : SoundEvents.WOOL_PLACE,
                    SoundSource.BLOCKS, .48f, event == Event.RETURN ? .8f : 1.12f);
        }
        publish(s.room, event, player.getScoreboardName(), i);
    }

    public void tick() {
        if (sessions.isEmpty()) return;
        // Keep idle open lids in sync for reconnecting roommates, too.
        if (level.getGameTime() % 60 == 0) {
            sessions.values().stream().map(s -> s.room).distinct().forEach(room -> publish(room, Event.WATCH, "", -1));
        }
        for (UUID id : List.copyOf(sessions.keySet())) {
            Session s = sessions.get(id);
            var player = ((ServerLevel)level).getPlayerByUUID(id);
            if (!(player instanceof ServerPlayer user) || level.getGameTime() - s.last > 120 || !s.room.equals(roomAt(user, s.pos))) {
                close(id);
            }
        }
    }

    public void leave(ServerPlayer player) { close(player.getUUID()); }

    private void close(UUID id) {
        Session s = sessions.remove(id);
        if (s == null) return;
        var held = rooms.get(s.room).held(id);
        if (held != null) {
            held.clearHand();
            publish(s.room, Event.UPDATE, "", -1);
        }
        if (level.getPlayerByUUID(id) instanceof ServerPlayer player) send(player, s, Event.CLOSE, "", -1);
        if (!isOpen(s.pos)) {
            broadcast(s.pos, s.room, Event.SHUT, "", -1);
            level.playSound(null, s.pos, SoundEvents.CHEST_CLOSE, SoundSource.BLOCKS, .5f, .87f);
        }
    }

    public void remove(BlockPos pos) {
        for (UUID id : List.copyOf(sessions.keySet())) if (sessions.get(id).pos.equals(pos)) close(id);
        bindings.remove(pos);
        rooms.remove(PREVIEW + pos.asLong());
    }

    public void reset() {
        for (UUID id : List.copyOf(sessions.keySet())) close(id);
        members.clear();
        bindings.clear();
        rooms.clear();
    }

    @Override
    public CompoundTag serializeNBT(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        CompoundTag assignments = new CompoundTag();
        members.forEach((id, room) -> assignments.putString(id.toString(), room));
        tag.put("members", assignments);
        CompoundTag blocks = new CompoundTag();
        bindings.forEach((pos, room) -> blocks.putString(Long.toString(pos.asLong()), room));
        tag.put("blocks", blocks);
        ListTag trays = new ListTag();
        rooms.forEach((room, contents) -> {
            if (room.startsWith(PREVIEW)) return;
            CompoundTag tray = contents.save(registries);
            tray.putString("room", room);
            trays.add(tray);
        });
        tag.put("trays", trays);
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.Provider registries, CompoundTag tag) {
        sessions.clear();
        reset();
        CompoundTag assignments = tag.getCompound("members");
        for (String key : assignments.getAllKeys()) members.put(UUID.fromString(key), assignments.getString(key));
        CompoundTag blocks = tag.getCompound("blocks");
        for (String key : blocks.getAllKeys()) bindings.put(BlockPos.of(Long.parseLong(key)), blocks.getString(key));
        for (Tag entry : tag.getList("trays", Tag.TAG_COMPOUND)) {
            CompoundTag tray = (CompoundTag)entry;
            String room = tray.getString("room");
            rooms.computeIfAbsent(room, TrunkContents::new).load(registries, tray);
        }
    }
}
