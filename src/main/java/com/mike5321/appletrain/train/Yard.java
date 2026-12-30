package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/** Dimension boundary for private construction. Neither building nor testing grants a creative inventory. */
public final class Yard {
    public static final ResourceKey<Level> KEY = ResourceKey.create(Registries.DIMENSION, AppleTrainMod.id("yard"));
    public static final ResourceKey<Level> TRIAL = ResourceKey.create(Registries.DIMENSION, AppleTrainMod.id("trial"));
    private static final String STORED = "appletrain:yard";
    private static final String TRANSIT = "appletrain:yard_moving";

    private Yard() {}

    public static boolean building(Level l) { return l.dimension() == KEY; }
    public static boolean trial(Level l) { return l.dimension() == TRIAL; }
    public static boolean isolated(Level l) { return building(l) || trial(l); }
    public static boolean railway(Level l) { return l.dimension() == Level.OVERWORLD || trial(l); }

    static ServerLevel level(ServerPlayer p, ResourceKey<Level> key) {
        ServerLevel level = p.server.getLevel(key);
        if (level == null) throw new IllegalStateException("缺少维度 " + key.location() + "，请检查数据包");
        return level;
    }

    static YardBook book(ServerPlayer p) { return TrainData.get(p.server.overworld()).yard; }

    static void giveTool(ServerPlayer p, Item item, int slot, boolean select) {
        if (!p.getInventory().getItem(slot).is(item)) {
            p.getInventory().setItem(slot, new ItemStack(item));
            p.inventoryMenu.broadcastChanges();
        }
        if (select && p.getInventory().selected != slot) {
            p.getInventory().selected = slot;
            p.connection.send(new ClientboundSetCarriedItemPacket(slot));
        }
    }

    private static void openIsolatedTool(ServerPlayer sp, ItemStack stack) {
        if (trial(sp.level()) && stack.is(ModItems.TRAIN_REMOTE.get())) {
            TrainConsole.openTool(sp, "dispatch", false);
        } else if (stack.is(ModItems.YARD_PASS.get())) {
            TrainConsole.openTool(sp, "yard", false);
        }
    }

    static void register() {
        var bus = NeoForge.EVENT_BUS;
        bus.addListener((EntityTravelToDimensionEvent event) -> {
            if ((event.getDimension() == KEY || event.getDimension() == TRIAL || isolated(event.getEntity().level()))
                    && !event.getEntity().getPersistentData().getBoolean(TRANSIT)) event.setCanceled(true);
        });
        bus.addListener((LivingIncomingDamageEvent event) -> {
            if (isolated(event.getEntity().level())) event.setCanceled(true);
        });
        bus.addListener((EntityJoinLevelEvent event) -> {
            if (isolated(event.getLevel()) && !(event.getEntity() instanceof Player)) event.setCanceled(true);
        });
        bus.addListener((BlockEvent.BreakEvent event) -> {
            if (isolated(event.getPlayer().level())) event.setCanceled(true);
        });
        bus.addListener((BlockEvent.EntityPlaceEvent event) -> {
            if (event.getEntity() != null && isolated(event.getEntity().level())) event.setCanceled(true);
        });
        bus.addListener((PlayerInteractEvent.RightClickBlock event) -> {
            if (!isolated(event.getLevel())) return;
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            if (event.getHand() == InteractionHand.MAIN_HAND && event.getEntity() instanceof ServerPlayer sp) {
                openIsolatedTool(sp, event.getItemStack());
            }
        });
        bus.addListener((PlayerInteractEvent.RightClickItem event) -> {
            if (!isolated(event.getLevel())) return;
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            if (event.getHand() == InteractionHand.MAIN_HAND && event.getEntity() instanceof ServerPlayer sp) {
                openIsolatedTool(sp, event.getItemStack());
            }
        });
        bus.addListener((PlayerInteractEvent.EntityInteract event) -> {
            if (isolated(event.getLevel())) event.setCanceled(true);
        });
    }

