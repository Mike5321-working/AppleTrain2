package com.mike5321.appletrain.state.player;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.Role;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.item.SkinnedItem;
import com.mike5321.appletrain.network.TaskCompletePayload;
import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.registry.ModItemTags;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.sync.PlayerStateKind;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.Util;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.util.INBTSerializable;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * Replaces Wathe's PlayerMoodComponent.
 * Manages civilian mood value, active tasks, and client-side psychosis item hallucinations.
 * Tasks are synced privately to the owning player while mood value is synced to tracking players too.
 */
public class PlayerMoodState implements INBTSerializable<CompoundTag> {
    private final Player player;
    public final Map<Task, TrainTask> tasks = new HashMap<>();
    public final Map<Task, Integer> timesGotten = new HashMap<>();
    private int nextTaskTimer = 0;
    private float mood = 1f;
    private final Map<UUID, ItemStack> psychosisItems = new HashMap<>();

    public PlayerMoodState(Player player) {
        this.player = player;
    }

    public void sync() {
        StateSyncManager.syncPlayerState(this.player, PlayerStateKind.MOOD);
    }

    public void reset() {
        this.tasks.clear();
        this.timesGotten.clear();
        this.nextTaskTimer = GameConstants.TIME_TO_FIRST_TASK;
        this.psychosisItems.clear();
        this.mood = 1f;
        this.sync();
    }

    private List<Item> getPsychosisItemPool() {
        return this.player.level().registryAccess()
                .lookupOrThrow(Registries.ITEM)
                .get(ModItemTags.PSYCHOSIS_ITEMS)
                .map(named -> named.stream().map(Holder::value).toList())
                .orElseGet(() -> {
                    AppleTrainMod.LOGGER.warn("Psychosis item tag {} is empty.", ModItemTags.PSYCHOSIS_ITEMS.location());
                    return List.of();
                });
    }

    public void clientTick() {
        if (!this.player.level().getData(ModAttachments.GAME_STATE).isRunning()
                || !GameplayHooks.isPlayerAliveAndSurvival(this.player)) {
            if (!this.psychosisItems.isEmpty()) {
                this.psychosisItems.clear();
            }
            return;
        }
        if (!this.tasks.isEmpty()) {
            this.drainMoodLocally(this.tasks.size() * GameConstants.MOOD_DRAIN);
        }

        if (this.player.isLocalPlayer() && this.isLowerThanMid()) {
            List<Item> taggedItems = null;
            for (Player other : this.player.level().players()) {
                if (!other.equals(this.player)
                        && this.player.level().getRandom().nextInt(GameConstants.ITEM_PSYCHOSIS_REROLL_TIME) == 0) {
                    if (taggedItems == null) {
                        taggedItems = this.getPsychosisItemPool();
                    }
                    ItemStack psychosisStack;
                    if (!taggedItems.isEmpty() && this.player.getRandom().nextFloat() < GameConstants.ITEM_PSYCHOSIS_CHANCE) {
                        Item item = Util.getRandom(taggedItems, this.player.getRandom());
                        psychosisStack = new ItemStack(item);
                    } else {
                        psychosisStack = other.getMainHandItem().copy();
                    }
                    if (psychosisStack.getItem() instanceof SkinnedItem) {
                        psychosisStack.set(ModDataComponents.OWNER.get(), other.getStringUUID());
                    }
                    this.psychosisItems.put(other.getUUID(), psychosisStack);
                }
            }
        } else if (!this.psychosisItems.isEmpty()) {
            this.psychosisItems.clear();
        }
    }

