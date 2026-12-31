package com.mike5321.appletrain.state.world;

import com.google.common.collect.BiMap;
import com.google.common.collect.HashBiMap;
import com.mike5321.appletrain.block.TelephoneBlock;
import com.mike5321.appletrain.compat.VoiceChatCompat;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.network.OpenTelephonePayload;
import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.registry.ModSounds;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.INBTSerializable;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Per-dimension exchange. Only the extension directory survives a restart. All mutations run on the server thread. */
public final class TelephoneExchange implements INBTSerializable<CompoundTag> {
    private static final int FIRST_NUMBER = 1001;
    private static final int RING_TICKS = 20 * 30;
    private static final int RANGE = 5;

    private final Level level;
    private final BiMap<BlockPos, Integer> numbers = HashBiMap.create();
    private int nextNumber = FIRST_NUMBER;
    private final Set<BlockPos> removed = new HashSet<>();
    private final Map<UUID, DialSession> menus = new HashMap<>();
    private final List<Call> calls = new ArrayList<>();

    private record DialSession(BlockPos phone, long expires) {}

    private static final class Call {
        final BlockPos from;
        final BlockPos to;
        final ServerPlayer caller;
        @Nullable final ServerPlayer requested;
        @Nullable ServerPlayer receiver;
        int ticks;

        Call(BlockPos from, BlockPos to, ServerPlayer caller, @Nullable ServerPlayer requested) {
            this.from = from;
            this.to = to;
            this.caller = caller;
            this.requested = requested;
        }

        boolean involves(ServerPlayer player) {
            return caller == player || receiver == player || requested == player;
        }
    }

    public TelephoneExchange(Level level) {
        this.level = level;
    }

    public int numberAt(BlockPos pos) {
        removed.remove(pos);
        return numbers.computeIfAbsent(pos.immutable(), ignored -> nextNumber++);
    }

    public void remove(BlockPos pos) {
        // Train resets briefly replace every block with a barrier. Keep the number if restored this tick.
        removed.add(pos.immutable());
        menus.values().removeIf(menu -> menu.phone.equals(pos));
        Call call = at(pos);
        if (call != null) {
            end(call, "ended");
        }
    }

    private @Nullable Call at(BlockPos pos) {
        for (Call call : calls) {
            if (call.from.equals(pos) || call.to.equals(pos)) {
                return call;
            }
        }
        return null;
    }

    public boolean isBusy(BlockPos pos) {
        return at(pos) != null;
    }

    private boolean available(BlockPos pos) {
        return level.hasChunkAt(pos) && level.getBlockState(pos).is(ModBlocks.TELEPHONE.get())
                && (!level.getData(ModAttachments.GAME_STATE).isRunning()
                || !level.getData(ModAttachments.MAP_VARIABLES).getResetTemplateArea().contains(pos.getCenter()));
    }

    private boolean nearby(ServerPlayer player, BlockPos pos) {
        return player.level() == level && player.isAlive() && !player.isRemoved() && !player.isSpectator()
                && !GameFunctions.isPlayerDowned(player)
                && (!player.isCreative() || !level.getData(ModAttachments.GAME_STATE).isRunning())
                && pos.closerToCenterThan(player.getEyePosition(), RANGE);
    }

    private boolean onLine(ServerPlayer player, BlockPos pos) {
        return nearby(player, pos) && VoiceChatCompat.canCall(player.getUUID());
    }

    public void use(ServerPlayer player, BlockPos pos) {
        if (!available(pos) || !nearby(player, pos)) {
            return;
        }
        int number = numberAt(pos);
        Call call = at(pos);
        if (call != null && ((call.from.equals(pos) && call.caller == player)
                || (call.to.equals(pos) && call.receiver == player))) {
            end(call, "ended");
            return;
        }
        if (call != null && (call.receiver != null || !call.to.equals(pos) || call.caller == player
                || (call.requested != null && call.requested != player))) {
            tell(player, "busy");
            return;
        }
        if (calls.stream().anyMatch(other -> other != call && other.involves(player))) {
            tell(player, "busy");
            return;
        }
        if (!VoiceChatCompat.canCall(player.getUUID())) {
            tell(player, "voice", number);
            return;
        }
        if (call == null) {
            menus.put(player.getUUID(), new DialSession(pos.immutable(), level.getGameTime() + 1200));
            List<Integer> directory = numbers.entrySet().stream()
                    .filter(e -> !pos.equals(e.getKey()) && available(e.getKey()))
                    .map(Map.Entry::getValue).sorted().limit(OpenTelephonePayload.LIMIT).toList();
            PacketDistributor.sendToPlayer(player, new OpenTelephonePayload(number, directory));
            return;
        }
        if (player.isShiftKeyDown()) {
            end(call, "declined");
            return;
        }
        if (!onLine(call.caller, call.from) || !available(call.from)
                || !VoiceChatCompat.connectCall(call.caller.getUUID(), player.getUUID())) {
            end(call, "ended");
            tell(player, "ended");
            return;
        }
        menus.remove(player.getUUID());
        call.receiver = player;
        call.ticks = 0;
        click(call.from);
        click(call.to);
        connected(call);
    }

