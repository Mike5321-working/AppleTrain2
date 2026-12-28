package com.mike5321.appletrain.client.render;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Tracks sampled third-person gun muzzle world positions per player for ShootMuzzleS2CPayload VFX.
 */
public final class MatrixParticleManager {
    private static final Map<Player, Vec3> MUZZLE_POSITIONS = new WeakHashMap<>();

    private MatrixParticleManager() {
    }

    public static @Nullable Vec3 getMuzzlePosForPlayer(Player player) {
        Vec3 pos = MUZZLE_POSITIONS.get(player);
        MUZZLE_POSITIONS.remove(player);
        return pos;
    }

    public static void setMuzzlePosForPlayer(Player player, Vec3 pos) {
        MUZZLE_POSITIONS.put(player, pos);
    }

    public static void clear() {
        MUZZLE_POSITIONS.clear();
    }
}
