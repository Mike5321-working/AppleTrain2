package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** All distances are in the same frame as the main physical train. An ordinary wall is a hit even when invulnerable. */
final class TrainRay {
    private TrainRay() {}
    static final double RANGE = 48;

    record Hull(TrainRun run, SideRun side, CarInstance car, AirRun air) {
        Hull(TrainRun run, SideRun side, CarInstance car) { this(run, side, car, null); }
        static Hull air(TrainRun run) {
            if (run.air == null || !run.air.present() || run.air.body == null) throw new IllegalStateException("飞行器未就绪");
            return new Hull(run, null, run.air.gondola, run.air);
        }
        VehicleState vehicle() { return air != null ? air.vehicle : side == null ? run.vehicle : side.vehicle; }
        PowerGrid grid() { return side == null ? run.grid : side.grid; }
        BlockJournal journal() { return air != null ? air.windows : side == null ? run.body : side.body; }
        TemplateSnapshot copy() { return side == null ? null : side.copies.get(car.number() - 1); }
        BlockPos world(BlockPos local) {
            BlockPos p = car.box().world(local);
            return air == null ? p : air.plot.offset(p);
        }
        AABB physical(BlockPos local) {
            if (air == null) return new AABB(world(local));
            Vec3 center = air.frame.world(Vec3.atLowerCornerOf(car.box().world(local)));
            return AABB.ofSize(center, 1, 1, 1);
        }
        Vec3 origin() {
            return Vec3.atLowerCornerOf(car.box().min()).add(side == null ? 0 : side.offset / 72.0, 0, 0);
        }
        boolean installed() {
            return side == null || side.committed || side.phase == SideRun.Phase.BUILDING;
        }
    }

    record Impact(Vec3 point, Hull hull, BlockPos local, Entity actor) {
        static Impact barrier(Vec3 point) { return new Impact(point, null, null, null); }
        static Impact at(Vec3 point, Hull hull, BlockPos local) { return new Impact(point, hull, local, null); }
    }

    static Impact first(ServerLevel level, TrainRun run, Entity shooter, Vec3 eye, Vec3 aim) {
        if (aim.lengthSqr() < 1e-8) return null;
        Vec3 end = eye.add(aim.normalize().scale(RANGE));
        var hit = level.clip(context(eye, end));
        double best = RANGE * RANGE + .001;
        Impact result = null;
        SideRun s = run.side;
        if (hit.getType() != HitResult.Type.MISS) {
            best = eye.distanceToSqr(hit.getLocation());
            BlockPos pos = hit.getBlockPos();
            CarInstance car = run.carAt(pos);
            result = car == null ? Impact.barrier(hit.getLocation())
                    : Impact.at(hit.getLocation(), new Hull(run, null, car), car.box().local(pos));
            if (s != null && s.contains(pos) && (s.committed || s.phase == SideRun.Phase.BUILDING)) {
                for (var c : s.cars) if (c.box().contains(pos)) {
                    result = Impact.at(hit.getLocation(), new Hull(run, s, c), c.box().local(pos));
                    break;
                }
            }
        }
        if (run.air != null && run.air.present() && run.air.body != null && run.air.plot != null) {
            var air = run.air;
            // Sable versions can return a plot BlockPos with a world impact point. Traverse the same
            // local cubes for an unambiguous address, then compare distances only in the main world.
            Hull hull = Hull.air(run);
            Vec3 start = air.frame.local(eye).add(.5, .5, .5);
            Vec3 finish = air.frame.local(end).add(.5, .5, .5);
            Impact contact = net.minecraft.world.level.BlockGetter.traverseBlocks(start, finish, air, (a, pos) -> {
                if (!a.gondola.box().contains(pos) || level.isEmptyBlock(a.plot.offset(pos))) return null;
                Vec3 point = new AABB(pos).clip(start, finish).orElse(null);
                if (point == null) return null;
                return Impact.at(a.frame.world(point.add(-.5, -.5, -.5)), hull, a.gondola.box().local(pos));
            }, a -> null);
            if (contact != null && (eye.distanceToSqr(contact.point()) < best + 1.e-5
                    || AirHull.bounds(air.plot).contains(hit.getBlockPos()))) {
                best = eye.distanceToSqr(contact.point());
                result = contact;
            }
        }
        // During placement this read-only copy also covers entries not written yet. Resolve the nearest hit once.
        if (s != null && (s.model() || s.phase == SideRun.Phase.BUILDING)) {
            for (var c : s.cars) {
                Hull h = new Hull(run, s, c);
                Vec3 origin = h.origin();
                var local = h.copy().clip(context(eye.subtract(origin), end.subtract(origin)));
                if (local.getType() == HitResult.Type.MISS) continue;
                Vec3 point = local.getLocation().add(origin);
                if (eye.distanceToSqr(point) >= best) continue;
                best = eye.distanceToSqr(point);
                result = Impact.at(point, h, local.getBlockPos());
            }
        }
        for (var e : level.getEntities(shooter, new AABB(eye, end).inflate(1),
                e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator())) {
            AABB box = e.getBoundingBox();
            Vec3 point = box.contains(eye) ? eye : box.clip(eye, end).orElse(null);
            if (point == null || eye.distanceToSqr(point) >= best) continue;
            best = eye.distanceToSqr(point);
            result = new Impact(point, null, null, e);
        }
        return result;
    }

    private static ClipContext context(Vec3 start, Vec3 end) {
        return new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty());
    }
}