    // Persist beside the player's own inventory, including across a death clone. There is no second world save
    // that can restore the same items twice if a player save happens between two different dimension saves.
    private static CompoundTag persisted(ServerPlayer p) {
        return p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
    }

    static boolean visiting(ServerPlayer p) {
        return p.getPersistentData().contains(Player.PERSISTED_NBT_TAG) && persisted(p).contains(STORED, Tag.TAG_COMPOUND);
    }

    public static void reconnect(ServerPlayer p) {
        p.getPersistentData().remove(TRANSIT);
        enforce(p);
        YardPanel.overlay(p);
    }

    private static void clear(ServerPlayer p) {
        p.stopUsingItem();
        p.closeContainer();
        p.inventoryMenu.setCarried(ItemStack.EMPTY);
        p.getInventory().clearContent();
        p.inventoryMenu.broadcastChanges();
    }

    static void checkEntry(ServerPlayer p) {
        if (building(p.level()) && visiting(p)) return;
        if (!p.isAlive() || p.isPassenger() || p.isSleeping() || p.isSpectator() || visiting(p)
                || p.level().dimension() != Level.OVERWORLD || TrainService.inRound(p)) {
            throw new IllegalStateException("请在主世界离车并结束对局后进入");
        }
        if (p.containerMenu != p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty()) {
            throw new IllegalStateException("请先关闭容器并放下手中物品");
        }
        for (int i = 1; i <= 4; i++) if (p.inventoryMenu.getSlot(i).hasItem()) throw new IllegalStateException("请先清空合成栏");
        var data = TrainData.get(p.serverLevel());
        if (data.boarding.containsKey(p.getUUID()) || data.active != null && data.active.intersects(p.getBoundingBox())) {
            throw new IllegalStateException("请先离开运行中的列车和站区");
        }
    }

