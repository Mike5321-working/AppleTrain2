package com.mike5321.appletrain.train;

import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;

/** Physical coordinates are blocks, velocities are blocks/tick. Local origin is the centre of the keel block. */
record FlightFrame(Source source, Vec3 keel, Quaterniondc rotation, Vec3 velocity) {
    enum Source { ABSOLUTE_ROUTE, RELATIVE_WORLD }

    FlightFrame {
        if (!keel.toVector3f().isFinite() || !velocity.toVector3f().isFinite()
                || !rotation.isFinite() || Math.abs(rotation.lengthSquared() - 1) > .001) {
            throw new IllegalArgumentException("外部载具姿态无效");
        }
        rotation = new Quaterniond(rotation).normalize();
    }

    // The engine faces west. A carrier ahead on the route therefore has smaller world X.
    static FlightFrame route(Journey train, Vec3 origin, double distance, int kmh, double above, double south,
                             Quaterniondc orientation) {
        return new FlightFrame(Source.ABSOLUTE_ROUTE, origin.add(train.distance() - distance, above, south),
                orientation, new Vec3((train.speed() - kmh) / 72.0, 0, 0));
    }

    // A physics engine already running in the train's stationary world cannot accept a train speed here.
    static FlightFrame world(Vec3 position, Quaterniondc orientation, Vec3 blocksPerTick) {
        return new FlightFrame(Source.RELATIVE_WORLD, position, orientation, blocksPerTick);
    }

    Vec3 world(Vec3 local) {
        var p = rotation.transform(new Vector3d(local.x, local.y, local.z));
        return keel.add(p.x, p.y, p.z);
    }

    Vec3 local(Vec3 world) {
        var p = rotation.transformInverse(new Vector3d(world.x - keel.x, world.y - keel.y, world.z - keel.z));
        return new Vec3(p.x, p.y, p.z);
    }

    boolean aligned(Vec3 target) {
        return keel.distanceToSqr(target) < .02 * .02 && velocity.lengthSqr() < 1.e-5
                && Math.abs(rotation.w()) > .999999;
    }
}
