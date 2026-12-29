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

    record Hull(TrainRun run, SideRun side, CarInstance car) {
        VehicleState vehicle() { return side == null ? run.vehicle : side.vehicle; }
        PowerGrid grid() { return side == null ? run.grid : side.grid; }
        BlockJournal journal() { return side == null ? run.body : side.body; }
        TemplateSnapshot copy() { return side == null ? null : side.copies.get(car.number() - 1); }
        BlockPos world(BlockPos local) { return car.box().world(local); }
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