    private static void stash(ServerPlayer p) {
        checkEntry(p);
        var t = new Workshop.ReturnPoint(p.level().dimension(), p.position(), p.getYRot(), p.getXRot()).save();
        t.put("Items", p.getInventory().save(new ListTag()));
        t.putInt("Selected", p.getInventory().selected);
        t.putString("Mode", p.gameMode.getGameModeForPlayer().getName());
        t.putFloat("Health", p.getHealth());
        t.putBoolean("MayFly", p.getAbilities().mayfly);
        t.putBoolean("Flying", p.getAbilities().flying);
        p.getFoodData().addAdditionalSaveData(t);
        var stored = persisted(p);
        stored.put(STORED, t);
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG, stored);
        clear(p);
        p.setGameMode(GameType.ADVENTURE);
    }

    private static void restore(ServerPlayer p) {
        var stored = persisted(p);
        if (!stored.contains(STORED)) return;
        var t = stored.getCompound(STORED);
        clear(p);
        p.setGameMode(GameType.byName(t.getString("Mode"), GameType.SURVIVAL));
        p.getInventory().load(t.getList("Items", Tag.TAG_COMPOUND));
        p.getInventory().selected = t.getInt("Selected");
        p.getFoodData().readAdditionalSaveData(t);
        p.setHealth(t.getFloat("Health"));
        p.getAbilities().mayfly = t.getBoolean("MayFly");
        p.getAbilities().flying = t.getBoolean("Flying");
        p.onUpdateAbilities();
        p.inventoryMenu.broadcastFullState();
        p.connection.send(new ClientboundSetCarriedItemPacket(p.getInventory().selected));
        stored.remove(STORED);
    }

    private static void transfer(ServerPlayer p, Runnable action) {
        p.getPersistentData().putBoolean(TRANSIT, true);
        try { action.run(); }
        finally { p.getPersistentData().remove(TRANSIT); }
    }

    static void move(ServerPlayer p, ServerLevel level, Vec3 destination, float yaw, float pitch) {
        transfer(p, () -> Workshop.teleport(p, level, destination, yaw, pitch));
        if (p.level() != level) throw new IllegalStateException("维度切换失败");
    }

    static void land(ServerPlayer p, YardBook.Author author) {
        ServerLevel target = level(p, KEY);
        var base = author.car().envelope.min();
        var feet = base.offset(1, 0, -7);
        if (!TemplateSnapshot.safe(target, feet)) throw new IllegalStateException("工位入口被占用 @" + feet.toShortString());
        if (trial(p.level())) clear(p);
        move(p, target, Vec3.atBottomCenterOf(feet), -36, -10);
        abilities(p, true);
        giveTool(p, ModItems.YARD_PASS.get(), 8, false);
    }

    static void enterSample(ServerPlayer p, TrainRun run) {
        stash(p);
        try { YardTrial.seat(p, run, 1); }
        finally { if (!isolated(p.level())) restore(p); }
    }

    static void enter(ServerPlayer p, YardBook.Author author) {
        if (building(p.level()) && visiting(p)) {
            land(p, author);
            return;
        }
        stash(p);
        try { land(p, author); }
        finally { if (!isolated(p.level())) restore(p); }
    }

    static void exit(ServerPlayer p) {
        if (!isolated(p.level())) throw new IllegalStateException("当前不在造车区");
        var point = visiting(p) ? Workshop.ReturnPoint.load(persisted(p).getCompound(STORED)) : null;
        transfer(p, () -> Workshop.returnToSafety(p, point));
        if (isolated(p.level())) throw new IllegalStateException("返回失败，物品仍暂存");
        restore(p);
        YardTrial.release(p);
        book(p).panels.remove(p.getUUID());
    }

    private static void abilities(ServerPlayer p, boolean build) {
        if (p.gameMode.getGameModeForPlayer() != GameType.ADVENTURE) p.setGameMode(GameType.ADVENTURE);
        if (p.getAbilities().mayfly != build || !build && p.getAbilities().flying) {
            p.getAbilities().mayfly = build;
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
        }
    }

    /** Executed on login and before authoring, as well as after movement and dimension changes. */
    public static void enforce(ServerPlayer p) {
        if (p.getPersistentData().getBoolean(TRANSIT)) return;
        if (!isolated(p.level())) {
            if (visiting(p)) restore(p);
            return;
        }
        var b = book(p);
        var a = b.authors.get(p.getUUID());
        try {
            if (trial(p.level())) {
                var trial = TrainData.get(p.serverLevel());
                if (SampleRide.active(trial.active)) {
                    if (!visiting(p) || !Workshop.allowed(p) || !p.getUUID().equals(trial.yard.pilot)) {
                        exit(p);
                        return;
                    }
                    abilities(p, false);
                    if (!p.getInventory().contains(s -> s.is(ModItems.TRAIN_REMOTE.get()))) {
                        giveTool(p, ModItems.TRAIN_REMOTE.get(), 0, true);
                    }
                    if (!trial.service.restoring && p.getY() < 88) YardTrial.seat(p, trial.active, 1);
                    return;
                }
            }
            if (!visiting(p) || !b.data.available() || a == null || !a.allowed || !a.bays.containsKey(a.selected)) {
                exit(p);
                return;
            }
            if (trial(p.level())) {
                var trial = TrainData.get(p.serverLevel());
                if (!p.getUUID().equals(trial.yard.pilot) || trial.active == null) {
                    land(p, a);
                    YardPanel.overlay(p);
                    return;
                }
                abilities(p, false);
                if (!p.getInventory().contains(s -> s.is(ModItems.YARD_PASS.get()))) {
                    giveTool(p, ModItems.YARD_PASS.get(), 0, true);
                }
                if (!trial.service.restoring && p.getY() < 88) YardTrial.seat(p, trial.active, 2);
            } else {
                abilities(p, true);
                if (!p.getInventory().contains(s -> s.is(ModItems.YARD_PASS.get()))) {
                    giveTool(p, ModItems.YARD_PASS.get(), 8, false);
                }
                BlockPos base = a.car().envelope.min();
                if (!new TrainBox(base.offset(-14, -4, -17), base.offset(37, 22, 23)).contains(p.blockPosition())) land(p, a);
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            p.displayClientMessage(Component.literal(TrainControl.message(e)), true);
            if (isolated(p.level()) && visiting(p)) exit(p);
        }
    }
}
