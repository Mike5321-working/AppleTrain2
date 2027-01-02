package com.mike5321.appletrain.client.downed;

import com.mike5321.appletrain.client.gui.StoryScreen;
import com.mike5321.appletrain.client.screen.PassengerScreen;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.PassengerInventory;
import com.mike5321.appletrain.network.DownedActionPayload;
import com.mike5321.appletrain.registry.ModSounds;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mike5321.appletrain.state.player.PlayerDownedState.FallStyle;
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
 * 2. Perspective-separated audio routing (two-beat knee/body fall, crawl haul scrapes, staged rescue foley, pull-up)
 * 3. Frame-rate-independent spring-damper heavy head look inertia & camera roll/pitch/FOV choreography
 */
public final class DownedClientController {
    private static final class AudioTrack {
        boolean hitPlayed;
        boolean kneePlayed;
        boolean landPlayed;
        boolean settleSlapPlayed;
        boolean kitPlacePlayed;
        boolean rescueClaspPlayed;
        boolean rescueReliefPlayed;
        boolean wasDragged;
        boolean wasRising;
        boolean wasLocalDragger;
        boolean wasLocalRescuer;
        int lastGaspCounter;
        int lastWrapCycle = -1;
        int lastCrawlPullIdx = -1;
        int lastDragPullIdx = -1;
        int lastDragFootIdx = -1;
        float dragPhaseAccum = 0f;
        PlayerDownedState.Phase prevPhase = PlayerDownedState.Phase.NONE;
    }

    private static final Map<UUID, AudioTrack> AUDIO_TRACKS = new HashMap<>();

    private static boolean clientHoldingRescue = false;
    private static int clientRescueTargetId = -1;
    private static @Nullable Player hoveredDownedTarget = null;
    private static int rescueSuccessBannerTicks = 0;
    private static long lastSpringNano = 0L;

