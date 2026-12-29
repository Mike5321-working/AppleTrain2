package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.UUID;

/** Public APIs only. Resolve the complete set before ever placing a block. Server thread only. */
final class SableBridge {
    static final ExternalMods.Feature<SableBridge> FEATURE = ExternalMods.probe("空中接应", SableBridge::new,
            "create", "6.0.10", "aeronautics", "1.3.3", "simulated", "1.3.3",
            "sable", "2.0.7", "sablecompanion", "1.6.0");

    private final Constructor<?> bounds, fixed;
    private final Method assemble, id, logicalPose, transform, inverse, rotation, pivot;
    private final MethodHandle container, find, remove;
    private final Method rigid, valid, linear, spin, accelerate, teleport, system, pipeline, constrain, reset, anchored, release;
    private final Object removed;

    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName("dev.ryanhcode.sable." + name);
    }

    private SableBridge() throws ReflectiveOperationException {
        var sub = type("sublevel.SubLevel");
        var server = type("sublevel.ServerSubLevel");
        var plots = type("api.sublevel.SubLevelContainer");
        var pose = type("companion.math.Pose3dc");
        var body = type("api.physics.handle.RigidBodyHandle");
        var physics = type("sublevel.system.SubLevelPhysicsSystem");
        var pipe = type("api.physics.PhysicsPipeline");
        var entity = type("api.physics.PhysicsPipelineBody");
        var joint = type("api.physics.constraint.PhysicsConstraintHandle");
        var reason = type("sublevel.storage.SubLevelRemovalReason");

        bounds = type("companion.math.BoundingBox3i").getConstructor(BlockPos.class, BlockPos.class);
        assemble = type("api.SubLevelAssemblyHelper").getMethod("assembleBlocks", ServerLevel.class, BlockPos.class,
                Iterable.class, type("companion.math.BoundingBox3ic"));
        // getMethod enumerates all overloads, including getContainer(ClientLevel), which trips
        // NeoForge's dist cleaner on a dedicated server. Resolve just these three descriptors.
        var lookup = MethodHandles.publicLookup();
        container = lookup.findStatic(plots, "getContainer",
                MethodType.methodType(type("api.sublevel.ServerSubLevelContainer"), ServerLevel.class));
        find = lookup.findVirtual(plots, "getSubLevel", MethodType.methodType(sub, UUID.class));
        remove = lookup.findVirtual(plots, "removeSubLevel", MethodType.methodType(void.class, sub, reason));
        removed = reason.getField("REMOVED").get(null);
        id = sub.getMethod("getUniqueId");
        logicalPose = sub.getMethod("logicalPose");
        transform = pose.getMethod("transformPosition", Vec3.class);
        inverse = pose.getMethod("transformPositionInverse", Vec3.class);
        rotation = pose.getMethod("orientation");
        pivot = pose.getMethod("rotationPoint");
        rigid = body.getMethod("of", server);
        valid = body.getMethod("isValid");
        linear = body.getMethod("getLinearVelocity");
        spin = body.getMethod("getAngularVelocity");
        accelerate = body.getMethod("addLinearAndAngularVelocity", Vector3dc.class, Vector3dc.class);
        teleport = body.getMethod("teleport", Vector3dc.class, Quaterniondc.class);
        system = physics.getMethod("get", Level.class);
        pipeline = physics.getMethod("getPipeline");
        reset = pipe.getMethod("resetVelocity", entity);
        constrain = pipe.getMethod("addConstraint", entity, entity, type("api.physics.constraint.PhysicsConstraintConfiguration"));
        fixed = type("api.physics.constraint.FixedConstraintConfiguration")
                .getConstructor(Vector3dc.class, Vector3dc.class, Quaterniondc.class);
        release = joint.getMethod("remove");
        anchored = joint.getMethod("isValid");
        ExternalMods.block("aeronautics:orange_envelope");
        ExternalMods.block("aeronautics:white_envelope");
    }

    private static Object call(Method method, Object receiver, Object... args) {
        try {
            return method.invoke(receiver, args);
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalStateException(method.getName() + " · " + ExternalMods.reason(failure), failure);
        }
    }

    private static Object create(Constructor<?> c, Object... args) {
        try {
            return c.newInstance(args);
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalStateException(ExternalMods.reason(failure), failure);
        }
    }

    Object launch(ServerLevel level, BlockPos start, Iterable<BlockPos> blocks, TrainBox box) {
        var ship = call(assemble, null, level, start, blocks, create(bounds, box.min(), box.max()));
        if (ship == null) throw new IllegalStateException("航空器组装失败");
        return ship;
    }

    UUID id(Object ship) { return (UUID) call(id, ship); }
    Object lookup(ServerLevel level, UUID id) {
        try {
            return find.invoke(container.invoke(level), id);
        } catch (Throwable error) {
            throw unavailable(error);
        }
    }

    void remove(ServerLevel level, Object ship) {
        try {
            remove.invoke(container.invoke(level), ship, removed);
        } catch (Throwable error) {
            throw unavailable(error);
        }
    }

    private static IllegalStateException unavailable(Throwable error) {
        if (error instanceof Error fatal && !(fatal instanceof LinkageError)) throw fatal;
        return new IllegalStateException(ExternalMods.reason(error), error);
    }
    boolean locked(Object handle) { return handle != null && (boolean) call(anchored, handle); }
    void unlock(Object handle) { if (locked(handle)) call(release, handle); }

    BlockPos plot(Object ship, Vec3 world) {
        return BlockPos.containing((Vec3) call(inverse, call(logicalPose, ship), world));
    }

    private Object pipe(ServerLevel level) { return call(pipeline, call(system, null, level)); }

    private Object handle(Object ship) {
        Object body = call(rigid, null, ship);
        if (body == null || !(boolean) call(valid, body)) throw new IllegalStateException("刚体尚未就绪");
        return body;
    }

    private static Vector3d vector(Vec3 v) { return new Vector3d(v.x, v.y, v.z); }

    FlightFrame sample(Object ship, BlockPos plot) {
        var pose = call(logicalPose, ship);
        Vec3 keel = (Vec3) call(transform, pose, Vec3.atCenterOf(plot));
        Vector3dc velocity = (Vector3dc) call(linear, handle(ship));
        return FlightFrame.world(keel, (Quaterniondc) call(rotation, pose),
                new Vec3(velocity.x(), velocity.y(), velocity.z()).scale(1.0 / 20));
    }

    // Correct velocity in world space. Keep the actual Sable rigid body and all collisions active.
    void guide(Object ship, Vec3 metresPerSecond) {
        Object body = handle(ship);
        var delta = vector(metresPerSecond).sub((Vector3dc) call(linear, body));
        var cancelSpin = new Vector3d((Vector3dc) call(spin, body)).negate();
        call(accelerate, body, delta, cancelSpin);
    }

    Object lock(ServerLevel level, Object ship, BlockPos plot, Vec3 position) {
        var pipe = pipe(level);
        // The physics origin moves when glass is broken. Pin the keel, never yesterday's centre of mass.
        var local = vector(Vec3.atCenterOf(plot));
        var center = new Vector3d((Vector3dc) call(pivot, call(logicalPose, ship))).sub(local).add(vector(position));
        call(reset, pipe, ship);
        call(teleport, handle(ship), center, new Quaterniond());
        var joint = create(fixed, vector(position), local, new Quaterniond());
        var attached = call(constrain, pipe, null, ship, joint);
        if (!locked(attached)) throw new IllegalStateException("固定约束建立失败");
        return attached;
    }
}
