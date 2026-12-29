package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.List;

/**
 * Bounded form inputs only. No client-provided command, world, block state, NBT or permission.
 * Each controller checks its own scope and revision again on the server thread.
 */
public record TrainControl(String action, long revision, String input) implements CustomPacketPayload {
    public static final Type<TrainControl> TYPE = new Type<>(AppleTrainMod.id("train_control"));
    private static final StreamCodec<FriendlyByteBuf, TrainControl> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(40), TrainControl::action, ByteBufCodecs.VAR_LONG, TrainControl::revision,
            ByteBufCodecs.stringUtf8(2048), TrainControl::input, TrainControl::new);

    @Override public Type<TrainControl> type() { return TYPE; }

    public static void send(String action, long revision, String... values) {
        PacketDistributor.sendToServer(new TrainControl(action, revision, String.join("\t", values)));
    }

    static void register(PayloadRegistrar registrar) {
        registrar.playToServer(TYPE, CODEC, (request, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) request.handle(player);
        }));
    }

    static void reply(ServerPlayer player, String kind, CompoundTag tag) {
        tag.putString("Kind", kind);
        if (tag.sizeInBytes() > 1_700_000) {
            player.sendSystemMessage(Component.literal("§c面板数据超过上限，请缩小选择范围"));
            return;
        }
        PacketDistributor.sendToPlayer(player, new TrainNetwork.Update(tag));
    }

    void handle(ServerPlayer player) {
        if (player.hasDisconnected() || player.isRemoved()) return;
        TrainData data = TrainData.get(player.serverLevel());
        if (!data.available()) return;
        List<String> args = List.of(input.split("\t", -1));
        if (args.size() > 40) return;
        try {
            if (action.equals("yard")) {
                YardPanel.open(player);
            } else if (action.startsWith("yard.")) {
                YardPanel.act(player, action.substring(5), revision, args);
            } else if (Yard.isolated(player.level())) {
                player.displayClientMessage(Component.literal("造车期间请使用 Y 面板"), true);
            } else if (action.equals("fire")) {
                TrainCombat.fire(player, input);
            } else if (action.equals("power") || action.startsWith("power.")) {
                PowerService.action(player, data, action.equals("power") ? "" : action.substring(6), revision, args);
            } else if (action.equals("side.ready")) {
                SidePackets.acknowledge(player, revision, input);
            } else if (action.equals("editor")) {
                if (Workshop.allowed(player)) data.editor.open(player);
                else player.displayClientMessage(Component.literal("需要 OP 2 权限"), true);
            } else if (action.startsWith("edit.") && Workshop.allowed(player)) {
                data.editor.act(player, action.substring(5), revision, args);
            }
        } catch (IllegalArgumentException | IllegalStateException | IndexOutOfBoundsException e) {
            player.sendSystemMessage(Component.literal("§c" + message(e)));
        }
    }

    static String message(RuntimeException e) {
        if (e instanceof NumberFormatException) return "请输入范围内的整数";
        if (e instanceof IndexOutOfBoundsException) return "选项已改变，请刷新";
        String text = e.getMessage();
        return text == null ? "无法执行操作" : text.substring(0, Math.min(512, text.length()));
    }
}