    // Victim 1P physiological live state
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
        lastSpringNano = 0L;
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
                } else if (!ClientStateCache.story.isEmpty()) {
                    var game = ClientStateCache.getGameState();
                    if (game == null || game.getFade() <= 0) {
                        mc.setScreen(PassengerInventory.active(local)
                                ? PassengerScreen.openStory(local)
                                : new StoryScreen());
                    }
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

        float dt = 0.05f;
        float fallU = state.getFallProgress(0f);
        float downedRamp = smoothstep(0.10f, 1.0f, fallU);
        float bleedP = state.getBleedProgress();
        float rescueRelief = state.isBeingRescued() ? smoothstep(0f, 1f, state.getRescueProgress(0f)) : 0f;
        float effectiveBleed = Mth.lerp(rescueRelief, bleedP, 0.12f);

        float remSec = state.getBleedSecondsRemaining();
        float blackout = state.isBeingRescued() ? 0f : smoothstep(2.2f, 0.1f, remSec);
        float fade = 1.0f - smoothstep(0.30f, 0.92f, blackout);

        float freqHz = Mth.lerp(effectiveBleed * 0.5f, 1.60f, 0.54f);
        heartPhase += dt * freqHz;
        float frac = heartPhase - Mth.floor(heartPhase);
        float lub = (float) Math.exp(-Math.pow((frac - 0.075f) / 0.045f, 2));
        float dub = 0.76f * (float) Math.exp(-Math.pow((frac - 0.225f) / 0.056f, 2));
        float raw = Math.max(lub, dub);

        float panicAdd = (state.isBeingDragged() ? 0.18f : 0f) + state.clientCrawlWeight * 0.12f;
        currentBpm = Mth.lerp(effectiveBleed, 96f, 33f) * fade;
        currentHeartWeight = Mth.clamp((0.40f + 0.90f * (float) Math.pow(effectiveBleed, 0.75) + panicAdd) * 1.15f * fade, 0f, 1.6f);
        float heartLoudness = Mth.clamp((0.32f + 0.85f * (float) Math.pow(effectiveBleed, 0.70) + panicAdd * 0.4f) * 1.10f * fade, 0f, 1.3f);
        currentHeartPulse = Mth.clamp(raw * (0.45f + 0.55f * Mth.clamp(currentHeartWeight, 0f, 1.3f)), 0f, 1.35f) * fade;

        int cycle = Mth.floor(heartPhase);
        if (cycle != lastHeartCycle && cycle >= 0 && heartLoudness > 0.05f) {
            lastHeartCycle = cycle;
            boolean deep = currentBpm < 68f;
            SoundEvent hb = deep ? ModSounds.DOWNED_HEARTBEAT_DEEP.get() : ModSounds.DOWNED_HEARTBEAT_EARLY.get();
            playInternal(mc, hb, Mth.clamp(heartLoudness * 0.88f, 0.12f, 1.0f), deep ? 0.95f : 1.0f);
        }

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
                if (tr.prevPhase != PlayerDownedState.Phase.DOWNED) {
                    tr.hitPlayed = false;
                    tr.kneePlayed = false;
                    tr.landPlayed = false;
                    tr.settleSlapPlayed = false;
                    tr.kitPlacePlayed = false;
                    tr.rescueClaspPlayed = false;
                    tr.rescueReliefPlayed = false;
                    tr.wasDragged = false;
                    tr.wasRising = false;
                    tr.wasLocalDragger = false;
                    tr.wasLocalRescuer = false;
                    tr.lastGaspCounter = st.getGaspCounter();
                    tr.lastWrapCycle = -1;
                    tr.lastCrawlPullIdx = -1;
                    tr.lastDragPullIdx = -1;
                    tr.lastDragFootIdx = -1;
                    tr.dragPhaseAccum = 0f;
                }

                // 1. Tinnitus onset (Victim 1P)
                if (!tr.hitPlayed && st.getDownedPoseTicks() >= 0) {
                    tr.hitPlayed = true;
                    if (isLocalVictim1P) {
                        playInternal(mc, ModSounds.DOWNED_TINNITUS_ONSET.get(), 0.26f, 1.0f);
                    }
                }

                // 2a. First-beat rear-wall slam thud at tick 4 (~0.20s) for WALL_SLUMP!
                FallStyle style = st.getFallStyle();
                if (style == FallStyle.WALL_SLUMP && !tr.kneePlayed && st.getDownedPoseTicks() >= 4) {
                    tr.kneePlayed = true;
                    if (isLocalVictim1P) {
                        playInternal(mc, ModSounds.DOWNED_BODY_FALL_1P.get(), 0.56f, 1.16f);
                    } else if (target.distanceToSqr(local) <= 24.0 * 24.0) {
                        playSpatial(level, target.getX(), target.getY() + 0.85, target.getZ(),
                                ModSounds.DOWNED_BODY_FALL_3P.get(), 0.54f, 1.16f);
                    }
                }

                // 2b. Heavy main torso/hip floor-slam thud synced to gravity impact (tick 11..12)
                int slamTick = (style == FallStyle.POISON_CLUTCH || style == FallStyle.WALL_SLUMP) ? 12 : 11;
                if (!tr.landPlayed && st.getDownedPoseTicks() >= slamTick) {
                    tr.landPlayed = true;
                    if (isLocalVictim1P) {
                        playInternal(mc, ModSounds.DOWNED_BODY_FALL_1P.get(), 1.0f, 0.91f);
                    } else if (target.distanceToSqr(local) <= 28.0 * 28.0) {
                        playSpatial(level, target.getX(), target.getY() + 0.12, target.getZ(),
                                ModSounds.DOWNED_BODY_FALL_3P.get(), 0.98f, 0.91f);
                    }
                }

                // 2c. Secondary delayed arm/boot cloth slap onto carpet (~0.15s after torso slam)
                if (!tr.settleSlapPlayed && st.getDownedPoseTicks() >= slamTick + 3) {
                    tr.settleSlapPlayed = true;
                    if (isLocalVictim1P) {
                        playInternal(mc, ModSounds.DOWNED_DRAG_DROP.get(), 0.40f, 0.94f);
                    } else if (target.distanceToSqr(local) <= 22.0 * 22.0) {
                        playSpatial(level, target.getX(), target.getY() + 0.08, target.getZ(),
                                ModSounds.DOWNED_DRAG_DROP.get(), 0.36f, 0.94f);
                    }
                }

                // 3. Automatic weak downed breathing
                if (st.getGaspCounter() != tr.lastGaspCounter) {
                    tr.lastGaspCounter = st.getGaspCounter();
                    if (isLocalVictim1P) {
                        playInternal(mc, ModSounds.DOWNED_GASP_WEAK.get(), 0.42f, 1.0f);
                    } else if (target.distanceToSqr(local) <= 16.0 * 16.0) {
                        playSpatial(level, target.getX(), target.getY() + 0.20, target.getZ(),
                                ModSounds.DOWNED_GASP_WEAK.get(), 0.34f, 1.0f);
                    }
                }

                // 3b. Hand-over-hand pulse crawl foley (carpet cloth haul + strained breath!)
                if (st.clientCrawlWeight > 0.45f && st.clientCrawlSpeed > 0.08f) {
                    int crawlIdx = Mth.floor(st.clientCrawlPhase / Mth.PI);
                    if (crawlIdx != tr.lastCrawlPullIdx && crawlIdx >= 0) {
                        tr.lastCrawlPullIdx = crawlIdx;
                        float pitch = (crawlIdx % 2 == 0) ? 1.08f : 1.16f;
                        if (isLocalVictim1P) {
                            playInternal(mc, ModSounds.DOWNED_DRAG_PULL_1P.get(), 0.42f, pitch);
                            if (crawlIdx % 2 == 0) {
                                playInternal(mc, ModSounds.DOWNED_GASP_WEAK.get(), 0.26f, 1.08f);
                            }
                        } else if (target.distanceToSqr(local) <= 16.0 * 16.0) {
                            playSpatial(level, target.getX(), target.getY() + 0.12, target.getZ(),
                                    ModSounds.DOWNED_DRAG_PULL_3P.get(), 0.40f, pitch);
                        }
                    }
                }

                // 4. Drag audio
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
                    }
                }
                tr.wasDragged = draggedNow;

                if (draggedNow && st.getDragPoseTicks() >= 8 && st.clientDragSpeed > 0.22f) {
                    float rateNorm = Mth.clamp(st.clientDragSpeed / 1.45f, 0.55f, 1.35f);
                    tr.dragPhaseAccum += (0.05f / 0.88f) * rateNorm;

                    int pullIdx = Mth.floor(tr.dragPhaseAccum - 0.14f);
                    if (pullIdx != tr.lastDragPullIdx && pullIdx >= 0) {
                        tr.lastDragPullIdx = pullIdx;
                        float pitch = Mth.clamp(0.88f + rateNorm * 0.12f, 0.84f, 1.18f);
                        if (isLocalVictim1P) {
                            playInternal(mc, ModSounds.DOWNED_DRAG_PULL_1P.get(), 0.88f, pitch);
                        } else if (isLocalDragger1P) {
                            playInternal(mc, ModSounds.DOWNED_DRAG_PULL_3P.get(), 0.90f, pitch);
                        } else if (target.distanceToSqr(local) <= 24.0 * 24.0) {
                            playSpatial(level, target.getX(), target.getY() + 0.15, target.getZ(),
                                    ModSounds.DOWNED_DRAG_PULL_3P.get(), 0.95f, pitch);
                        }
                    }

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

                // 5. Staged 3-Beat Rescue Foley (floor medkit drop/open -> wrap/compression -> forearm clasp!)
                if (st.isBeingRescued()) {
                    float pct = st.getRescueProgress(0f);
                    if (st.isRescueUsingMedkit() && !tr.kitPlacePlayed && pct >= 0.14f) {
                        tr.kitPlacePlayed = true;
                        if (isLocalRescuer1P || isLocalVictim1P) {
                            playInternal(mc, ModSounds.DOWNED_DRAG_DROP.get(), 0.50f, 1.32f);
                        } else if (target.distanceToSqr(local) <= 18.0 * 18.0) {
                            playSpatial(level, target.getX(), target.getY() + 0.15, target.getZ(),
                                    ModSounds.DOWNED_DRAG_DROP.get(), 0.45f, 1.32f);
                        }
                    }

                    int wrapCycle = st.getRescueProgressTicks() / (st.isRescueUsingMedkit() ? 10 : 16);
                    if (wrapCycle != tr.lastWrapCycle) {
                        tr.lastWrapCycle = wrapCycle;
                        float wrapPitch = st.isRescueUsingMedkit() ? 1.06f : 0.94f;
                        if (isLocalRescuer1P) {
                            playInternal(mc, ModSounds.DOWNED_RESCUE_WRAP.get(), 0.84f, wrapPitch);
                        } else if (isLocalVictim1P) {
                            playInternal(mc, ModSounds.DOWNED_RESCUE_WRAP.get(), 0.64f, wrapPitch);
                        } else if (target.distanceToSqr(local) <= 18.0 * 18.0) {
                            playSpatial(level, target.getX(), target.getY() + 0.3, target.getZ(),
                                    ModSounds.DOWNED_RESCUE_WRAP.get(), 0.66f, wrapPitch);
                        }
                    }

                    if (!tr.rescueClaspPlayed && pct >= 0.80f) {
                        tr.rescueClaspPlayed = true;
                        if (isLocalRescuer1P || isLocalVictim1P) {
                            playInternal(mc, ModSounds.DOWNED_DRAG_GRAB.get(), 0.62f, 1.14f);
                        } else if (target.distanceToSqr(local) <= 18.0 * 18.0) {
                            playSpatial(level, target.getX(), target.getY() + 0.3, target.getZ(),
                                    ModSounds.DOWNED_DRAG_GRAB.get(), 0.56f, 1.14f);
                        }
                    }

                    if (!tr.rescueReliefPlayed && pct >= 0.72f) {
                        tr.rescueReliefPlayed = true;
                        if (isLocalVictim1P) {
                            playInternal(mc, ModSounds.DOWNED_GASP_WEAK.get(), 0.38f, 1.05f);
                        } else if (target.distanceToSqr(local) <= 16.0 * 16.0) {
                            playSpatial(level, target.getX(), target.getY() + 0.25, target.getZ(),
                                    ModSounds.DOWNED_GASP_WEAK.get(), 0.28f, 1.05f);
                        }
                    }
                } else {
                    tr.lastWrapCycle = -1;
                    tr.kitPlacePlayed = false;
                    tr.rescueClaspPlayed = false;
                    tr.rescueReliefPlayed = false;
                }
            } else if (st.isRising() && !tr.wasRising) {
                tr.wasRising = true;
                if (isLocalVictim1P) {
                    playInternal(mc, ModSounds.DOWNED_RESCUE_UP.get(), 0.85f, 1.0f);
                } else if (tr.wasLocalRescuer) {
                    rescueSuccessBannerTicks = 50;
                    playInternal(mc, ModSounds.DOWNED_RESCUE_UP.get(), 0.88f, 1.0f);
                } else if (target.distanceToSqr(local) <= 20.0 * 20.0) {
                    playSpatial(level, target.getX(), target.getY() + 0.4, target.getZ(),
                            ModSounds.DOWNED_RESCUE_UP.get(), 0.78f, 1.0f);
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

    // ---- Spring-Damper Heavy Head Inertia & Camera Choreography ----

    /**
     * Advances frame-rate-independent under-damped spring inertia for the downed local player's head look,
     * applying physical weight and momentum without making the mouse feel dead.
     */
    public static void updateSpringHeadLook(LocalPlayer player, float partialTick) {
        PlayerDownedState st = player.getData(ModAttachments.PLAYER_DOWNED);
        long now = System.nanoTime();
        float dt = (lastSpringNano == 0L) ? 0.016f : Mth.clamp((now - lastSpringNano) * 1.0e-9f, 0.001f, 0.05f);
        lastSpringNano = now;

        if (!st.isDowned()) {
            return;
        }
        if (!st.clientSpringLookInit) {
            st.clientTargetLookYaw = 0f;
            st.clientTargetLookPitch = Mth.clamp(player.getXRot(), -24.0f, 40.0f);
            st.clientSpringLookYaw = 0f;
            st.clientSpringLookPitch = st.clientTargetLookPitch;
            st.clientSpringYawVel = 0f;
            st.clientSpringPitchVel = 0f;
            st.clientSpringLookInit = true;
        }

        // Physical spring-damper (omega = 9.2 rad/s, zeta = 0.84 -> heavy exhausted head with subtle inertia!)
        float stiffness = 84.0f;
        float damping = 15.4f;

        float errYaw = st.clientTargetLookYaw - st.clientSpringLookYaw;
        st.clientSpringYawVel += (errYaw * stiffness - st.clientSpringYawVel * damping) * dt;
        st.clientSpringLookYaw += st.clientSpringYawVel * dt;

        float errPitch = st.clientTargetLookPitch - st.clientSpringLookPitch;
        st.clientSpringPitchVel += (errPitch * stiffness - st.clientSpringPitchVel * damping) * dt;
        st.clientSpringLookPitch += st.clientSpringPitchVel * dt;

        // Anchor base look yaw around fallYaw (or crawling direction)
        float newYaw = st.getRenderFallYaw(partialTick) + st.clientSpringLookYaw;
        float newPitch = Mth.clamp(st.clientSpringLookPitch, -36.0f, 52.0f);
        player.setYRot(newYaw);
        player.yRotO = newYaw;
        player.setXRot(newPitch);
        player.xRotO = newPitch;
    }

    public static float computeCameraYawOffsetDegrees(LocalPlayer player, float partialTick) {
        updateSpringHeadLook(player, partialTick);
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
            FallStyle style = st.getFallStyle();
            int side = st.getFallSide();
            float u = Mth.clamp(((st.getDownedTicks() + partialTick) / 20.0f) / DownedPoseMath.FALL_DURATION_SEC, 0f, 1f);
            float td = Math.max(0f, ((st.getDownedTicks() + partialTick) / 20.0f) - DownedPoseMath.FALL_DURATION_SEC);

            float targetRestRoll = switch (style) {
                case WALL_SLUMP -> side * 19.5f;
                case BACK_SLUMP -> -side * 16.5f;
                case KNEE_COLLAPSE_SIDE -> side * 28.5f;
                case POISON_CLUTCH -> side * 25.0f;
            };
            float impactU = switch (style) {
                case BACK_SLUMP -> 0.55f;
                case KNEE_COLLAPSE_SIDE -> 0.56f;
                case WALL_SLUMP -> 0.58f;
                case POISON_CLUTCH -> 0.60f;
            };
            float slamSign = (style == FallStyle.BACK_SLUMP) ? -side : side;
            float slamWhip = DownedPoseMath.dampedImpactBounce(impactU, 0.22f, u) * slamSign * 8.5f;

            float roll;
            if (u < 0.22f) {
                roll = Mth.sin((u / 0.22f) * Mth.PI) * side * 8.0f;
            } else if (u < 1.0f) {
                float k = DownedPoseMath.easeInGravity(0.22f, impactU, u, 1.95f);
                roll = Mth.lerp(k, side * 3.0f, targetRestRoll) + slamWhip;
            } else {
                roll = (targetRestRoll + Mth.sin(td * 0.65f) * 1.2f + slamSign * st.getBleedProgress() * 3.5f)
                        * st.getClientRescueRollScale(partialTick);
            }

            // Hand-over-hand pulse crawl shoulder roll!
            float crawlW = st.getClientCrawlWeight(partialTick);
            if (crawlW > 0.01f) {
                float crawlRoll = Mth.sin(st.getClientCrawlPhase(partialTick)) * 7.2f;
                roll = Mth.lerp(crawlW, roll, crawlRoll);
            }

            float dragLift = st.getClientDragLift(partialTick);
            if (st.isBeingDragged() && dragLift > 0.005f) {
                float cycles = st.getClientDragCycles(partialTick);
                int k = Mth.floor(cycles);
                float frac = cycles - k;
                float alt = (k % 2 == 0) ? 1.0f : -1.0f;
                float speedFactor = Mth.clamp(st.getClientDragSpeed(partialTick) / 1.45f, 0.2f, 1.25f);
                float heave = (float) Math.pow(Math.max(0f, Mth.sin(frac * Mth.PI)), 1.45) * speedFactor;
                roll = Mth.lerp(dragLift, roll, Mth.sin(cycles * Mth.PI) * 5.2f + alt * heave * 3.2f);
            }
            return roll;
        }
        if (st.isRising()) {
            float sp = st.getRiseProgress(partialTick);
            float s = smoothstep(0f, 1f, sp);
            return Mth.lerp(s, st.clientRiseStartRoll, 0f) + Mth.sin(sp * Mth.PI * 1.5f) * -5.2f * (1f - s);
        }
        if (st.isWeak()) {
            float fade = Mth.clamp((st.getWeaknessTicks() - partialTick) / 80.0f, 0f, 1f);
            float wt = (st.clientWeakElapsedTicks + partialTick) / 20.0f;
            return Mth.sin(wt * 1.9f) * 3.2f * fade;
        }
        if (st.isActorInRescueVisual() && st.isActorLiftingUp()) {
            float liftP = st.getActorLiftProgress(partialTick);
            return Mth.sin(liftP * Mth.PI) * -2.8f;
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
            FallStyle style = st.getFallStyle();
            float u = Mth.clamp(((st.getDownedTicks() + partialTick) / 20.0f) / DownedPoseMath.FALL_DURATION_SEC, 0f, 1f);
            float td = Math.max(0f, ((st.getDownedTicks() + partialTick) / 20.0f) - DownedPoseMath.FALL_DURATION_SEC);

            if (u < 1.0f) {
                if (style == FallStyle.BACK_SLUMP || style == FallStyle.WALL_SLUMP) {
                    // Gunshot / wall hit: snaps upward (-12 deg), whips back on floor back-slam, settles at +8 deg!
                    float impactU = (style == FallStyle.BACK_SLUMP) ? 0.55f : 0.58f;
                    float snapUp = -Mth.sin(Mth.clamp(u / 0.20f, 0f, 1f) * Mth.PI) * 12.0f;
                    float slamBackWhip = -DownedPoseMath.dampedImpactBounce(impactU, 0.20f, u) * 8.5f;
                    float settleDown = smoothstep(0.22f, 0.90f, u) * 8.0f;
                    return snapUp + slamBackWhip + settleDown;
                } else {
                    // Forward topple / Poison: pitches smoothly forward with falling body (+15 deg), cheek-slams floor, settles at +7 deg!
                    float impactU = (style == FallStyle.KNEE_COLLAPSE_SIDE) ? 0.56f : 0.60f;
                    float toppleDip = Mth.sin(Mth.clamp(u / impactU, 0f, 1f) * Mth.PI) * 15.0f;
                    float cheekSlam = DownedPoseMath.dampedImpactBounce(impactU, 0.19f, u) * 9.0f;
                    return toppleDip + cheekSlam + smoothstep(0.30f, 0.90f, u) * 7.0f;
                }
            }

            float pitch = 7.5f + Mth.sin(td * 1.85f) * 0.9f - st.clientGaspBoost * 3.5f;

            // Hand-over-hand crawl effort pitch bob
            float crawlW = st.getClientCrawlWeight(partialTick);
            if (crawlW > 0.01f) {
                float haul = Math.abs(Mth.sin(st.getClientCrawlPhase(partialTick)));
                pitch += (4.0f - haul * 5.5f) * crawlW;
            }

            float dragLift = st.getClientDragLift(partialTick);
            if (dragLift > 0.005f) {
                boolean collar = st.isBeingDragged() ? st.isDragCollarGrip() : st.clientLastDragCollar;
                float cycles = st.getClientDragCycles(partialTick);
                float frac = cycles - Mth.floor(cycles);
                float speedFactor = Mth.clamp(st.getClientDragSpeed(partialTick) / 1.45f, 0.2f, 1.25f);
                float heave = st.isBeingDragged()
                        ? (float) Math.pow(Math.max(0f, Mth.sin(frac * Mth.PI)), 1.45) * speedFactor
                        : 0f;
                // Ankle drag: look slightly down (+6 deg) toward your hoisted boots & dragger!
                float addPitch = collar ? (-4.0f - heave * 2.4f) : (6.0f - heave * 2.2f);
                pitch += addPitch * dragLift;
            }

            pitch += st.getClientRescuePitchOffset(partialTick);
            return pitch;
        }
        if (st.isRising()) {
            // 4-Beat Rising Pitch: looks up at rescuer -> dips forward over front lunge knee (+14 deg) -> levels out!
            float sp = st.getRiseProgress(partialTick);
            float s = smoothstep(0f, 1f, sp);
            float lungeDip = Mth.sin(Mth.clamp((sp - 0.22f) / 0.56f, 0f, 1f) * Mth.PI) * 13.5f;
            return Mth.lerp(s, st.clientRiseStartPitchOffset, 4.0f) + lungeDip;
        }
        if (st.isWeak()) {
            float fade = Mth.clamp((st.getWeaknessTicks() - partialTick) / 80.0f, 0f, 1f);
            float wt = (st.clientWeakElapsedTicks + partialTick) / 20.0f;
            return (4.5f + Mth.cos(wt * 1.5f) * 2.0f) * fade;
        }
        if (st.isActorInRescueVisual() && st.isActorLiftingUp()) {
            // Counterweight backward haul pitch on Rescuer 1P!
            float liftP = st.getActorLiftProgress(partialTick);
            return -Mth.sin(Mth.clamp(liftP / 0.85f, 0f, 1f) * Mth.PI) * 6.5f;
        }
        return 0f;
    }

    public static float computeFovMultiplier(LocalPlayer player) {
        PlayerDownedState st = player.getData(ModAttachments.PLAYER_DOWNED);
        if (st.isDowned()) {
            float u = Mth.clamp((st.getDownedTicks() / 20.0f) / DownedPoseMath.FALL_DURATION_SEC, 0f, 1f);
            float impactU = switch (st.getFallStyle()) {
                case BACK_SLUMP -> 0.55f;
                case KNEE_COLLAPSE_SIDE -> 0.56f;
                case WALL_SLUMP -> 0.58f;
                case POISON_CLUTCH -> 0.60f;
            };
            float slamPunch = DownedPoseMath.dampedImpactBounce(impactU, 0.20f, u) * 0.042f;
            float dragStretch = st.isBeingDragged() ? Mth.clamp(st.clientDragSpeed * 0.026f, 0f, 0.052f) : 0f;
            float crawlPulse = st.clientCrawlWeight * Math.abs(Mth.sin(st.clientCrawlPhase)) * 0.018f;
            return 1.0f - currentHeartPulse * 0.013f - slamPunch + dragStretch - crawlPulse;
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
            float base = Mth.lerp(st.clientActorRescueKneel, 1.0f, 0.965f);
            if (st.isActorLiftingUp()) {
                base += Mth.sin(st.getActorLiftProgress(0f) * Mth.PI) * 0.024f;
            }
            return base;
        }
        return 1.0f;
    }

    private static float smoothstep(float e0, float e1, float x) {
        float t = Mth.clamp((x - e0) / (e1 - e0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }
}