    public void serverTick() {
        GameState gameState = this.player.level().getData(ModAttachments.GAME_STATE);
        if (!gameState.isRunning() || !GameplayHooks.isPlayerAliveAndSurvival(this.player)) {
            return;
        }

        boolean shouldSync = false;
        if (!this.tasks.isEmpty()) {
            this.drainMoodLocally(this.tasks.size() * GameConstants.MOOD_DRAIN);
            if (this.player.level().getGameTime() % 20 == 0) {
                shouldSync = true;
            }
        }

        this.nextTaskTimer--;
        if (this.nextTaskTimer <= 0) {
            TrainTask task = this.generateTask();
            if (task != null) {
                this.tasks.put(task.getType(), task);
                this.timesGotten.put(task.getType(), this.timesGotten.getOrDefault(task.getType(), 1) + 1);
            }
            this.nextTaskTimer = (int) (this.player.getRandom().nextFloat()
                    * (GameConstants.MAX_TASK_COOLDOWN - GameConstants.MIN_TASK_COOLDOWN)
                    + GameConstants.MIN_TASK_COOLDOWN);
            this.nextTaskTimer = Math.max(this.nextTaskTimer, 2);
            shouldSync = true;
        }

        List<Task> removals = new ArrayList<>();
        for (TrainTask task : this.tasks.values()) {
            task.tick(this.player);
            if (task.isFulfilled(this.player)) {
                removals.add(task.getType());
                this.drainMoodLocally(-GameConstants.MOOD_GAIN);
                if (this.player instanceof ServerPlayer serverPlayer) {
                    PacketDistributor.sendToPlayer(serverPlayer, new TaskCompletePayload());
                }
                shouldSync = true;
            }
        }
        for (Task task : removals) {
            this.tasks.remove(task);
        }

        if (shouldSync) {
            this.sync();
        }
    }

    private void drainMoodLocally(float delta) {
        Role role = this.player.level().getData(ModAttachments.GAME_STATE).getRole(this.player);
        if (role != null && role.getMoodType() == Role.MoodType.REAL) {
            this.mood = Mth.clamp(this.mood - delta, 0f, 1f);
        } else {
            this.mood = 1f;
        }
    }

    private @Nullable TrainTask generateTask() {
        if (!this.tasks.isEmpty()) {
            return null;
        }
        Map<Task, Float> weights = new HashMap<>();
        float total = 0f;
        for (Task task : Task.values()) {
            if (this.tasks.containsKey(task)) {
                continue;
            }
            float weight = 1f / this.timesGotten.getOrDefault(task, 1);
            weights.put(task, weight);
            total += weight;
        }
        float roll = this.player.getRandom().nextFloat() * total;
        for (Map.Entry<Task, Float> entry : weights.entrySet()) {
            roll -= entry.getValue();
            if (roll <= 0) {
                return switch (entry.getKey()) {
                    case SLEEP -> new SleepTask(GameConstants.SLEEP_TASK_DURATION);
                    case OUTSIDE -> new OutsideTask(GameConstants.OUTSIDE_TASK_DURATION);
                    case EAT -> new EatTask();
                    case DRINK -> new DrinkTask();
                };
            }
        }
        return null;
    }

    public float getMood() {
        GameState gameState = this.player.level().getData(ModAttachments.GAME_STATE);
        Role role = gameState.getRole(this.player);
        // Remote mood is already filtered by the server. Their role is generally private.
        if (gameState.isRunning() && ((this.player.level().isClientSide && !this.player.isLocalPlayer())
                || (role != null && role.getMoodType() == Role.MoodType.REAL))) {
            return this.mood;
        }
        return 1f;
    }

    public void setMood(float mood) {
        Role role = this.player.level().getData(ModAttachments.GAME_STATE).getRole(this.player);
        if (role != null && role.getMoodType() == Role.MoodType.REAL) {
            this.mood = Mth.clamp(mood, 0f, 1f);
        } else {
            this.mood = 1f;
        }
        this.sync();
    }

    public void eatFood() {
        if (this.tasks.get(Task.EAT) instanceof EatTask eatTask) {
            eatTask.fulfilled = true;
        }
    }

    public void drinkCocktail() {
        if (this.tasks.get(Task.DRINK) instanceof DrinkTask drinkTask) {
            drinkTask.fulfilled = true;
        }
    }

    public boolean isLowerThanMid() {
        return this.getMood() < GameConstants.MID_MOOD_THRESHOLD;
    }

    public boolean isLowerThanDepressed() {
        return this.getMood() < GameConstants.DEPRESSIVE_MOOD_THRESHOLD;
    }

    public Map<UUID, ItemStack> getPsychosisItems() {
        return this.psychosisItems;
    }

    public CompoundTag writeSyncTag(boolean includePrivateTasks) {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("mood", this.mood);
        if (includePrivateTasks) {
            ListTag taskList = new ListTag();
            for (TrainTask task : this.tasks.values()) {
                taskList.add(task.toNbt());
            }
            tag.put("tasks", taskList);
        }
        return tag;
    }

