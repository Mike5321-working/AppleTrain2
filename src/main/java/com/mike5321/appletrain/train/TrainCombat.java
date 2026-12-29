package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;

/** Optional training encounter. Clients can request a shot but cannot supply a target, pose, hit time or damage. */
final class TrainCombat {
    private TrainCombat() {}

    static void mode(TrainRun run, String mode) {
        if (run.mode != Journey.Mode.STANDALONE) throw new IllegalStateException("交战演练只在独立运行中开放");
        run.damage.mode = DamageBook.Mode.valueOf(mode.toUpperCase(java.util.Locale.ROOT));
    }

    static boolean canShoot(TrainRun run, ServerPlayer player) {
        return run != null && run.mode == Journey.Mode.STANDALONE && run.journey.accessible() && player.isAlive()
                && !player.isSpectator() && run.intersects(player.getBoundingBox());
    }

    static void fire(ServerPlayer player, String id) {
        ServerLevel level = player.serverLevel();
        TrainRun run = TrainService.active(level);
        if (!canShoot(run, player) || TrainService.restoring(level) || !run.id.toString().equals(id)) return;
        long time = level.getGameTime();
        if (run.damage.cooldown.getOrDefault(player.getUUID(), -1L) > time) return;
        run.damage.cooldown.put(player.getUUID(), time + 8);
        if (run.damage.mode == DamageBook.Mode.PEACE) {
            player.displayClientMessage(Component.literal("和平运行 · 交战演练未开启"), true);
            return;
        }
        Vec3 origin = player.getEyePosition(), direction = player.getLookAngle();
        TrainRay.Impact hit = TrainRay.first(level, run, player, origin, direction);
        Vec3 end = hit == null ? origin.add(direction.scale(TrainRay.RANGE)) : hit.point();
        trace(level, origin, end);
        String result = resolve(level, run, hit);
        player.displayClientMessage(Component.literal("§6" + result), true);
        TrainData.get(level).setDirty();
    }

    static String resolve(ServerLevel level, TrainRun run, TrainRay.Impact hit) {
        if (hit == null) return "未命中";
        if (hit.hull() != null) return TrainDamage.strike(level, hit.hull(), hit.local());
        if (hit.actor() == null) return "前方有遮挡";
        SideRun s = run.side;
        Entity e = hit.actor();
        if (s == null || !s.crew.equals(e.getUUID()) || !e.getPersistentData().hasUUID(SideService.CREW)
                || !s.vehicle.id().equals(e.getPersistentData().getUUID(SideService.CREW))
                || s.phase == SideRun.Phase.AWAY || s.health <= 0) return "目标受保护";
        s.health = Math.max(0, s.health - 4);
        if (s.health == 0) e.discard();
        else if (e instanceof LivingEntity actor) {
            actor.setHealth(s.health);
            level.broadcastEntityEvent(actor, (byte) 2);
        }
        run.damage.record(s.vehicle, s.cars.get(s.crewSlot), BlockPos.containing(s.crewAt), "乘务员 " + (int)s.health + "/20");
        return "命中副车乘务员 · " + (int)s.health + " / 20";
    }

    private static void trace(ServerLevel world, Vec3 origin, Vec3 end) {
        world.playSound(null, BlockPos.containing(origin), SoundEvents.CROSSBOW_SHOOT, SoundSource.PLAYERS, .45f, 1.25f);
        int count = Math.clamp((int)Math.ceil(origin.distanceTo(end)), 2, 24);
        for (int i = 1; i <= count; i++) {
            Vec3 p = origin.lerp(end, i / (double)count);
            world.sendParticles(ParticleTypes.CRIT, p.x, p.y, p.z, i == count ? 5 : 1, .02, .02, .02, .02);
        }
    }

    /** Explicitly enabled return fire only. The same cover and range rules apply in both directions. */
    static void tick(ServerLevel level, TrainRun run) {
        if (run.damage.mode != DamageBook.Mode.HOSTILE || level.getGameTime() % 80 != 0) return;
        AirRun air = run.air;
        if (air != null && air.present() && !air.open() && air.body != null && air.target != AirRun.Target.EXIT) {
            returnFire(level, run, null, air.frame.world(new Vec3(-2, 1, -3.58)));
        }
        SideRun s = run.side;
        if (s == null || s.health <= 0
                || s.phase == SideRun.Phase.AWAY || s.phase == SideRun.Phase.EVACUATING || s.phase == SideRun.Phase.REMOVING) return;
        Entity actor = level.getEntity(s.crew);
        if (!(actor instanceof LivingEntity living) || !actor.isAlive() || !actor.getPersistentData().hasUUID(SideService.CREW)
                || !actor.getPersistentData().getUUID(SideService.CREW).equals(s.vehicle.id())) return;
        returnFire(level, run, living, actor.getEyePosition());
    }

    private static void returnFire(ServerLevel level, TrainRun run, LivingEntity actor, Vec3 from) {
        ServerPlayer target = level.players().stream().filter(p -> canShoot(run, p)
                        && p.distanceToSqr(from) <= TrainRay.RANGE * TrainRay.RANGE
                        && (actor != null || !run.air.overlaps(p.getBoundingBox())))
                .min(Comparator.comparingDouble(p -> p.distanceToSqr(from))).orElse(null);
        if (target == null) return;
        TrainRay.Impact hit = TrainRay.first(level, run, actor, from, target.getEyePosition().subtract(from));
        if (hit == null) return;
        trace(level, from, hit.point());
        if (hit.actor() == target) {
            if (!target.isCreative() && target.getHealth() > 2) {
                target.hurt(actor == null ? level.damageSources().generic() : level.damageSources().mobAttack(actor),
                        Math.min(2f, target.getHealth() - 2f));
            }
            target.displayClientMessage(Component.literal(actor == null ? "§c飞行器还击 · 寻找掩护" : "§c乘务员还击 · 寻找掩护"), true);
        } else if (hit.hull() != null) {
            try { TrainDamage.strike(level, hit.hull(), hit.local()); }
            catch (IllegalStateException blocked) { /* A replaced block is cover, never ours to remove. */ }
        }
        TrainData.get(level).setDirty();
    }
}
