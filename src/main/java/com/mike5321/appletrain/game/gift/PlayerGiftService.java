package com.mike5321.appletrain.game.gift;

import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.PassengerInventory;
import com.mike5321.appletrain.game.story.JourneyState;
import com.mike5321.appletrain.network.GiftOfferView;
import com.mike5321.appletrain.network.GiftSyncS2CPayload;
import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.registry.ModItemTags;
import com.mike5321.appletrain.registry.ModItems;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server-authoritative face-to-face gifting service for non-story physical items
 * (keys, medkits, drinks, notes, crowbars, etc.).
 * <p>
 * Offers are transient in memory (never persisted across restarts so old tokens cannot replay).
 * Items remain in the sender's inventory until the recipient explicitly accepts and all conservation,
 * proximity, capacity, and gun-limit checks pass atomically on the server thread.
 */
public final class PlayerGiftService {
    public static final int OFFER_TIMEOUT_TICKS = 20 * 30;
    public static final double MAX_RANGE_SQR = 25.0;

    private static final Map<ResourceKey<Level>, Map<UUID, Offer>> OFFERS = new HashMap<>();

    public record Outcome(boolean success, String message, @Nullable UUID offerId) {}

    private static final class Offer {
        final UUID id = UUID.randomUUID();
        final UUID senderUuid;
        final String senderName;
        final UUID recipientUuid;
        final String recipientName;
        final int sourceSlot;
        final ItemStack snapshot;
        final long expiresAt;

        Offer(ServerPlayer sender, ServerPlayer recipient, int sourceSlot, ItemStack unitSnapshot, long expiresAt) {
            this.senderUuid = sender.getUUID();
            this.senderName = sender.getGameProfile().getName();
            this.recipientUuid = recipient.getUUID();
            this.recipientName = recipient.getGameProfile().getName();
            this.sourceSlot = sourceSlot;
            this.snapshot = unitSnapshot;
            this.expiresAt = expiresAt;
        }

        boolean involves(UUID playerId) {
            return senderUuid.equals(playerId) || recipientUuid.equals(playerId);
        }
    }

    private PlayerGiftService() {
    }

    /** Returns true if a non-story physical stack may be gifted face-to-face. */
    public static boolean isGiftable(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (JourneyState.boundItem(stack)) {
            return false;
        }
        return !stack.is(ModItems.HOST_BOOK.get())
                && !stack.is(ModItems.TRAIN_CONSOLE.get())
                && !stack.is(ModItems.TRAIN_WAND.get())
                && !stack.is(ModItems.BLACKOUT.get())
                && !stack.is(ModItems.THROWN_GRENADE.get());
    }

    public static int maxGiftSlot(Player player) {
        return PassengerInventory.active(player) ? PassengerInventory.SIZE : 36;
    }

    public static boolean hasSpaceFor(Player recipient, ItemStack unit) {
        Inventory inv = recipient.getInventory();
        if (PassengerInventory.active(recipient)) {
            return PassengerInventory.free(inv) >= 0;
        }
        if (inv.getFreeSlot() >= 0) {
            return true;
        }
        if (!unit.isStackable()) {
            return false;
        }
        for (int i = 0; i < 36; i++) {
            ItemStack existing = inv.getItem(i);
            if (!existing.isEmpty()
                    && ItemStack.isSameItemSameComponents(existing, unit)
                    && existing.getCount() < Math.min(existing.getMaxStackSize(), inv.getMaxStackSize())) {
                return true;
            }
        }
        return false;
    }

    public static boolean violatesGunLimit(Player recipient, ItemStack unit) {
        return !recipient.isCreative()
                && unit.is(ModItemTags.GUNS)
                && recipient.getInventory().contains(s -> s.is(ModItemTags.GUNS));
    }

    private static boolean canInteract(ServerPlayer a, ServerPlayer b) {
        return a != null && b != null && a != b
                && a.level() == b.level()
                && a.isAlive() && b.isAlive()
                && !a.isSpectator() && !b.isSpectator()
                && !a.isSleeping() && !b.isSleeping()
                && !GameFunctions.isPlayerDowned(a) && !GameFunctions.isPlayerDowned(b)
                && !b.isInvisibleTo(a)
                && a.distanceToSqr(b) <= MAX_RANGE_SQR
                && a.hasLineOfSight(b) && b.hasLineOfSight(a);
    }

