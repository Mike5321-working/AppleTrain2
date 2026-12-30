package com.mike5321.appletrain.game;

import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class WeaponTargeting {
    private WeaponTargeting() {
    }

    public static boolean canFight(Player player) {
        GameState game = player.level().getData(ModAttachments.GAME_STATE);
        return game.getGameStatus() == GameState.GameStatus.ACTIVE && !player.isRemoved() && game.getRole(player) != null
                && !GameFunctions.isPlayerEliminated(player) && !GameFunctions.isPlayerDowned(player);
    }

    public static boolean canBeTargeted(Player player) {
        GameState game = player.level().getData(ModAttachments.GAME_STATE);
        return game.getGameStatus() == GameState.GameStatus.ACTIVE && !player.isRemoved() && game.getRole(player) != null
                && !GameFunctions.isPlayerEliminated(player);
    }

    // Use the current rotation, not the previous tick's interpolated view. Stop at the first solid block.
    public static HitResult trace(Player user, double range) {
        Vec3 eye = user.getEyePosition();
        Vec3 end = eye.add(user.getLookAngle().scale(range));
        var block = user.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, user));
        var hit = ProjectileUtil.getEntityHitResult(user.level(), user, eye, block.getLocation(),
                user.getBoundingBox().expandTowards(end.subtract(eye)).inflate(1),
                entity -> entity instanceof Player target && !GameFunctions.isPlayerEliminated(target), 0.15f);
        return hit == null ? block : hit;
    }
}
