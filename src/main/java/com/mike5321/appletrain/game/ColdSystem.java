package com.mike5321.appletrain.game;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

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
            vars.setCold(ColdExposure.next(vars.getCold(), heat, wind),
                    !wind && heat > HeatField.RESIDUAL_HEAT);
            if (vars.getCold() >= ColdExposure.BREATH && (level.getGameTime() + player.getId() * 10L) % 40 == 0) {
                Vec3 mouth = player.getEyePosition().add(player.getLookAngle().scale(0.4)).add(0, -0.14, 0);
                level.sendParticles(ParticleTypes.POOF, mouth.x, mouth.y, mouth.z, 2, 0.03, 0.02, 0.03, 0.01);
            }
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