    private static Map<UUID, Offer> levelOffers(ServerLevel level) {
        return OFFERS.computeIfAbsent(level.dimension(), k -> new LinkedHashMap<>());
    }

    private static ItemStack sanitizePreview(ItemStack unit) {
        ItemStack copy = unit.copyWithCount(1);
        copy.remove(ModDataComponents.POISONER.get());
        return copy;
    }

    private static boolean matchesSourceSlot(ServerPlayer sender, Offer offer) {
        if (offer.sourceSlot < 0 || offer.sourceSlot >= maxGiftSlot(sender)) {
            return false;
        }
        ItemStack current = sender.getInventory().getItem(offer.sourceSlot);
        return !current.isEmpty()
                && current.getCount() >= 1
                && isGiftable(current)
                && ItemStack.isSameItemSameComponents(current, offer.snapshot);
    }

    public static Outcome offerItem(ServerPlayer sender, ServerPlayer recipient, int slot) {
        ServerLevel level = sender.serverLevel();
        if (!canInteract(sender, recipient)) {
            return fail(sender, "请与对方在五格内、视线无遮挡时面对面赠送。");
        }
        if (slot < 0 || slot >= maxGiftSlot(sender)) {
            return fail(sender, "该物品栏位不可赠送。");
        }
        Map<UUID, Offer> offers = levelOffers(level);
        for (Offer existing : offers.values()) {
            if (existing.senderUuid.equals(sender.getUUID())) {
                return fail(sender, "你已有待对方确认的赠送，请先撤回或等待完成。");
            }
        }
        ItemStack stack = sender.getInventory().getItem(slot);
        if (stack.isEmpty()) {
            return fail(sender, "该栏位没有可赠送的物品。");
        }
        if (JourneyState.boundItem(stack)) {
            return fail(sender, "剧情道具与钱袋请通过剧情交物办理。");
        }
        if (!isGiftable(stack)) {
            return fail(sender, "该物品无法转交给其他乘客。");
        }
        ItemStack unit = stack.copyWithCount(1);
        if (violatesGunLimit(recipient, unit)) {
            return fail(sender, "对方已持有枪械，无法再接收枪械。");
        }

        long expiresAt = level.getGameTime() + OFFER_TIMEOUT_TICKS;
        Offer offer = new Offer(sender, recipient, slot, unit, expiresAt);
        offers.put(offer.id, offer);

        String itemName = unit.getHoverName().getString();
        String senderFeedback = "已向 " + offer.recipientName + " 发起赠送「" + itemName + "」，等候对方收下。";
        syncPlayer(sender, senderFeedback);
        syncPlayer(recipient, "");
        recipient.sendSystemMessage(Component.literal("§6随身赠送 · §r" + offer.senderName
                + " 想将「" + itemName + "」交给你，对准对方长按 [F] 即可收下或婉拒。"));
        return new Outcome(true, senderFeedback, offer.id);
    }

