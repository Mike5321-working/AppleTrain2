package com.mike5321.appletrain.client.downed;

import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.network.DownedActionPayload;
import com.mike5321.appletrain.registry.ModSounds;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Client-side controller for:
 * 1. F-hold revive and G-press drag input targeting & C2S synchronization
 * 2. V8 4-bus perspective-separated audio routing (Victim 1P Internal / Actor 1P Crisp / Bystander 3P Spatial)
 * 3. Live Victim 1P physiological metrics (heartbeat pulse, BPM, ambience muffle, camera roll/pitch/FOV)
 */
public final class DownedClientController {
    private static final class AudioTrack {
        boolean hitPlayed;
        boolean landPlayed;
        boolean rescueReliefPlayed;
        boolean wasDragged;
        boolean wasRising;
        boolean wasLocalDragger;
        boolean wasLocalRescuer;
        int lastGaspCounter;
        int lastWrapCycle = -1;
        int lastDragPullIdx = -1;
        int lastDragFootIdx = -1;
        float dragPhaseAccum = 0f;
        PlayerDownedState.Phase prevPhase = PlayerDownedState.Phase.NONE;
    }

    private static final Map<UUID, AudioTrack> AUDIO_TRACKS = new HashMap<>();

    // Local F-hold rescue & G-drag input tracking
    private static boolean clientHoldingRescue = false;
    private static int clientRescueTargetId = -1;
    private static @Nullable Player hoveredDownedTarget = null;
    private static int rescueSuccessBannerTicks = 0;

    // Victim 1P physiological live state (recalculated each tick/frame for HUD, camera, ambience & heartbeat)
    private static float heartPhase = 0f;
    private static int lastHeartCycle = -1;
    private static float currentHeartPulse = 0f;
    private static float currentHeartWeight = 0f;
    private static float currentBpm = 84f;
    private static float ambienceVolumeMult = 1.0f;
    private static float ambiencePitchMult = 1.0f;

    private DownedClientController() {
    }

    public static void clear() {
        AUDIO_TRACKS.clear();
        clientHoldingRescue = false;
        clientRescueTargetId = -1;
        hoveredDownedTarget = null;
        rescueSuccessBannerTicks = 0;
        heartPhase = 0f;
        lastHeartCycle = -1;
        currentHeartPulse = 0f;
        currentHeartWeight = 0f;
        currentBpm = 84f;
        ambienceVolumeMult = 1.0f;
        ambiencePitchMult = 1.0f;
    }

    public static @Nullable Player getHoveredDownedTarget() {
        return hoveredDownedTarget;
    }

    public static int getRescueSuccessBannerTicks() {
        return rescueSuccessBannerTicks;
    }

    public static float getCurrentHeartPulse() {
        return currentHeartPulse;
    }

    public static float getCurrentHeartWeight() {
        return currentHeartWeight;
    }

    public static float getCurrentBpm() {
        return currentBpm;
    }

    public static float getAmbienceVolumeMultiplier() {
        return ambienceVolumeMult;
    }

    public static float getAmbiencePitchMultiplier() {
        return ambiencePitchMult;
    }

    public static void tick(Minecraft mc) {
        LocalPlayer local = mc.player;
        ClientLevel level = mc.level;
        if (local == null || level == null) {
            clear();
            return;
        }
        if (rescueSuccessBannerTicks > 0) {
            rescueSuccessBannerTicks--;
        }

        // Clean up round decals when round stops
        var game = ClientStateCache.getGameState();
        if (game != null && !game.isRunning()) {
            DownedWorldEffects.clear();
        }

        tickInputs(mc, local, level);
        tickVictimVitals(mc, local);
        tickPerspectiveAudio(mc, local, level);
    }