    /** Consume a single server-issued menu. The client can never choose the origin or answer via a packet. */
    public void dial(ServerPlayer caller, int source, String target) {
        DialSession menu = menus.remove(caller.getUUID());
        if (menu == null || menu.expires < level.getGameTime() || !menu.phone.equals(numbers.inverse().get(source))
                || !available(menu.phone) || !onLine(caller, menu.phone)) {
            tell(caller, "expired");
            return;
        }
        if (isBusy(menu.phone) || calls.stream().anyMatch(call -> call.involves(caller))) {
            tell(caller, "busy");
            return;
        }

        BlockPos to;
        ServerPlayer requested = null;
        if (target.matches("[0-9]+")) {
            try {
                to = numbers.inverse().get(Integer.parseInt(target));
            } catch (NumberFormatException ignored) {
                to = null;
            }
        } else {
            String name = target.startsWith("@") ? target.substring(1) : target;
            ServerPlayer player = caller.server.getPlayerList().getPlayerByName(name);
            if (player == null || player == caller || player.level() != level || !VoiceChatCompat.canCall(player.getUUID())
                    || calls.stream().anyMatch(call -> call.involves(player))) {
                tell(caller, "unavailable");
                return;
            }
            requested = player;
            to = numbers.keySet().stream()
                    .filter(pos -> !menu.phone.equals(pos) && nearby(player, pos) && available(pos) && !isBusy(pos))
                    .min(Comparator.comparingDouble(pos -> pos.distToCenterSqr(player.getEyePosition()))).orElse(null);
        }
        if (to == null || to.equals(menu.phone) || !available(to)) {
            tell(caller, "unavailable");
            return;
        }
        if (isBusy(to)) {
            tell(caller, "busy");
            return;
        }
        Call call = new Call(menu.phone, to, caller, requested);
        calls.add(call);
        menus.values().removeIf(other -> isBusy(other.phone));
        light(call.from, true);
        light(call.to, true);
        ring(call);
    }

    public void tick() {
        if (!removed.isEmpty()) {
            removed.forEach(numbers::remove);
            removed.clear();
        }
        if (!menus.isEmpty()) {
            menus.values().removeIf(menu -> menu.expires < level.getGameTime());
        }
        for (int i = calls.size() - 1; i >= 0; i--) {
            Call call = calls.get(i);
            call.ticks++;
            if (!available(call.from) || !available(call.to) || !onLine(call.caller, call.from)) {
                end(call, "ended");
            } else if (call.receiver != null) {
                if (!onLine(call.receiver, call.to)
                        || !VoiceChatCompat.isCallConnected(call.caller.getUUID(), call.receiver.getUUID())) {
                    end(call, "ended");
                } else if (call.ticks % 30 == 0) {
                    connected(call);
                }
            } else if (call.requested != null && !onLine(call.requested, call.to)) {
                end(call, "unavailable");
            } else if (call.ticks >= RING_TICKS) {
                end(call, "timeout");
            } else if (call.ticks % 40 == 0) {
                ring(call);
            }
        }
    }

    private void ring(Call call) {
        BlockPos pos = call.to;
        level.playSound(null, pos, ModSounds.TELEPHONE_RING.get(), SoundSource.BLOCKS, 1.0F, 1.0F);
        ((ServerLevel) level).sendParticles(ParticleTypes.NOTE, pos.getX() + 0.5, pos.getY() + 0.85,
                pos.getZ() + 0.5, 2, 0.12, 0.05, 0.12, 0.0);
        tell(call.caller, "dialing", numbers.get(pos));
        for (ServerPlayer player : ((ServerLevel) level).players()) {
            if (player != call.caller && (call.requested == null || call.requested == player)
                    && nearby(player, pos) && calls.stream().noneMatch(other -> other != call && other.involves(player))) {
                tell(player, "incoming", numbers.get(pos), numbers.get(call.from));
            }
        }
    }

    private void connected(Call call) {
        tell(call.caller, "connected", numbers.get(call.to));
        tell(call.receiver, "connected", numbers.get(call.from));
    }

    private void end(Call call, String reason) {
        calls.remove(call);
        if (call.receiver != null) {
            VoiceChatCompat.endCall(call.caller.getUUID());
            tell(call.receiver, reason);
        } else if (call.requested != null) {
            tell(call.requested, reason);
        }
        tell(call.caller, reason);
        light(call.from, false);
        light(call.to, false);
    }

    private void light(BlockPos pos, boolean lit) {
        if (level.hasChunkAt(pos)) {
            BlockState state = level.getBlockState(pos);
            if (state.is(ModBlocks.TELEPHONE.get())) {
                level.setBlock(pos, state.setValue(TelephoneBlock.LIT, lit), Block.UPDATE_CLIENTS);
                if (lit) {
                    level.scheduleTick(pos, state.getBlock(), 20);
                }
            }
        }
    }

    private void click(BlockPos pos) {
        level.playSound(null, pos, SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.BLOCKS, 0.5F, 0.8F);
    }

    private static void tell(ServerPlayer player, String key, Object... args) {
        player.displayClientMessage(Component.translatable("appletrain.telephone." + key, args), true);
    }

    public void leave(ServerPlayer player) {
        menus.remove(player.getUUID());
        calls.stream().filter(call -> call.involves(player)).findFirst().ifPresent(call -> end(call, "ended"));
    }

    public void reset() {
        menus.clear();
        List.copyOf(calls).forEach(call -> end(call, "ended"));
    }

    @Override
    public CompoundTag serializeNBT(HolderLookup.Provider provider) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("next", nextNumber);
        ListTag entries = new ListTag();
        numbers.forEach((pos, number) -> {
            if (!removed.contains(pos)) {
                CompoundTag entry = new CompoundTag();
                entry.putLong("pos", pos.asLong());
                entry.putInt("number", number);
                entries.add(entry);
            }
        });
        tag.put("directory", entries);
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.Provider provider, CompoundTag tag) {
        numbers.clear();
        nextNumber = Math.max(FIRST_NUMBER, tag.getInt("next"));
        ListTag entries = tag.getList("directory", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag entry = entries.getCompound(i);
            int number = entry.getInt("number");
            numbers.put(BlockPos.of(entry.getLong("pos")), number);
            nextNumber = Math.max(nextNumber, number + 1);
        }
    }
}
