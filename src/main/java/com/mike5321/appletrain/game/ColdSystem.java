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
        boolean active = game.getGameStatus() == GameState.GameStatus.ACTIVE && !game.isMapResetPending();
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
                // Legacy maps without any heaters have no way to recover.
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
            int interval = vars.getCold() >= ColdExposure.SEVERE ? 60 : vars.getCold() >= ColdExposure.SHIVER ? 30 : 40;
            if (vars.getCold() >= ColdExposure.BREATH && (level.getGameTime() + player.getId() * 10L) % interval == 0) {
                Vec3 mouth = player.getEyePosition().add(player.getLookAngle().scale(0.46)).add(0, -0.14, 0);
                level.sendParticles(ModParticles.COLD_BREATH.get(), mouth.x, mouth.y, mouth.z,
                        vars.getCold() >= ColdExposure.FROST && !vars.isWarming() ? 4 : 2, 0.04, 0.02, 0.04, 0.009);
            }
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
        if (game.getGameStatus() == GameState.GameStatus.ACTIVE && !game.isMapResetPending()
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