    private static void tickInputs(Minecraft mc, LocalPlayer local, ClientLevel level) {
        PlayerDownedState localState = local.getData(ModAttachments.PLAYER_DOWNED);
        boolean canInteract = mc.screen == null && GameFunctions.isPlayerStandingAndAlive(local);

        hoveredDownedTarget = canInteract && !localState.isDraggingSomeone()
                ? findDownedTarget(local, level, 2.85)
                : null;

        // 1. Long-press [F] to rescue nearby downed player
        boolean wantRescue = canInteract && ClientStateCache.REVIVE_KEY.isDown();
        if (wantRescue) {
            if (!clientHoldingRescue) {
                Player target = hoveredDownedTarget != null ? hoveredDownedTarget : findDownedTarget(local, level, 2.85);
                if (target != null) {
                    clientHoldingRescue = true;
                    clientRescueTargetId = target.getId();
                    PacketDistributor.sendToServer(new DownedActionPayload(DownedActionPayload.ACTION_START_RESCUE, target.getId()));
                }
            } else {
                // Re-validate client-side target is still downed; if server completed rescue, clear latch cleanly
                var ent = level.getEntity(clientRescueTargetId);
                if (!(ent instanceof Player target) || !GameFunctions.isPlayerDowned(target)) {
                    if (ent instanceof Player p && p.getData(ModAttachments.PLAYER_DOWNED).isRising()) {
                        rescueSuccessBannerTicks = 50;
                    }
                    clientHoldingRescue = false;
                    clientRescueTargetId = -1;
                }
            }
        } else if (clientHoldingRescue) {
            clientHoldingRescue = false;
            clientRescueTargetId = -1;
            PacketDistributor.sendToServer(new DownedActionPayload(DownedActionPayload.ACTION_STOP_RESCUE, -1));
        }

        // 2. Press [G] to toggle dragging downed player
        while (ClientStateCache.DRAG_KEY.consumeClick()) {
            if (!canInteract) {
                continue;
            }
            if (localState.isDraggingSomeone()) {
                PacketDistributor.sendToServer(new DownedActionPayload(DownedActionPayload.ACTION_STOP_DRAG, -1));
            } else {
                Player target = findDownedTarget(local, level, 3.1);
                if (target != null) {
                    PacketDistributor.sendToServer(new DownedActionPayload(DownedActionPayload.ACTION_TOGGLE_DRAG, target.getId()));
                }
            }
        }
    }

