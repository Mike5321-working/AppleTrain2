package com.mike5321.appletrain.util;

import com.mike5321.appletrain.blockentity.TrimmedBedBlockEntity;
import com.mike5321.appletrain.network.PoisonOverlayPayload;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerPoisonState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Shared poison utilities for scorpion bed detection, poisoned food/drink application,
 * and client-side poison heartbeat FOV pulsing.
 */
public final class PoisonUtils {
    private PoisonUtils() {
    }

    public static float getFovMultiplier(float tickDelta, @NotNull PlayerPoisonState poisonState) {
        if (!poisonState.pulsing) {
            return 1f;
        }

        poisonState.pulseProgress += tickDelta * 0.1f;

        if (poisonState.pulseProgress >= 1f) {
            poisonState.pulsing = false;
            poisonState.pulseProgress = 0f;
            return 1f;
        }

        float maxAmplitude = 0.1f;
        float minAmplitude = 0.025f;
        return computePulseResult(poisonState, minAmplitude, maxAmplitude);
    }

    private static float computePulseResult(@NotNull PlayerPoisonState poisonState, float minAmplitude, float maxAmplitude) {
        float amplitude = minAmplitude + (maxAmplitude - minAmplitude) * (1f - ((float) poisonState.poisonTicks / 1200f));

        if (poisonState.pulseProgress < 0.25f) {
            return 1f - amplitude * (float) Math.sin(Math.PI * (poisonState.pulseProgress / 0.25f));
        } else if (poisonState.pulseProgress < 0.5f) {
            return 1f - amplitude * (float) Math.sin(Math.PI * ((poisonState.pulseProgress - 0.25f) / 0.25f));
        } else {
            return 1f;
        }
    }

    /**
     * Applies or accelerates poison on a player when consuming poisoned food/drink or getting stung by a bed scorpion.
     */
    public static void applyPoison(@NotNull ServerPlayer player, @Nullable UUID poisoner) {
        PlayerPoisonState poisonState = player.getData(ModAttachments.PLAYER_POISON);
        RandomSource random = player.level().getRandom();
        int currentTicks = poisonState.poisonTicks;
        if (currentTicks == -1) {
            poisonState.setPoisonTicks(
                    Mth.nextInt(random, PlayerPoisonState.CLAMP_MIN_TICKS, PlayerPoisonState.CLAMP_MAX_TICKS),
                    poisoner
            );
        } else {
            int reduced = Mth.clamp(
                    currentTicks - Mth.nextInt(random, 100, 300),
                    1,
                    PlayerPoisonState.CLAMP_MAX_TICKS
            );
            poisonState.setPoisonTicks(reduced, poisoner);
        }
    }

    public static void bedPoison(@NotNull ServerPlayer player) {
        if (!player.isSleeping() || player.isRemoved()) {
            return;
        }
        Level level = player.level();
        BlockPos bedPos = player.blockPosition();

        TrimmedBedBlockEntity blockEntity = findHeadInBoxWithObstacles(level, bedPos);
        if (blockEntity == null) {
            return;
        }

        if (!level.isClientSide) {
            UUID poisoner = blockEntity.getPoisoner();
            blockEntity.setHasScorpion(false, null);
            applyPoison(player, poisoner);
            PacketDistributor.sendToPlayer(player, new PoisonOverlayPayload("game.player.stung"));
        }
    }

    private static @Nullable TrimmedBedBlockEntity findHeadInBoxWithObstacles(@NotNull Level level, @NotNull BlockPos centerPos) {
        int radius = 2;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    BlockPos pos = centerPos.offset(dx, dy, dz);
                    TrimmedBedBlockEntity entity = resolveHead(level, pos);
                    if (entity != null && entity.hasScorpion()) {
                        if (isLineClear(level, centerPos, pos)) {
                            return entity;
                        }
                    }
                }
            }
        }
        return null;
    }

    private static boolean isLineClear(@NotNull Level level, @NotNull BlockPos start, @NotNull BlockPos end) {
        // 3D Bresenham line algorithm matching original Wathe behavior
        int x0 = start.getX(), y0 = start.getY(), z0 = start.getZ();
        int x1 = end.getX(), y1 = end.getY(), z1 = end.getZ();

        int dx = Math.abs(x1 - x0), dy = Math.abs(y1 - y0), dz = Math.abs(z1 - z0);
        int sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1, sz = z0 < z1 ? 1 : -1;
        int err1, err2;

        int ax = 2 * dx, ay = 2 * dy, az = 2 * dz;

        if (dx >= dy && dx >= dz) {
            err1 = ay - dx;
            err2 = az - dx;
            while (x0 != x1) {
                x0 += sx;
                if (err1 > 0) {
                    y0 += sy;
                    err1 -= 2 * dx;
                }
                if (err2 > 0) {
                    z0 += sz;
                    err2 -= 2 * dx;
                }
                err1 += ay;
                err2 += az;

                if (isBlocking(level, new BlockPos(x0, y0, z0))) {
                    return false;
                }
            }
        } else if (dy >= dx && dy >= dz) {
            err1 = ax - dy;
            err2 = az - dy;
            while (y0 != y1) {
                y0 += sy;
                if (err1 > 0) {
                    x0 += sx;
                    err1 -= 2 * dy;
                }
                if (err2 > 0) {
                    z0 += sz;
                    err2 -= 2 * dy;
                }
                err1 += ax;
                err2 += az;

                if (isBlocking(level, new BlockPos(x0, y0, z0))) {
                    return false;
                }
            }
        } else {
            err1 = ay - dz;
            err2 = ax - dz;
            while (z0 != z1) {
                z0 += sz;
                if (err1 > 0) {
                    y0 += sy;
                    err1 -= 2 * dz;
                }
                if (err2 > 0) {
                    x0 += sx;
                    err2 -= 2 * dz;
                }
                err1 += ay;
                err2 += ax;

                if (isBlocking(level, new BlockPos(x0, y0, z0))) {
                    return false;
                }
            }
        }

        return true;
    }

    private static boolean isBlocking(@NotNull Level level, @NotNull BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return !(state.getBlock() instanceof BedBlock);
    }

    /**
     * Resolves a bed block (head or foot) into its head block entity.
     */
    private static @Nullable TrimmedBedBlockEntity resolveHead(@NotNull Level level, @NotNull BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof TrimmedBedBlockEntity entity)) {
            return null;
        }
        BlockState state = level.getBlockState(pos);
        if (!state.hasProperty(BedBlock.PART) || !state.hasProperty(HorizontalDirectionalBlock.FACING)) {
            return null;
        }
        BedPart part = state.getValue(BedBlock.PART);
        Direction facing = state.getValue(HorizontalDirectionalBlock.FACING);

        if (part == BedPart.HEAD) {
            return entity;
        }
        if (part == BedPart.FOOT) {
            BlockPos headPos = pos.relative(facing);
            BlockState headState = level.getBlockState(headPos);
            if (level.getBlockEntity(headPos) instanceof TrimmedBedBlockEntity headEntity
                    && headState.hasProperty(BedBlock.PART)
                    && headState.getValue(BedBlock.PART) == BedPart.HEAD) {
                return headEntity;
            }
        }
        return null;
    }
}
