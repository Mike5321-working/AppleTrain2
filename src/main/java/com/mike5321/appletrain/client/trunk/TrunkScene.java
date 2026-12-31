package com.mike5321.appletrain.client.trunk;

import com.mike5321.appletrain.network.TrunkView;
import com.mike5321.appletrain.network.TrunkView.Event;
import com.mike5321.appletrain.network.TrunkView.Prop;
import com.mike5321.appletrain.state.world.TrunkPiece;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.Map;

/** A world animation shared by the block renderer and the non-pausing input screen. */
final class TrunkScene {
    private static final Map<BlockPos, TrunkScene> ACTIVE = new HashMap<>();
    static final float SCALE = .48f;
    static final float FLOOR = .282f;
    final Motion[] props = new Motion[TrunkPiece.ALL.size()];
    final String room;
    private long start = Util.getMillis();
    private float from;
    private long refreshed = start;
    boolean opening = true;

    static void clear() { ACTIVE.clear(); }

    static TrunkScene at(BlockPos pos) {
        TrunkScene scene = ACTIVE.get(pos);
        if (scene != null && scene.expired()) {
            ACTIVE.remove(pos);
            return null;
        }
        return scene;
    }

    static TrunkScene update(TrunkView view) {
        ACTIVE.values().removeIf(TrunkScene::expired);
        TrunkScene scene = ACTIVE.computeIfAbsent(view.pos(), pos -> new TrunkScene(view));
        scene.refreshed = Util.getMillis();
        boolean open = view.event() != Event.SHUT;
        if (scene.opening != open) {
            scene.from = scene.progress();
            scene.start = Util.getMillis();
            scene.opening = open;
        }
        for (int i = 0; i < scene.props.length; ++i) {
            scene.props[i].update(view.props().get(i), view.piece() == i ? view.event() : Event.UPDATE, view.actor());
        }
        return scene;
    }

    private TrunkScene(TrunkView view) {
        room = view.room();
        for (int i = 0; i < props.length; i++) props[i] = new Motion(i, view.props().get(i));
    }

    private boolean expired() {
        if (!opening) return progress() <= 0;
        // A passive viewer can walk beyond preview range before the final close packet.
        return Util.getMillis() - refreshed > 12000 && !(Minecraft.getInstance().screen instanceof TrunkScreen);
    }

    float progress() {
        return Mth.clamp(from + (Util.getMillis() - start) / (opening ? 1070f : -695f), 0, 1);
    }

    static float ease(float t) {
        t = Mth.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    static String me() {
        var player = Minecraft.getInstance().player;
        return player == null ? "" : player.getScoreboardName();
    }

    static final class Motion {
        final int index;
        Prop target;
        float x, z, y, angle, reach, yaw;
        String actor;
        private float startX, startY, startZ, startAngle, startReach;
        private long since;
        private int duration;
        private boolean leaving, arriving;
        private boolean hidden;

        Motion(int index, Prop prop) {
            this.index = index;
            target = prop;
            x = prop.x();
            z = prop.z();
            y = prop.height();
            angle = prop.angle() / 1000f;
            actor = prop.hand();
            reach = actor.isEmpty() ? 0 : 1;
            hidden = prop.gone();
        }

        int sleeve() { return actor.equals(me()) ? 0 : 1 + Math.floorMod(actor.hashCode(), 3); }

        void update(Prop next, Event event, String user) {
            if (next.equals(target)) return;
            sample();
            target = next;
            leaving = next.gone();
            arriving = event == Event.RETURN;
            hidden = false;
            if (!next.hand().isEmpty()) actor = next.hand();
            else if (arriving || leaving) actor = user;
            startX = x;
            startY = y;
            startZ = z;
            startAngle = angle;
            startReach = reach;
            duration = arriving || leaving ? 470 : event == Event.GRAB ? 198 : next.hand().isEmpty() ? 192 : 78;
            since = Util.getMillis();
        }

        boolean sample() {
            if (hidden) return false;
            float t = duration == 0 ? 1 : Mth.clamp((Util.getMillis() - since) / (float)duration, 0, 1);
            if (t == 1 && target.gone()) {
                hidden = true;
                reach = 0;
                return false;
            }
            float blend = ease(t);
            float baseX = leaving ? startX : target.x(), baseZ = leaving ? startZ : target.z();
            int sleeve = sleeve();
            float ax = switch (sleeve) { case 0 -> 795; case 2 -> 1620; default -> -400; };
            float az = switch (sleeve) { case 0 -> 1080; case 1 -> 120; case 2 -> 305; default -> 565; };
            yaw = (float)Math.atan2(ax - baseX, az - baseZ);
            if (arriving || leaving) {
                float out = leaving ? ease((t - .20f) / .8f) : 1 - ease(t / .76f);
                float lift = leaving ? ease(t * 3) : 1 - ease((t - .59f) / .41f);
                x = baseX + Mth.sin(yaw) * out * 1000;
                z = baseZ + Mth.cos(yaw) * out * 1000;
                y = Mth.lerp(lift, leaving ? startY : target.height(), 331) + 64 * out;
                reach = leaving ? Mth.lerp(ease(t * 5), startReach, 1) : 1 - ease((t - .74f) / .26f);
            } else {
                x = Mth.lerp(blend, startX, target.x());
                z = Mth.lerp(blend, startZ, target.z());
                y = Mth.lerp(blend, startY, target.height());
                reach = Mth.lerp(blend, startReach, target.hand().isEmpty() ? 0 : 1);
            }
            angle = Mth.lerp(blend, startAngle, target.angle() / 1000f);
            return true;
        }

        Matrix4f matrix() {
            return new Matrix4f().translation((x - 560) / 600, FLOOR + (y + 1) / 600, (z - 290) / 600)
                    .rotateY(-angle).rotateX(-.075f * reach).rotateZ(.04f * reach).scale(1 / 600f);
        }
    }
}