    public static @Nullable Player findDownedTarget(LocalPlayer actor, ClientLevel level, double maxRange) {
        Vec3 eye = actor.getEyePosition();
        Vec3 look = actor.getLookAngle();
        Player best = null;
        double bestScore = Double.MAX_VALUE;

        for (Player candidate : level.players()) {
            if (candidate == actor || !GameFunctions.isPlayerDowned(candidate)) {
                continue;
            }
            Vec3 center = candidate.position().add(0.0, 0.25, 0.0);
            Vec3 toTarget = center.subtract(eye);
            double dist = toTarget.length();
            if (dist > maxRange || dist < 0.01) {
                continue;
            }
            double dot = toTarget.scale(1.0 / dist).dot(look);
            // Forgiving cone when looking down at a lying body, or very close proximity (< 1.55m)
            if (dot < 0.30 && dist > 1.55) {
                continue;
            }
            double score = dist - dot * 0.9;
            if (score < bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return best;
    }

    private static void tickVictimVitals(Minecraft mc, LocalPlayer local) {
        PlayerDownedState state = local.getData(ModAttachments.PLAYER_DOWNED);
        boolean isVictim1P = state.isDowned() && mc.options.getCameraType().isFirstPerson();

        if (!isVictim1P) {
            currentHeartPulse = Mth.lerp(0.25f, currentHeartPulse, 0f);
            currentHeartWeight = Mth.lerp(0.25f, currentHeartWeight, 0f);
            currentBpm = 84f;
            float recoverTarget = state.isRising() ? Mth.lerp(state.getRiseProgress(0f), 0.78f, 1.0f) : 1.0f;
            ambienceVolumeMult = Mth.lerp(0.22f, ambienceVolumeMult, recoverTarget);
            ambiencePitchMult = Mth.lerp(0.22f, ambiencePitchMult, 1.0f);
            lastHeartCycle = -1;
            heartPhase = 0f;
            return;
        }

        float dt = 0.05f; // 1 tick = 50ms
        float fallU = state.getFallProgress(0f);
        float downedRamp = smoothstep(0.10f, 1.0f, fallU);
        float bleedP = state.getBleedProgress();
        float rescueRelief = state.isBeingRescued() ? smoothstep(0f, 1f, state.getRescueProgress(0f)) : 0f;
        float effectiveBleed = Mth.lerp(rescueRelief, bleedP, 0.12f);

        // Final blackout ramp in last 2.2s before bleedout
        float remSec = state.getBleedSecondsRemaining();
        float blackout = state.isBeingRescued() ? 0f : smoothstep(2.2f, 0.1f, remSec);
        float fade = 1.0f - smoothstep(0.30f, 0.92f, blackout);

        // V8 exact heartbeat frequency & double-thump envelope
        float freqHz = Mth.lerp(effectiveBleed * 0.5f, 1.60f, 0.54f);
        heartPhase += dt * freqHz;
        float frac = heartPhase - Mth.floor(heartPhase);
        float lub = (float) Math.exp(-Math.pow((frac - 0.075f) / 0.045f, 2));
        float dub = 0.76f * (float) Math.exp(-Math.pow((frac - 0.225f) / 0.056f, 2));
        float raw = Math.max(lub, dub);

        float panicAdd = state.isBeingDragged() ? 0.18f : 0f;
        currentBpm = Mth.lerp(effectiveBleed, 96f, 33f) * fade;
        currentHeartWeight = Mth.clamp((0.40f + 0.90f * (float) Math.pow(effectiveBleed, 0.75) + panicAdd) * 1.15f * fade, 0f, 1.6f);
        float heartLoudness = Mth.clamp((0.32f + 0.85f * (float) Math.pow(effectiveBleed, 0.70) + panicAdd * 0.4f) * 1.10f * fade, 0f, 1.3f);
        currentHeartPulse = Mth.clamp(raw * (0.45f + 0.55f * Mth.clamp(currentHeartWeight, 0f, 1.3f)), 0f, 1.35f) * fade;

        // Trigger Victim 1P-only heartbeat sound strictly on new cycle
        int cycle = Mth.floor(heartPhase);
        if (cycle != lastHeartCycle && cycle >= 0 && heartLoudness > 0.05f) {
            lastHeartCycle = cycle;
            boolean deep = currentBpm < 68f;
            SoundEvent hb = deep ? ModSounds.DOWNED_HEARTBEAT_DEEP.get() : ModSounds.DOWNED_HEARTBEAT_EARLY.get();
            playInternal(mc, hb, Mth.clamp(heartLoudness * 0.88f, 0.12f, 1.0f), deep ? 0.95f : 1.0f);
        }

        // V8 Victim 1P train ambience fade & muffle (ZERO muffle for healthy 3P / Actor 1P!)
        float targetVol = Mth.clamp(Mth.lerp(downedRamp, 1.0f, 0.40f) * (float) Math.pow(1.0f - effectiveBleed * 0.82f, 1.25f), 0.08f, 1.0f) * (1.0f - blackout * 0.88f);
        float targetPitch = Mth.lerp(Mth.clamp(downedRamp * 0.55f + effectiveBleed * 0.45f, 0f, 1f), 1.0f, 0.74f);
        if (rescueRelief > 0.01f) {
            targetVol = Mth.lerp(rescueRelief, targetVol, 0.85f);
            targetPitch = Mth.lerp(rescueRelief, targetPitch, 0.96f);
        }
        ambienceVolumeMult = Mth.lerp(0.18f, ambienceVolumeMult, targetVol);
        ambiencePitchMult = Mth.lerp(0.18f, ambiencePitchMult, targetPitch);
    }

    private static void tickPerspectiveAudio(Minecraft mc, LocalPlayer local, ClientLevel level) {
        // Prune disconnected players
        Iterator<Map.Entry<UUID, AudioTrack>> it = AUDIO_TRACKS.entrySet().iterator();
        while (it.hasNext()) {
            UUID id = it.next().getKey();
            if (level.getPlayerByUUID(id) == null) {
                it.remove();
            }
        }

        boolean localIsFirstPerson = mc.options.getCameraType().isFirstPerson();

        for (Player target : level.players()) {
            PlayerDownedState st = target.getData(ModAttachments.PLAYER_DOWNED);
            AudioTrack tr = AUDIO_TRACKS.computeIfAbsent(target.getUUID(), k -> new AudioTrack());

            boolean isLocalVictim1P = (target == local) && localIsFirstPerson;
            boolean isLocalDragger1P = localIsFirstPerson && target.getUUID().equals(local.getData(ModAttachments.PLAYER_DOWNED).getDraggingTargetUuid());
            boolean isLocalRescuer1P = localIsFirstPerson && target.getUUID().equals(local.getData(ModAttachments.PLAYER_DOWNED).getRescuingTargetUuid());
            boolean isActor1P = isLocalDragger1P || isLocalRescuer1P;

            if (st.isDowned()) {
                // Reset latches on fresh transition into DOWNED
                if (tr.prevPhase != PlayerDownedState.Phase.DOWNED) {
                    tr.hitPlayed = false;
                    tr.landPlayed = false;
                    tr.rescueReliefPlayed = false;
                    tr.wasDragged = false;
                    tr.wasRising = false;
                    tr.wasLocalDragger = false;
                    tr.wasLocalRescuer = false;
                    tr.lastGaspCounter = st.getGaspCounter();
                    tr.lastWrapCycle = -1;
                    tr.lastDragPullIdx = -1;
                    tr.lastDragFootIdx = -1;
                    tr.dragPhaseAccum = 0f;
                }

                // 1. Tinnitus onset (STRICTLY Victim 1P ONLY!)
                if (!tr.hitPlayed && st.getDownedTicks() >= 0) {
                    tr.hitPlayed = true;
                    if (isLocalVictim1P) {
                        playInternal(mc, ModSounds.DOWNED_TINNITUS_ONSET.get(), 0.24f, 1.0f);
                    }
                }

                // 2. Body impact thud at u >= 0.76 (tick 13): 1P skull-conducted vs 3P wooden corridor thud
                if (!tr.landPlayed && st.getDownedTicks() >= 13) {
                    tr.landPlayed = true;
                    if (isLocalVictim1P) {
                        playInternal(mc, ModSounds.DOWNED_BODY_FALL_1P.get(), 0.95f, 1.0f);
                    } else if (target.distanceToSqr(local) <= 28.0 * 28.0) {
                        playSpatial(level, target.getX(), target.getY() + 0.15, target.getZ(),
                                ModSounds.DOWNED_BODY_FALL_3P.get(), 0.92f, 1.0f);
                    }
                }

                // 3. Automatic weak downed breathing (gasp_weak — synced from server every ~4.0s)
                if (st.getGaspCounter() != tr.lastGaspCounter) {
                    tr.lastGaspCounter = st.getGaspCounter();
                    if (isLocalVictim1P) {
                        playInternal(mc, ModSounds.DOWNED_GASP_WEAK.get(), 0.42f, 1.0f);
                    } else if (target.distanceToSqr(local) <= 16.0 * 16.0) {
                        playSpatial(level, target.getX(), target.getY() + 0.20, target.getZ(),
                                ModSounds.DOWNED_GASP_WEAK.get(), 0.34f, 1.0f);
                    }
                }

                // 4. Drag audio (grab, rhythmic 1P-muffled vs 3P-wool-coat pull, staggered wood boot steps, drop)
                boolean draggedNow = st.isBeingDragged();
                if (draggedNow && !tr.wasDragged) {
                    tr.lastDragPullIdx = -1;
                    tr.lastDragFootIdx = -1;
                    tr.dragPhaseAccum = 0f;
                    if (isLocalVictim1P) {
                        playInternal(mc, ModSounds.DOWNED_DRAG_GRAB.get(), 0.78f, 1.0f);
                    } else if (isLocalDragger1P) {
                        playInternal(mc, ModSounds.DOWNED_DRAG_GRAB.get(), 0.88f, 1.0f);
                    } else if (target.distanceToSqr(local) <= 22.0 * 22.0) {
                        playSpatial(level, target.getX(), target.getY() + 0.2, target.getZ(),
                                ModSounds.DOWNED_DRAG_GRAB.get(), 0.74f, 1.0f);
                    }
                } else if (!draggedNow && tr.wasDragged) {
                    if (isLocalVictim1P) {
                        playInternal(mc, ModSounds.DOWNED_DRAG_DROP.get(), 0.78f, 1.0f);
                        playInternal(mc, ModSounds.DOWNED_GASP_WEAK.get(), 0.34f, 1.0f);
                    } else if (isActor1P || tr.wasLocalDragger) {
                        playInternal(mc, ModSounds.DOWNED_DRAG_DROP.get(), 0.84f, 1.0f);
                    } else if (target.distanceToSqr(local) <= 22.0 * 22.0) {
                        playSpatial(level, target.getX(), target.getY() + 0.2, target.getZ(),
                                ModSounds.DOWNED_DRAG_DROP.get(), 0.72f, 1.0f);
                        playSpatial(level, target.getX(), target.getY() + 0.2, target.getZ(),
                                ModSounds.DOWNED_GASP_WEAK.get(), 0.26f, 1.0f);
                    }
                }
                tr.wasDragged = draggedNow;

                if (draggedNow && st.getDragTicks() >= 8 && st.clientDragSpeed > 0.22f) {
                    // Advance drag cadence proportional to real movement speed (V8 default: 0.88s/step at 1.45 m/s)
                    float rateNorm = Mth.clamp(st.clientDragSpeed / 1.45f, 0.55f, 1.35f);
                    tr.dragPhaseAccum += (0.05f / 0.88f) * rateNorm;

                    int pullIdx = Mth.floor(tr.dragPhaseAccum - 0.14f);
                    if (pullIdx != tr.lastDragPullIdx && pullIdx >= 0) {
                        tr.lastDragPullIdx = pullIdx;
                        float pitch = Mth.clamp(0.88f + rateNorm * 0.12f, 0.84f, 1.18f);
                        if (isLocalVictim1P) {
                            // Victim 1P: muffled 358Hz floor-conducted drag
                            playInternal(mc, ModSounds.DOWNED_DRAG_PULL_1P.get(), 0.88f, pitch);
                        } else if (isLocalDragger1P) {
                            // Dragger 1P: crisp close-up 1581Hz wool/canvas friction
                            playInternal(mc, ModSounds.DOWNED_DRAG_PULL_3P.get(), 0.90f, pitch);
                        } else if (target.distanceToSqr(local) <= 24.0 * 24.0) {
                            // Standing Bystander 3P: crisp textured wool-coat drag
                            playSpatial(level, target.getX(), target.getY() + 0.15, target.getZ(),
                                    ModSounds.DOWNED_DRAG_PULL_3P.get(), 0.95f, pitch);
                        }
                    }

                    // Staggered wooden-floor boot footsteps (STRICTLY stripped from Victim 1P!)
                    int footIdx = Mth.floor(tr.dragPhaseAccum * 2.0f);
                    if (footIdx != tr.lastDragFootIdx && footIdx >= 0 && !isLocalVictim1P) {
                        tr.lastDragFootIdx = footIdx;
                        float footPitch = (footIdx % 2 == 0) ? 0.96f : 1.04f;
                        Player dragger = st.getDraggerUuid() != null ? level.getPlayerByUUID(st.getDraggerUuid()) : null;
                        double fx = dragger != null ? dragger.getX() : target.getX();
                        double fy = dragger != null ? dragger.getY() : target.getY();
                        double fz = dragger != null ? dragger.getZ() : target.getZ();
                        if (isLocalDragger1P) {
                            playInternal(mc, ModSounds.DOWNED_DRAGGER_STEP.get(), 0.82f, footPitch);
                        } else if (local.distanceToSqr(fx, fy, fz) <= 22.0 * 22.0) {
                            playSpatial(level, fx, fy + 0.05, fz, ModSounds.DOWNED_DRAGGER_STEP.get(), 0.90f, footPitch);
                        }
                    }
                }

                // 5. Rescue foley (bandage/medkit wrap every ~0.65s = 13 ticks, relief breath at 72%)
                if (st.isBeingRescued()) {
                    int wrapCycle = st.getRescueProgressTicks() / 13;
                    if (wrapCycle != tr.lastWrapCycle) {
                        tr.lastWrapCycle = wrapCycle;
                        if (isLocalRescuer1P) {
                            playInternal(mc, ModSounds.DOWNED_RESCUE_WRAP.get(), 0.82f, 1.0f);
                        } else if (isLocalVictim1P) {
                            playInternal(mc, ModSounds.DOWNED_RESCUE_WRAP.get(), 0.60f, 1.0f);
                        } else if (target.distanceToSqr(local) <= 18.0 * 18.0) {
                            playSpatial(level, target.getX(), target.getY() + 0.3, target.getZ(),
                                    ModSounds.DOWNED_RESCUE_WRAP.get(), 0.64f, 1.0f);
                        }
                    }
                    if (!tr.rescueReliefPlayed && st.getRescueProgress(0f) >= 0.72f) {
                        tr.rescueReliefPlayed = true;
                        if (isLocalVictim1P) {
                            playInternal(mc, ModSounds.DOWNED_GASP_WEAK.get(), 0.36f, 1.04f);
                        } else if (target.distanceToSqr(local) <= 16.0 * 16.0) {
                            playSpatial(level, target.getX(), target.getY() + 0.25, target.getZ(),
                                    ModSounds.DOWNED_GASP_WEAK.get(), 0.28f, 1.04f);
                        }
                    }
                } else {
                    tr.lastWrapCycle = -1;
                    tr.rescueReliefPlayed = false;
                }
            } else if (st.isRising() && !tr.wasRising) {
                // Rescue finished! Play crisp stand-up foley on Victim 1P, Rescuer 1P, or nearby 3P
                tr.wasRising = true;
                if (isLocalVictim1P) {
                    playInternal(mc, ModSounds.DOWNED_RESCUE_UP.get(), 0.82f, 1.0f);
                } else if (tr.wasLocalRescuer) {
                    rescueSuccessBannerTicks = 50;
                    playInternal(mc, ModSounds.DOWNED_RESCUE_UP.get(), 0.85f, 1.0f);
                } else if (target.distanceToSqr(local) <= 20.0 * 20.0) {
                    playSpatial(level, target.getX(), target.getY() + 0.4, target.getZ(),
                            ModSounds.DOWNED_RESCUE_UP.get(), 0.76f, 1.0f);
                }
            } else if (st.getPhase() == PlayerDownedState.Phase.NONE) {
                tr.wasRising = false;
                tr.wasDragged = false;
            }

            tr.wasLocalDragger = isLocalDragger1P;
            tr.wasLocalRescuer = isLocalRescuer1P;
            tr.prevPhase = st.getPhase();
        }
    }

    private static void playInternal(Minecraft mc, SoundEvent event, float volume, float pitch) {
        mc.getSoundManager().play(SimpleSoundInstance.forUI(event, pitch, volume));
    }

    private static void playSpatial(ClientLevel level, double x, double y, double z, SoundEvent event, float volume, float pitch) {
        level.playLocalSound(x, y, z, event, SoundSource.PLAYERS, volume, pitch, false);
    }

    // ---- Camera Angle & FOV Helpers for ClientEventHandler ----

    public static float computeCameraYawOffsetDegrees(LocalPlayer player, float partialTick) {
        PlayerDownedState st = player.getData(ModAttachments.PLAYER_DOWNED);
        if (st.isDowned()) {
            return st.getClientRescueYawOffset(partialTick);
        }
        if (st.isRising()) {
            float s = smoothstep(0f, 1f, st.getRiseProgress(partialTick));
            return Mth.lerp(s, st.clientRiseStartYawOffset, 0f);
        }
        return 0f;
    }

    public static float computeCameraRollDegrees(LocalPlayer player, float partialTick) {
        PlayerDownedState st = player.getData(ModAttachments.PLAYER_DOWNED);

        if (st.isDowned()) {
            float u = Mth.clamp(((st.getDownedTicks() + partialTick) / 20.0f) / DownedPoseMath.FALL_DURATION_SEC, 0f, 1f);
            float td = Math.max(0f, ((st.getDownedTicks() + partialTick) / 20.0f) - DownedPoseMath.FALL_DURATION_SEC);
            float fRoll = DownedPoseMath.FINAL_ROLL_DEG;
            float roll;
            if (u < 0.20f) {
                roll = Mth.sin((u / 0.20f) * Mth.PI) * 6.5f;
            } else if (u < 0.54f) {
                roll = Mth.lerp(smoothstep(0f, 1f, (u - 0.20f) / 0.34f), 0f, fRoll * 0.44f);
            } else if (u < 0.82f) {
                roll = Mth.lerp((float) Math.pow((u - 0.54f) / 0.28f, 1.35), fRoll * 0.44f, fRoll * 1.10f);
            } else if (u < 1.0f) {
                roll = Mth.lerp(smoothstep(0f, 1f, (u - 0.82f) / 0.18f), fRoll * 1.10f, fRoll);
            } else {
                roll = (fRoll + Mth.sin(td * 0.6f) * 0.9f + st.getBleedProgress() * 3.5f)
                        * st.getClientRescueRollScale(partialTick);
            }

            float dragLift = st.getClientDragLift(partialTick);
            if (st.isBeingDragged() && dragLift > 0.005f) {
                float cycles = st.getClientDragCycles(partialTick);
                int k = Mth.floor(cycles);
                float frac = cycles - k;
                float alt = (k % 2 == 0) ? 1.0f : -1.0f;
                float speedFactor = Mth.clamp(st.clientDragSpeed / 1.45f, 0.2f, 1.25f);
                float heave = (float) Math.pow(Math.max(0f, Mth.sin(frac * Mth.PI)), 1.45) * speedFactor;
                roll += (Mth.sin(cycles * Mth.PI) * 5.8f + alt * heave * 3.5f) * dragLift;
            } else if (st.isBeingDragged() && st.getDragTicks() < 8) {
                float g = (st.getDragTicks() + partialTick) / 7.6f;
                roll += Mth.sin(Mth.clamp(g, 0f, 1f) * Mth.PI) * 1.4f;
            }
            return roll;
        }
        if (st.isRising()) {
            float s = smoothstep(0f, 1f, st.getRiseProgress(partialTick));
            return Mth.lerp(s, st.clientRiseStartRoll, Mth.sin(s * Mth.PI) * -6.0f);
        }
        if (st.isWeak()) {
            float fade = Mth.clamp((st.getWeaknessTicks() - partialTick) / 80.0f, 0f, 1f);
            float wt = (st.clientWeakElapsedTicks + partialTick) / 20.0f;
            return Mth.sin(wt * 1.9f) * 3.2f * fade;
        }
        if (st.isActorInDragVisual()) {
            float crouch = st.getActorDragCrouch(partialTick);
            float stepPhase = st.getActorDragStepPhase(partialTick);
            return Mth.sin(stepPhase) * 1.8f * crouch;
        }
        return 0f;
    }

    public static float computeCameraPitchOffsetDegrees(LocalPlayer player, float partialTick) {
        PlayerDownedState st = player.getData(ModAttachments.PLAYER_DOWNED);

        if (st.isDowned()) {
            float u = Mth.clamp(((st.getDownedTicks() + partialTick) / 20.0f) / DownedPoseMath.FALL_DURATION_SEC, 0f, 1f);
            float td = Math.max(0f, ((st.getDownedTicks() + partialTick) / 20.0f) - DownedPoseMath.FALL_DURATION_SEC);
            if (u < 0.20f) {
                float a = u / 0.20f;
                return -Mth.sin(a * Mth.PI) * 5.8f + a * 9.0f;
            } else if (u < 0.54f) {
                return Mth.lerp(smoothstep(0f, 1f, (u - 0.20f) / 0.34f), 9.0f, 22.0f);
            } else if (u < 0.82f) {
                float c = (u - 0.54f) / 0.28f;
                return Mth.lerp((float) Math.pow(c, 1.9), 22.0f, DownedPoseMath.FINAL_PITCH_DEG + 6.0f)
                        + Mth.sin(c * Mth.PI) * 11.0f;
            } else if (u < 1.0f) {
                float d = (u - 0.82f) / 0.18f;
                return Mth.lerp(smoothstep(0f, 1f, d), DownedPoseMath.FINAL_PITCH_DEG + 6.0f, DownedPoseMath.FINAL_PITCH_DEG)
                        + Mth.sin(d * Mth.PI * 5f) * (1f - d) * 3.0f;
            }

            float pitch = DownedPoseMath.FINAL_PITCH_DEG + Mth.sin(td * 1.65f) * 0.9f;
            float dragLift = st.getClientDragLift(partialTick);
            if (dragLift > 0.005f) {
                boolean collar = st.isBeingDragged() ? st.isDragCollarGrip() : st.clientLastDragCollar;
                float cycles = st.getClientDragCycles(partialTick);
                float frac = cycles - Mth.floor(cycles);
                float speedFactor = Mth.clamp(st.clientDragSpeed / 1.45f, 0.2f, 1.25f);
                float heave = st.isBeingDragged()
                        ? (float) Math.pow(Math.max(0f, Mth.sin(frac * Mth.PI)), 1.45) * speedFactor
                        : 0f;
                float addPitch = collar ? (-9.0f - heave * 2.8f) : (2.0f + heave * 2.4f);
                pitch += addPitch * dragLift;
            }
            // Smooth look-up toward teammate during rescue (kneel_in -> treating)
            pitch += st.getClientRescuePitchOffset(partialTick);
            return pitch;
        }
        if (st.isRising()) {
            float s = smoothstep(0f, 1f, st.getRiseProgress(partialTick));
            return Mth.lerp(s, st.clientRiseStartPitchOffset, 4.0f) + Mth.sin(s * Mth.PI) * 12.0f;
        }
        if (st.isWeak()) {
            float fade = Mth.clamp((st.getWeaknessTicks() - partialTick) / 80.0f, 0f, 1f);
            float wt = (st.clientWeakElapsedTicks + partialTick) / 20.0f;
            return (4.0f + Mth.cos(wt * 1.5f) * 2.0f) * fade;
        }
        return 0f;
    }

    public static float computeFovMultiplier(LocalPlayer player) {
        PlayerDownedState st = player.getData(ModAttachments.PLAYER_DOWNED);
        if (st.isDowned()) {
            float dragStretch = st.isBeingDragged() ? Mth.clamp(st.clientDragSpeed * 0.026f, 0f, 0.052f) : 0f;
            return 1.0f - currentHeartPulse * 0.013f + dragStretch;
        }
        if (st.isActorInDragVisual()) {
            float crouch = st.clientActorDragCrouch;
            float lift = st.clientActorDragLift;
            float cyc = st.clientActorDragStepPhase / Mth.TWO_PI;
            float frac = cyc - Mth.floor(cyc);
            float heave = st.isDraggingSomeone()
                    ? (float) Math.pow(Math.max(0f, Mth.sin(frac * Mth.PI)), 1.45) * lift
                    : 0f;
            return 1.0f + crouch * 0.022f + heave * 0.026f;
        }
        if (st.isActorInRescueVisual()) {
            return Mth.lerp(st.clientActorRescueKneel, 1.0f, 0.97f);
        }
        return 1.0f;
    }

    private static float smoothstep(float e0, float e1, float x) {
        float t = Mth.clamp((x - e0) / (e1 - e0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }
}