    public static Outcome acceptItem(ServerPlayer recipient, ServerPlayer sender, UUID offerId) {
        ServerLevel level = recipient.serverLevel();
        Map<UUID, Offer> offers = levelOffers(level);
        Offer offer = offers.get(offerId);
        if (offer == null
                || !offer.recipientUuid.equals(recipient.getUUID())
                || !offer.senderUuid.equals(sender.getUUID())) {
            return fail(recipient, "该赠送请求已失效或已处理。");
        }
        if (level.getGameTime() >= offer.expiresAt) {
            offers.remove(offerId);
            notifyCancelled(level, offer, "赠送请求已过期，物品仍归原主。");
            return new Outcome(false, "赠送请求已过期，物品仍归原主。", null);
        }
        if (!canInteract(sender, recipient)) {
            return fail(recipient, "请双方在五格内、视线无遮挡时确认收下。");
        }
        if (!matchesSourceSlot(sender, offer)) {
            offers.remove(offerId);
            notifyCancelled(level, offer, "原物品已变动，本次赠送已取消。");
            return new Outcome(false, "原物品已变动，本次赠送已取消。", null);
        }
        if (violatesGunLimit(recipient, offer.snapshot)) {
            return fail(recipient, "你已持有枪械，无法再接收枪械。");
        }
        if (!hasSpaceFor(recipient, offer.snapshot)) {
            return fail(recipient, "随身行囊已满，请先腾出一格后再收下。");
        }

        // Atomic transfer with rollback guard so items are strictly conserved.
        Inventory senderInv = sender.getInventory();
        ItemStack source = senderInv.getItem(offer.sourceSlot);
        ItemStack transferred = source.split(1);
        if (source.isEmpty()) {
            senderInv.setItem(offer.sourceSlot, ItemStack.EMPTY);
        }
        boolean inserted = PassengerInventory.active(recipient)
                ? PassengerInventory.insert(recipient.getInventory(), -1, transferred)
                : recipient.getInventory().add(transferred);
        if (!inserted || !transferred.isEmpty()) {
            if (senderInv.getItem(offer.sourceSlot).isEmpty()) {
                senderInv.setItem(offer.sourceSlot, transferred);
            } else {
                senderInv.getItem(offer.sourceSlot).grow(transferred.getCount());
            }
            senderInv.setChanged();
            return fail(recipient, "接收失败，请先腾出快捷栏空位。");
        }

        offers.remove(offerId);
        senderInv.setChanged();
        recipient.getInventory().setChanged();
        sender.inventoryMenu.broadcastChanges();
        recipient.inventoryMenu.broadcastChanges();

        level.playSound(null, sender.getX(), sender.getEyeY(), sender.getZ(),
                SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.5f, 1.15f);
        level.playSound(null, recipient.getX(), recipient.getEyeY(), recipient.getZ(),
                SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.5f, 1.15f);

        String itemName = offer.snapshot.getHoverName().getString();
        String recipientMsg = "已收下来自 " + offer.senderName + " 的「" + itemName + "」。";
        String senderMsg = offer.recipientName + " 已收下「" + itemName + "」。";
        syncPlayer(recipient, recipientMsg);
        syncPlayer(sender, senderMsg);
        recipient.sendSystemMessage(Component.literal("§6随身赠送 · §r" + recipientMsg));
        sender.sendSystemMessage(Component.literal("§6随身赠送 · §r" + senderMsg));
        return new Outcome(true, recipientMsg, offerId);
    }

    public static Outcome cancelItem(ServerPlayer actor, UUID offerId) {
        ServerLevel level = actor.serverLevel();
        Map<UUID, Offer> offers = levelOffers(level);
        Offer offer = offers.get(offerId);
        if (offer == null || !offer.involves(actor.getUUID())) {
            return fail(actor, "该赠送请求已失效。");
        }
        offers.remove(offerId);
        boolean bySender = offer.senderUuid.equals(actor.getUUID());
        String itemName = offer.snapshot.getHoverName().getString();
        String actorMsg = bySender ? "已撤回「" + itemName + "」的赠送。" : "已婉拒「" + itemName + "」。";
        String peerMsg = bySender
                ? offer.senderName + " 撤回了「" + itemName + "」的赠送。"
                : offer.recipientName + " 婉拒了「" + itemName + "」。";

        syncPlayer(actor, actorMsg);
        ServerPlayer peer = level.getServer().getPlayerList().getPlayer(bySender ? offer.recipientUuid : offer.senderUuid);
        if (peer != null && peer.level() == level) {
            syncPlayer(peer, peerMsg);
            peer.sendSystemMessage(Component.literal("§6随身赠送 · §r" + peerMsg));
        }
        return new Outcome(true, actorMsg, offerId);
    }