    public void readSyncTag(@NotNull CompoundTag tag) {
        this.mood = tag.contains("mood", Tag.TAG_FLOAT) ? tag.getFloat("mood") : 1f;
        if (this.mood >= GameConstants.MID_MOOD_THRESHOLD && !this.psychosisItems.isEmpty()) {
            this.psychosisItems.clear();
        }
        if (tag.contains("tasks", Tag.TAG_LIST)) {
            this.tasks.clear();
            for (Tag element : tag.getList("tasks", Tag.TAG_COMPOUND)) {
                if (element instanceof CompoundTag compound && compound.contains("type")) {
                    int type = compound.getInt("type");
                    if (type < 0 || type >= Task.values().length) {
                        continue;
                    }
                    Task typeEnum = Task.values()[type];
                    this.tasks.put(typeEnum, typeEnum.fromNbt.apply(compound));
                }
            }
        }
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        CompoundTag tag = this.writeSyncTag(true);
        tag.putInt("nextTaskTimer", this.nextTaskTimer);
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.@NotNull Provider provider, @NotNull CompoundTag tag) {
        this.readSyncTag(tag);
        if (tag.contains("nextTaskTimer", Tag.TAG_INT)) {
            this.nextTaskTimer = tag.getInt("nextTaskTimer");
        }
    }

    public enum Task {
        SLEEP(nbt -> new SleepTask(nbt.getInt("timer"))),
        OUTSIDE(nbt -> new OutsideTask(nbt.getInt("timer"))),
        EAT(nbt -> new EatTask()),
        DRINK(nbt -> new DrinkTask());

        public final @NotNull Function<CompoundTag, TrainTask> fromNbt;

        Task(@NotNull Function<CompoundTag, TrainTask> fromNbt) {
            this.fromNbt = fromNbt;
        }
    }

    public static class SleepTask implements TrainTask {
        private int timer;

        public SleepTask(int time) {
            this.timer = time;
        }

        @Override
        public void tick(@NotNull Player player) {
            if (player.isSleeping() && this.timer > 0) {
                this.timer--;
            }
        }

        @Override
        public boolean isFulfilled(@NotNull Player player) {
            return this.timer <= 0;
        }

        @Override
        public String getName() {
            return "sleep";
        }

        @Override
        public Task getType() {
            return Task.SLEEP;
        }

        @Override
        public CompoundTag toNbt() {
            CompoundTag tag = new CompoundTag();
            tag.putInt("type", Task.SLEEP.ordinal());
            tag.putInt("timer", this.timer);
            return tag;
        }
    }

    public static class OutsideTask implements TrainTask {
        private int timer;

        public OutsideTask(int time) {
            this.timer = time;
        }

        @Override
        public void tick(@NotNull Player player) {
            if (AppleTrainMod.isSkyVisibleAdjacent(player) && this.timer > 0) {
                this.timer--;
            }
        }

        @Override
        public boolean isFulfilled(@NotNull Player player) {
            return this.timer <= 0;
        }

        @Override
        public String getName() {
            return "outside";
        }

        @Override
        public Task getType() {
            return Task.OUTSIDE;
        }

        @Override
        public CompoundTag toNbt() {
            CompoundTag tag = new CompoundTag();
            tag.putInt("type", Task.OUTSIDE.ordinal());
            tag.putInt("timer", this.timer);
            return tag;
        }
    }

    public static class EatTask implements TrainTask {
        public boolean fulfilled = false;

        @Override
        public boolean isFulfilled(@NotNull Player player) {
            return this.fulfilled;
        }

        @Override
        public String getName() {
            return "eat";
        }

        @Override
        public Task getType() {
            return Task.EAT;
        }

        @Override
        public CompoundTag toNbt() {
            CompoundTag tag = new CompoundTag();
            tag.putInt("type", Task.EAT.ordinal());
            return tag;
        }
    }

    public static class DrinkTask implements TrainTask {
        public boolean fulfilled = false;

        @Override
        public boolean isFulfilled(@NotNull Player player) {
            return this.fulfilled;
        }

        @Override
        public String getName() {
            return "drink";
        }

        @Override
        public Task getType() {
            return Task.DRINK;
        }

        @Override
        public CompoundTag toNbt() {
            CompoundTag tag = new CompoundTag();
            tag.putInt("type", Task.DRINK.ordinal());
            return tag;
        }
    }

    public interface TrainTask {
        default void tick(@NotNull Player player) {
        }

        boolean isFulfilled(@NotNull Player player);

        String getName();

        Task getType();

        CompoundTag toNbt();
    }
}
