package com.mike5321.appletrain.game;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.registry.ModParticles;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;

public final class ColdSystem {
    private ColdSystem() {
    }

    public static void sample(ServerLevel level) {
        if (level.players().isEmpty()) {
            return;
        }
        GameState game = level.getData(ModAttachments.GAME_STATE);
        var area = level.getData(ModAttachments.MAP_VARIABLES).getPlayArea();
        boolean active = game.getGameStatus() == GameState.GameStatus.ACTIVE;
        HeatField field = null;
        for (ServerPlayer player : level.players()) {
            var vars = player.getData(ModAttachments.PLAYER_VARS);
            if (!active || GameFunctions.isPlayerEliminated(player) || game.getRole(player) == null
                    || !area.contains(player.position())) {
                vars.setCold(0, false);
                continue;
            }
            if (field == null) {
                field = HeatField.sample(level, area);
            }
            if (!field.enabled()) {
                // Maps without any heaters have no way to recover.
                vars.setCold(0, false);
                continue;
            }
            int heat = field.at(player);
            boolean wind = level.getData(ModAttachments.TRAIN_STATE).getSpeed() > 0
                    && AppleTrainMod.isSkyVisibleAdjacent(player) && AppleTrainMod.isExposedToWind(player);
            float before = vars.getCold();
            vars.setCold(ColdExposure.next(before, heat, wind),
                    !wind && heat > HeatField.RESIDUAL_HEAT);
            var state = player.getData(ModAttachments.PLAYER_DOWNED);
            // A second lethal hit on a downed passenger would be an execution.
            if (vars.advanceFreezing(before == ColdExposure.MAX && !state.isIncapacitated() && !state.isWeak())) {
                player.hurt(new ExposureDamage(player), ColdExposure.DAMAGE);
            }
            float after = vars.getCold();
            if (after > ColdExposure.BREATH && !vars.isWarming() && !player.isInvisible()) {
                int interval = after >= ColdExposure.SEVERE ? 50 : after >= ColdExposure.SHIVER ? 30 : 40;
                boolean justEnteredCold = before <= ColdExposure.BREATH;
                if (justEnteredCold || (level.getGameTime() + player.getId() * 10L) % interval == 0) {
                    emitColdBreath(level, player, after);
                }
            }
        }
    }

    private static void emitColdBreath(ServerLevel level, ServerPlayer player, float cold) {
        Vec3 look = player.getLookAngle();
        Vec3 mouth = player.getEyePosition().add(look.scale(0.40)).add(0, -0.16, 0);
        Vec3 carry = player.getDeltaMovement();
        double carryX = Math.clamp(carry.x * 0.35, -0.08, 0.08);
        double carryY = Math.clamp(carry.y * 0.15, -0.02, 0.04);
        double carryZ = Math.clamp(carry.z * 0.35, -0.08, 0.08);
        int puffs = cold >= ColdExposure.SEVERE ? 5
                : cold >= ColdExposure.SHIVER ? 4
                : cold >= ColdExposure.FROST ? 3 : 2;
        var rand = player.getRandom();
        for (int i = 0; i < puffs; i++) {
            double stagger = i * 0.045;
            double px = mouth.x + look.x * stagger + (rand.nextDouble() - 0.5) * 0.05;
            double py = mouth.y + look.y * stagger + (rand.nextDouble() - 0.5) * 0.035;
            double pz = mouth.z + look.z * stagger + (rand.nextDouble() - 0.5) * 0.05;
            double speed = 0.045 + rand.nextDouble() * 0.028;
            double vx = look.x * speed + (rand.nextDouble() - 0.5) * 0.014 + carryX;
            double vy = look.y * speed + 0.008 + rand.nextDouble() * 0.012 + carryY;
            double vz = look.z * speed + (rand.nextDouble() - 0.5) * 0.014 + carryZ;
            level.sendParticles(ModParticles.COLD_BREATH.get(), px, py, pz, 0, vx, vy, vz, 1.0);
        }
    }

    // Use vanilla freezing rules but never intercept unrelated damage (e.g. powder snow).
    private static final class ExposureDamage extends DamageSource {
        ExposureDamage(ServerPlayer player) {
            super(player.damageSources().freeze().typeHolder());
        }
    }

    public static void onExposureDamage(LivingDamageEvent.Pre event) {
        if (!(event.getSource() instanceof ExposureDamage) || !(event.getEntity() instanceof ServerPlayer player)) return;
        // NeoForge applies absorption after Pre. Only a truly fatal hit should start a rescue.
        if (event.getNewDamage() < player.getHealth() + player.getAbsorptionAmount()) return;
        event.setNewDamage(0);
        if (!GameFunctions.isPlayerDowned(player)) {
            GameplayHooks.killPlayer(player, true, null, GameConstants.DeathReasons.HYPOTHERMIA);
        }
    }

    // Otherwise a full hunger bar (or Peaceful difficulty) can undo the exposure indefinitely.
    public static void onHeal(LivingHealEvent event) {
        if (event.getAmount() > 1f || !(event.getEntity() instanceof ServerPlayer player) || GameFunctions.isPlayerEliminated(player)
                || !player.hasData(ModAttachments.PLAYER_VARS)
                || player.getData(ModAttachments.PLAYER_VARS).getCold() < ColdExposure.MAX) return;
        var game = player.level().getData(ModAttachments.GAME_STATE);
        if (game.getGameStatus() == GameState.GameStatus.ACTIVE
                && game.getRole(player) != null && player.level().getData(ModAttachments.MAP_VARIABLES)
                .getPlayArea().contains(player.position())) {
            event.setCanceled(true);
        }
    }

    public static void previewEditors(ServerLevel level) {
        for (ServerPlayer player : level.players()) {
            if (player.canUseGameMasterBlocks() && player.isHolding(ModBlocks.HEAT_SOURCE.get().asItem())) {
                previewSources(level, player);
            }
        }
    }

    private static void previewSources(ServerLevel level, ServerPlayer editor) {
        level.getData(ModAttachments.HEAT_SOURCES).forEach((pos, source) -> {
            if (pos.closerToCenterThan(editor.position(), 24) && source.matches(level, pos)) {
                Vec3 center = pos.getCenter();
                if (source.face() != null) {
                    center = center.relative(source.face(), 0.56);
                }
                level.sendParticles(editor, ParticleTypes.SMALL_FLAME, false,
                        center.x, center.y, center.z, 1, 0.01, 0.01, 0.01, 0);
            }
        });
        if (level.getGameTime() % 20 == 0 && !editor.swinging) {
            // Also works on the backup train, outside the active play area.
            var bounds = editor.getBoundingBox().inflate(HeatField.SOURCE_HEAT + 1);
            int heat = HeatField.sample(level, bounds).at(editor);
            boolean warm = heat > HeatField.RESIDUAL_HEAT;
            editor.displayClientMessage(Component.translatable(
                    warm ? "heat.appletrain.preview_warm" : "heat.appletrain.preview_cold",
                    heat, HeatField.SOURCE_HEAT).withColor(warm ? 0xffbb65 : 0xa5e6ff), true);
        }
    }
}