    public static void tick(ServerLevel level) {
        Map<UUID, Offer> offers = OFFERS.get(level.dimension());
        if (offers == null || offers.isEmpty()) {
            return;
        }
        long now = level.getGameTime();
        List<Offer> expired = new ArrayList<>();
        List<Offer> invalidated = new ArrayList<>();
        Iterator<Offer> it = offers.values().iterator();
        while (it.hasNext()) {
            Offer offer = it.next();
            if (now >= offer.expiresAt) {
                it.remove();
                expired.add(offer);
                continue;
            }
            if (now % 10 == 0) {
                ServerPlayer sender = level.getServer().getPlayerList().getPlayer(offer.senderUuid);
                ServerPlayer recipient = level.getServer().getPlayerList().getPlayer(offer.recipientUuid);
                if (sender == null || recipient == null
                        || sender.level() != level || recipient.level() != level
                        || !sender.isAlive() || !recipient.isAlive()
                        || sender.isSpectator() || recipient.isSpectator()
                        || GameFunctions.isPlayerDowned(sender) || GameFunctions.isPlayerDowned(recipient)
                        || !matchesSourceSlot(sender, offer)) {
                    it.remove();
                    invalidated.add(offer);
                }
            }
        }
        for (Offer offer : expired) {
            notifyCancelled(level, offer, "「" + offer.snapshot.getHoverName().getString() + "」赠送已过期。");
        }
        for (Offer offer : invalidated) {
            notifyCancelled(level, offer, "「" + offer.snapshot.getHoverName().getString() + "」赠送条件已变化，已自动取消。");
        }
    }

    public static void onPlayerLeave(ServerPlayer player) {
        onPlayerLeave(player.serverLevel(), player.getUUID());
    }

    public static void onPlayerLeave(ServerLevel level, UUID playerId) {
        cancelAllFor(level, playerId, "对方已离开，随身赠送已取消。");
    }

    public static void reset(ServerLevel level) {
        Map<UUID, Offer> offers = OFFERS.remove(level.dimension());
        if (offers == null || offers.isEmpty()) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            syncPlayer(player, "");
        }
    }

    public static void clearAll() {
        OFFERS.clear();
    }

    private static void cancelAllFor(ServerLevel level, UUID playerId, String reason) {
        Map<UUID, Offer> offers = OFFERS.get(level.dimension());
        if (offers == null || offers.isEmpty()) {
            return;
        }
        List<Offer> removed = new ArrayList<>();
        Iterator<Offer> it = offers.values().iterator();
        while (it.hasNext()) {
            Offer offer = it.next();
            if (offer.involves(playerId)) {
                it.remove();
                removed.add(offer);
            }
        }
        for (Offer offer : removed) {
            notifyCancelled(level, offer, reason);
        }
    }

    private static void notifyCancelled(ServerLevel level, Offer offer, String reason) {
        ServerPlayer sender = level.getServer().getPlayerList().getPlayer(offer.senderUuid);
        ServerPlayer recipient = level.getServer().getPlayerList().getPlayer(offer.recipientUuid);
        if (sender != null && sender.level() == level) {
            syncPlayer(sender, reason);
            sender.sendSystemMessage(Component.literal("§6随身赠送 · §r" + reason));
        }
        if (recipient != null && recipient.level() == level) {
            syncPlayer(recipient, reason);
            recipient.sendSystemMessage(Component.literal("§6随身赠送 · §r" + reason));
        }
    }

    public static void syncPlayer(ServerPlayer player, String feedback) {
        if (player.connection == null || !player.connection.hasChannel(GiftSyncS2CPayload.TYPE)) {
            return;
        }
        Map<UUID, Offer> offers = OFFERS.get(player.serverLevel().dimension());
        List<GiftOfferView> views = new ArrayList<>();
        if (offers != null) {
            UUID id = player.getUUID();
            for (Offer offer : offers.values()) {
                if (offer.senderUuid.equals(id)) {
                    views.add(new GiftOfferView(
                            offer.id,
                            offer.recipientUuid,
                            offer.recipientName,
                            false,
                            offer.snapshot.copyWithCount(1),
                            offer.sourceSlot,
                            offer.expiresAt
                    ));
                } else if (offer.recipientUuid.equals(id)) {
                    views.add(new GiftOfferView(
                            offer.id,
                            offer.senderUuid,
                            offer.senderName,
                            true,
                            sanitizePreview(offer.snapshot),
                            offer.sourceSlot,
                            offer.expiresAt
                    ));
                }
            }
        }
        PacketDistributor.sendToPlayer(player, new GiftSyncS2CPayload(views, feedback == null ? "" : feedback));
    }

    public static int activeOfferCount(ServerLevel level) {
        Map<UUID, Offer> offers = OFFERS.get(level.dimension());
        return offers == null ? 0 : offers.size();
    }

    private static Outcome fail(ServerPlayer actor, String reason) {
        syncPlayer(actor, reason);
        return new Outcome(false, reason, null);
    }
}
