package com.mike5321.appletrain.event;

import com.mike5321.appletrain.api.event.AllowPlayerPunchingEvent;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.PassengerInventory;
import com.mike5321.appletrain.game.gamemode.JourneyGameMode;
import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.registry.ModItemTags;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.registry.ModSounds;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.util.AdventureUsable;
import com.mike5321.appletrain.util.PoisonUtils;
import com.mike5321.appletrain.util.Scheduler;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingSwapItemsEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.CanContinueSleepingEvent;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.PlayerSetSpawnEvent;
import net.neoforged.neoforge.event.entity.player.PlayerWakeUpEvent;
import net.neoforged.neoforge.event.entity.player.UseItemOnBlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.jetbrains.annotations.NotNull;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Native NeoForge common/server gameplay event handler.
 * Replaces Wathe's ItemEntityMixin, ServerPlayerEntityMixin (spawn/day-sleep),
 * ItemStackMixin (AdventureUsable), and the attack/eat/sleep-poison parts of PlayerEntityMixin.
 */
public final class GameplayEventHandler {
    private static final Map<UUID, Scheduler.ScheduledTask> BED_POISON_TASKS = new ConcurrentHashMap<>();

    private GameplayEventHandler() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener((EntityJoinLevelEvent event) -> {
            if (!event.getLevel().isClientSide && !event.loadedFromDisk()) {
                GameFunctions.markRoundEntity(event.getEntity());
            }
        });
        NeoForge.EVENT_BUS.addListener(GameplayEventHandler::onAttackEntity);
        NeoForge.EVENT_BUS.addListener(GameplayEventHandler::onItemUseFinish);
        NeoForge.EVENT_BUS.addListener(GameplayEventHandler::onItemEntityPickupPre);
        NeoForge.EVENT_BUS.addListener((LivingSwapItemsEvent.Hands e) -> {
            if (e.getEntity() instanceof Player p && PassengerInventory.active(p)) e.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener(GameplayEventHandler::onPlayerSetSpawn);
        NeoForge.EVENT_BUS.addListener(GameplayEventHandler::onCanPlayerSleep);
        NeoForge.EVENT_BUS.addListener(GameplayEventHandler::onCanContinueSleeping);
        NeoForge.EVENT_BUS.addListener(GameplayEventHandler::onPlayerWakeUp);
        NeoForge.EVENT_BUS.addListener(GameplayEventHandler::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(GameplayEventHandler::onUseItemOnBlock);
        NeoForge.EVENT_BUS.addListener(GameplayEventHandler::onRightClickItem);
        NeoForge.EVENT_BUS.addListener(GameplayEventHandler::onEntityInteract);
        NeoForge.EVENT_BUS.addListener(GameplayEventHandler::onItemToss);
        NeoForge.EVENT_BUS.addListener(GameplayEventHandler::onServerChat);
        NeoForge.EVENT_BUS.addListener(GameplayEventHandler::onServerStopping);
    }

    /**
     * Replaces PlayerEntityMixin.attack:
     * - Downed players cannot attack.
     * - Full-charge Bat swings eliminate/down target players immediately.
     * - Alive survival/adventure players cannot punch unless holding a Knife or permitted by AllowPlayerPunchingEvent.
     */
    private static void onAttackEntity(final AttackEntityEvent event) {
        Player attacker = event.getEntity();
        if (GameFunctions.isPlayerDowned(attacker)) {
            event.setCanceled(true);
            return;
        }
        if (com.mike5321.appletrain.train.TrainService.relaxed(attacker)) return;
        Entity target = event.getTarget();

        if (attacker.getMainHandItem().is(ModItems.BAT.get())
                && target instanceof Player playerTarget
                && attacker.getAttackStrengthScale(0.5F) >= 1.0F) {
            if (!attacker.level().isClientSide) {
                GameFunctions.killPlayer(playerTarget, true, attacker, GameConstants.DeathReasons.BAT);
            }
            attacker.level().playSound(
                    attacker,
                    playerTarget.getX(), playerTarget.getEyeY(), playerTarget.getZ(),
                    ModSounds.ITEM_BAT_HIT.get(), SoundSource.PLAYERS,
                    3.0F, 1.0F
            );
            event.setCanceled(true);
            return;
        }

        if (GameFunctions.isPlayerAliveAndSurvival(attacker)
                && !attacker.getMainHandItem().is(ModItems.KNIFE.get())
                && !(target instanceof Player playerTarget && AllowPlayerPunchingEvent.check(attacker, playerTarget))) {
            event.setCanceled(true);
        }
    }

    /**
     * Replaces PlayerEntityMixin.eatFood hooks:
     * - Consuming any food/cocktail tagged with POISONER poisons the consumer on the server.
     */
    private static void onItemUseFinish(final LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        ItemStack consumed = event.getItem();
        if (consumed.getFoodProperties(player) == null) {
            return;
        }

        if (player instanceof ServerPlayer serverPlayer) {
            String poisonerRaw = consumed.get(ModDataComponents.POISONER.get());
            if (poisonerRaw != null && !poisonerRaw.isEmpty()) {
                UUID poisonerUuid = null;
                try {
                    poisonerUuid = UUID.fromString(poisonerRaw);
                } catch (IllegalArgumentException ignored) {
                    // Fall back to anonymous poisoner if component contains malformed UUID
                }
                PoisonUtils.applyPoison(serverPlayer, poisonerUuid);
            }
        }
    }

    /**
     * Replaces ItemEntityMixin:
     * - Downed players cannot pick up items.
     * - Only creative players or innocent players who did not drop the gun and do not already carry a gun may pick up guns.
     */
    private static void onItemEntityPickupPre(final ItemEntityPickupEvent.Pre event) {
        Player player = event.getPlayer();
        if (GameFunctions.isPlayerDowned(player)) {
            event.setCanPickup(TriState.FALSE);
            return;
        }
        if (PassengerInventory.active(player) && PassengerInventory.free(player.getInventory()) < 0) {
            event.setCanPickup(TriState.FALSE);
            return;
        }
        ItemEntity itemEntity = event.getItemEntity();
        if (com.mike5321.appletrain.train.TrainService.relaxed(player)) return;
        if (player.isCreative() || !itemEntity.getItem().is(ModItemTags.GUNS)) {
            return;
        }

        GameState gameState = player.level().getData(ModAttachments.GAME_STATE);
        boolean canPickUpGun = (gameState.isInnocent(player) || gameState.journey().people().contains(player.getUUID()))
                && !player.equals(itemEntity.getOwner())
                && !player.getInventory().contains(stack -> stack.is(ModItemTags.GUNS));
        if (!canPickUpGun) {
            event.setCanPickup(TriState.FALSE);
        }
    }

    /**
     * Replaces ServerPlayerEntityMixin.wathe$disableSetSpawnpoint:
     * Sleeping in train beds never overwrites the player's respawn point.
     */
    private static void onPlayerSetSpawn(final PlayerSetSpawnEvent event) {
        if (!event.isForced()) {
            event.setCanceled(true);
        }
    }

    /**
     * Replaces ServerPlayerEntityMixin.wathe$allowSleepingAtAnyTime:
     * Players can sleep in beds even during daytime.
     */
    private static void onCanPlayerSleep(final CanPlayerSleepEvent event) {
        if (event.getProblem() == Player.BedSleepingProblem.NOT_POSSIBLE_NOW) {
            event.setProblem(null);
        }
    }

    /**
     * Replaces PlayerEntityMixin.wathe$cancelWakingUpPlayers:
     * Players stay asleep in beds even when it is daytime.
     */
    private static void onCanContinueSleeping(final CanContinueSleepingEvent event) {
        if (event.getEntity() instanceof Player && event.getProblem() == Player.BedSleepingProblem.NOT_POSSIBLE_NOW) {
            event.setContinueSleeping(true);
        }
    }

    /**
     * Replaces PlayerEntityMixin.wathe$poisonSleep wakeup cancellation.
     */
    private static void onPlayerWakeUp(final PlayerWakeUpEvent event) {
        cancelBedPoison(event.getEntity().getUUID());
    }

    private static void onPlayerLoggedOut(final PlayerEvent.PlayerLoggedOutEvent event) {
        cancelBedPoison(event.getEntity().getUUID());
        if (event.getEntity() instanceof ServerPlayer p) {
            p.serverLevel().getData(ModAttachments.GAME_STATE).journey().disconnect(p.getUUID());
        }
    }

    private static void onServerStopping(final ServerStoppingEvent event) {
        for (Scheduler.ScheduledTask task : BED_POISON_TASKS.values()) {
            task.cancel();
        }
        BED_POISON_TASKS.clear();
    }

    /**
     * Schedules a bed scorpion sting check 40 ticks after a player successfully falls asleep.
     */
    public static void scheduleBedPoison(@NotNull ServerPlayer player) {
        UUID uuid = player.getUUID();
        cancelBedPoison(uuid);
        Scheduler.ScheduledTask task = Scheduler.schedule(() -> {
            BED_POISON_TASKS.remove(uuid);
            PoisonUtils.bedPoison(player);
        }, 40);
        BED_POISON_TASKS.put(uuid, task);
    }

    public static void cancelBedPoison(@NotNull UUID playerUuid) {
        Scheduler.ScheduledTask existing = BED_POISON_TASKS.remove(playerUuid);
        if (existing != null) {
            existing.cancel();
        }
    }

    /**
     * Replaces ItemStackMixin natively across both client and server:
     * Allows {@link AdventureUsable} items (Crowbar, Lockpick, Key, Firecracker, Note) to invoke {@code useOn}
     * even when the player is in Adventure mode ({@code !mayBuild}).
     */
    private static void onUseItemOnBlock(final UseItemOnBlockEvent event) {
        Player player = event.getPlayer();
        if (player != null && GameFunctions.isPlayerDowned(player)) {
            event.cancelWithResult(ItemInteractionResult.FAIL);
            return;
        }
        if (event.getUsePhase() != UseItemOnBlockEvent.UsePhase.ITEM_AFTER_BLOCK) {
            return;
        }
        ItemStack stack = event.getItemStack();
        if (player == null || player.getAbilities().mayBuild || !(stack.getItem() instanceof AdventureUsable)) {
            return;
        }

        ItemStack copy = stack.copy();
        InteractionResult result = stack.getItem().useOn(event.getUseOnContext());
        if (stack.isEmpty()) {
            EventHooks.onPlayerDestroyItem(player, copy, event.getHand());
        }
        if (result.indicateItemUse()) {
            player.awardStat(Stats.ITEM_USED.get(stack.getItem()));
        }
        event.cancelWithResult(toItemInteractionResult(result));
    }

    private static void onRightClickItem(final PlayerInteractEvent.RightClickItem event) {
        if (GameFunctions.isPlayerDowned(event.getEntity())) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
        }
    }

    private static void onEntityInteract(final PlayerInteractEvent.EntityInteract event) {
        Player player = event.getEntity();
        if (GameFunctions.isPlayerDowned(player)) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
            return;
        }
        if (event.getHand() == InteractionHand.MAIN_HAND && player instanceof ServerPlayer actor
                && event.getTarget() instanceof ServerPlayer target && JourneyGameMode.interact(actor, target)) {
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
            return;
        }
        // Sneak + Right-Click a downed player toggles dragging (unless holding BodyBag or weapons)
        if (event.getHand() == InteractionHand.MAIN_HAND
                && player.isShiftKeyDown()
                && event.getTarget() instanceof ServerPlayer target
                && GameFunctions.isPlayerDowned(target)
                && player instanceof ServerPlayer serverActor) {
            ItemStack held = player.getMainHandItem();
            if (!held.is(ModItems.BODY_BAG.get())
                    && !held.is(ModItems.KNIFE.get())
                    && !held.is(ModItemTags.GUNS)) {
                PlayerDownedState.toggleDrag(serverActor, target);
                event.setCancellationResult(InteractionResult.SUCCESS);
                event.setCanceled(true);
            }
        }
    }

    private static void onItemToss(final ItemTossEvent event) {
        Player player = event.getPlayer();
        if (GameFunctions.isPlayerDowned(player)) {
            event.setCanceled(true);
            if (!player.level().isClientSide) {
                player.getInventory().add(event.getEntity().getItem());
            }
        }
    }

    private static void onServerChat(final ServerChatEvent event) {
        if (GameFunctions.isPlayerDowned(event.getPlayer())) {
            event.setCanceled(true);
        }
    }

    private static ItemInteractionResult toItemInteractionResult(InteractionResult result) {
        return switch (result) {
            case SUCCESS, SUCCESS_NO_ITEM_USED -> ItemInteractionResult.SUCCESS;
            case CONSUME -> ItemInteractionResult.CONSUME;
            case CONSUME_PARTIAL -> ItemInteractionResult.CONSUME_PARTIAL;
            case PASS -> ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            case FAIL -> ItemInteractionResult.FAIL;
        };
    }
}
