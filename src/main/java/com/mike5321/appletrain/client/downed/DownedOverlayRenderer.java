package com.mike5321.appletrain.client.downed;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.game.ColdExposure;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix4f;

import java.util.Locale;

/**
 * Renders V8 prototype's Victim 1P near-death screen effects (desat haze, pulsing tunnel vignette,
 * capillary blood veins, curved arching eyelids, impact crimson flash, drag motion lines,
 * emerald rescue relief glow, blackout) and contextual HUD (bleedout bar, center circular
 * rescue progress ring, bystander [F]/[G] action prompt, and dragger banner).
 * Pure GuiGraphics + core shader quads — 100% compatible with Vanilla, Sodium, and Iris.
 */
public final class DownedOverlayRenderer {
    private static final ResourceLocation VEINS_TEX = AppleTrainMod.id("textures/misc/blood_veins_overlay.png");
    private static final ResourceLocation VIGNETTE_TEX = AppleTrainMod.id("textures/misc/tunnel_vignette.png");

    private DownedOverlayRenderer() {
    }

    /**
     * Layer 1 (below HUD): full-screen Victim 1P near-death visual effects + Rescuer heal rim glow.
     */
    public static void renderPostFx(GuiGraphics guiGraphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !mc.options.getCameraType().isFirstPerson()) {
            return;
        }
        PlayerDownedState st = player.getData(ModAttachments.PLAYER_DOWNED);
        float partialTick = deltaTracker.getGameTimeDeltaPartialTick(true);
        int w = guiGraphics.guiWidth();
        int h = guiGraphics.guiHeight();
        float timeSec = (player.tickCount + partialTick) / 20.0f;

        if (st.isDowned()) {
            float u = st.getFallProgress(partialTick);
            float td = Math.max(0f, ((st.getDownedTicks() + partialTick) / 20.0f) - 0.86f);
            float downedRamp = smoothstep(0.10f, 1.0f, u);
            float bleedP = st.getBleedProgress();
            float rescuePct = st.isBeingRescued() ? st.getRescueProgress(partialTick) : 0f;
            float relief = smoothstep(0f, 1f, rescuePct);
            float heartPulse = DownedClientController.getCurrentHeartPulse();
            float heartWeight = DownedClientController.getCurrentHeartWeight();

            float desat = Mth.lerp(relief, downedRamp * 0.28f + bleedP * 0.56f, 0.14f);
            float vignette = Mth.lerp(relief, 0.22f + downedRamp * 0.36f + bleedP * 0.52f, 0.20f)
                    + heartPulse * 0.20f * heartWeight;
            float bloodEdge = Mth.lerp(relief, (downedRamp * 0.62f + bleedP * 0.55f) * 1.12f, 0.22f);
            float pulseSurge = 0.60f + 0.40f * heartPulse * (0.65f + 0.55f * heartWeight);

            // Impact flash (on initial hit u < 0.20 and floor slam 0.82..1.0)
            float impactFlash = 0f;
            if (u < 0.20f) {
                impactFlash = (float) Math.pow(1.0f - u / 0.20f, 1.6) * 0.82f;
            } else if (u >= 0.82f && u < 1.0f) {
                impactFlash = (1.0f - (u - 0.82f) / 0.18f) * 0.30f;
            }

            // Curved eyelid openness (blinks on slam, stays clear for corridor/hand visibility, droops near bleedout)
            float eyelidOpen = 1.0f;
            if (u >= 0.80f && u < 1.0f) {
                float d = (u - 0.80f) / 0.20f;
                eyelidOpen = 1.0f - Mth.sin(d * Mth.PI) * 0.58f;
            } else if (u >= 1.0f) {
                float blinkWave = Math.abs((td % 7.2f) - 3.4f);
                float blink = blinkWave < 0.36f ? smoothstep(0.36f, 0f, blinkWave) * 0.48f : 0f;
                float remSec = st.getBleedSecondsRemaining();
                float deathClose = st.isBeingRescued() ? 0f : smoothstep(3.2f, 0.2f, remSec);
                float dropFlinch = (!st.isBeingDragged() && st.getDragDropTicks() > 0)
                        ? Mth.sin(Mth.clamp(1.0f - (st.getDragDropTicks() - partialTick) / 12.0f, 0f, 1f) * Mth.PI) * 0.22f
                        : 0f;
                float lateDroop = (float) Math.pow(bleedP, 1.8) * 0.36f;
                eyelidOpen = Mth.clamp(
                        Mth.lerp(relief, 0.96f - lateDroop - blink - dropFlinch + st.clientGaspBoost * 0.16f, 0.98f)
                                * (1.0f - deathClose),
                        0.02f, 1.0f
                );
            }

            float blackout = st.isBeingRescued() ? 0f : smoothstep(2.1f, 0.05f, st.getBleedSecondsRemaining());
            float healGlow = st.isBeingRescued() ? (Mth.sin(rescuePct * Mth.PI) * 0.85f + rescuePct * 0.38f) : 0f;

            // 1. Cold desaturated atmospheric wash (simulates blood-loss loss of color)
            if (desat > 0.02f) {
                int washCol = FastColor.ARGB32.colorFromFloat(Mth.clamp(desat * 0.36f, 0f, 0.38f), 0.11f, 0.13f, 0.17f);
                guiGraphics.fill(0, 0, w, h, washCol);
            }

            // 2. Organic Tunnel Vignette Texture
            drawFullscreenTintedTexture(guiGraphics, VIGNETTE_TEX, w, h, 1.0f, 1.0f, 1.0f, Mth.clamp(vignette * 0.82f, 0f, 0.94f));

            // 3. Pulsing Capillary Red Veins around edges
            if (!st.isHypothermia() && bloodEdge > 0.02f) {
                float veinAlpha = Mth.clamp(bloodEdge * pulseSurge * 0.78f, 0f, 0.92f);
                float rTint = Mth.clamp(0.88f + heartPulse * 0.22f, 0.8f, 1.0f);
                drawFullscreenTintedTexture(guiGraphics, VEINS_TEX, w, h, rTint, 0.92f, 0.92f, veinAlpha);
            }

            // 4. Subtle radial drag motion rim when dragged
            if (st.isBeingDragged() && st.clientDragSpeed > 0.25f) {
                float dm = Mth.clamp(st.clientDragSpeed * 0.18f, 0f, 0.32f);
                drawDragMotionEdge(guiGraphics, w, h, dm, timeSec);
            }

            // 5. Warm emerald rescue relief rim glow
            if (healGlow > 0.02f) {
                float gAlpha = Mth.clamp(healGlow * (0.18f + 0.08f * Mth.sin(timeSec * 3.5f)), 0f, 0.34f);
                drawFullscreenTintedTexture(guiGraphics, VIGNETTE_TEX, w, h, 0.22f, 0.88f, 0.62f, gAlpha);
            }

            // 6. Curved arching eyelids (exact V8 quadratic arch)
            if (eyelidOpen < 0.985f) {
                drawCurvedEyelids(guiGraphics, w, h, eyelidOpen);
            }

            // 7. Initial hit / floor-slam crimson flash
            if (impactFlash > 0.01f) {
                int flashCol = FastColor.ARGB32.colorFromFloat(Mth.clamp(impactFlash * 0.50f, 0f, 0.58f), 0.58f, 0.05f, 0.07f);
                guiGraphics.fill(0, 0, w, h, st.isHypothermia() ? (flashCol & 0xff000000) | 0x9bdcff : flashCol);
            }

            // 8. Final bleedout blackout
            if (blackout > 0.01f) {
                int bkCol = FastColor.ARGB32.colorFromFloat(Mth.clamp(blackout, 0f, 1f), 0.01f, 0.005f, 0.008f);
                guiGraphics.fill(0, 0, w, h, bkCol);
            }
        } else if (st.isRising()) {
            float s = st.getRiseProgress(partialTick);
            float healFade = (1.0f - s) * 0.26f;
            if (healFade > 0.01f) {
                drawFullscreenTintedTexture(guiGraphics, VIGNETTE_TEX, w, h, 0.24f, 0.88f, 0.62f, healFade);
            }
            float vigFade = Mth.lerp(s, 0.25f, 0.08f);
            drawFullscreenTintedTexture(guiGraphics, VIGNETTE_TEX, w, h, 1f, 1f, 1f, vigFade);
        } else if (st.isWeak()) {
            float fade = Mth.clamp((st.getWeaknessTicks() - partialTick) / 80.0f, 0f, 1f);
            drawFullscreenTintedTexture(guiGraphics, VIGNETTE_TEX, w, h, 1f, 1f, 1f, 0.14f * fade);
        } else if (st.isActorInRescueVisual()) {
            // Subtle warm emerald relief rim for Rescuer 1P (fades smoothly during lift_up too)
            float kneel = st.getActorRescueKneel(partialTick);
            float glow = 0f;
            if (st.isRescuingSomeone()) {
                Player target = st.getRescuingTargetUuid() != null && mc.level != null
                        ? mc.level.getPlayerByUUID(st.getRescuingTargetUuid()) : null;
                if (target != null) {
                    float pct = target.getData(ModAttachments.PLAYER_DOWNED).getRescueProgress(partialTick);
                    glow = (Mth.sin(pct * Mth.PI) * 0.65f + pct * 0.35f) * 0.16f;
                }
            } else if (st.isActorLiftingUp()) {
                glow = kneel * 0.14f;
            }
            if (glow > 0.008f) {
                drawFullscreenTintedTexture(guiGraphics, VIGNETTE_TEX, w, h, 0.22f, 0.86f, 0.60f, glow);
            }
        } else if (st.isActorInDragVisual()) {
            float crouch = st.getActorDragCrouch(partialTick);
            if (crouch > 0.02f) {
                drawFullscreenTintedTexture(guiGraphics, VIGNETTE_TEX, w, h, 1f, 1f, 1f, 0.15f * crouch);
            }
        }
    }

    /**
     * Layer 2 (above main HUD): bleedout bar, center circular rescue ring, dragger banner, and bystander [F]/[G] prompt.
     */
    public static void renderHud(GuiGraphics guiGraphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null || mc.level == null) {
            return;
        }
        LocalPlayer player = mc.player;
        PlayerDownedState st = player.getData(ModAttachments.PLAYER_DOWNED);
        Font font = mc.font;
        float partialTick = deltaTracker.getGameTimeDeltaPartialTick(true);
        int w = guiGraphics.guiWidth();
        int h = guiGraphics.guiHeight();

        // 1. Victim 1P Bottom Bleedout Bar
        if (st.isDowned()) {
            int barW = 160;
            int bx = (w - barW) / 2;
            int by = h - 54;

            Component statusTxt;
            if (st.isBeingRescued()) {
                int pct = Math.round(st.getRescueProgress(partialTick) * 100f);
                statusTxt = Component.translatable("hud.appletrain.downed.being_rescued", pct);
            } else if (st.isBeingDragged()) {
                statusTxt = Component.translatable(st.isHypothermia() && player.getData(ModAttachments.PLAYER_VARS).isWarming()
                        ? "hud.appletrain.downed.drag_warm" : "hud.appletrain.downed.being_dragged");
            } else {
                statusTxt = Component.translatable(st.isHypothermia()
                        ? "hud.appletrain.downed.hypothermia" : "hud.appletrain.downed.bleeding");
            }
            String timeStr = String.format(Locale.ROOT, "%.1fs", st.getBleedSecondsRemaining());

            guiGraphics.fill(bx - 6, by - 14, bx + barW + 6, by + 11, 0xAA0A0809);
            guiGraphics.drawString(font, statusTxt, bx, by - 11, 0xFFEFE2DB, true);
            guiGraphics.drawString(font, timeStr, bx + barW - font.width(timeStr), by - 11,
                    st.isHypothermia() ? 0xFFA5E6FF : 0xFFF09EA2, true);

            // Track + crimson/emerald fill bar
            guiGraphics.fill(bx, by + 2, bx + barW, by + 6, 0x38FFFFFF);
            if (st.isBeingRescued()) {
                int fill = Math.round(barW * st.getRescueProgress(partialTick));
                guiGraphics.fillGradient(bx, by + 2, bx + fill, by + 6, 0xFF39A87B, 0xFF66D4A5);
            } else {
                float frac = Mth.clamp(st.getBleedTicksRemaining() / (float) GameConstants.DOWNED_BLEEDOUT_TICKS, 0f, 1f);
                int fill = Math.round(barW * frac);
                guiGraphics.fillGradient(bx, by + 2, bx + fill, by + 6,
                        st.isHypothermia() ? 0xFF4288AB : 0xFF6D161C, st.isHypothermia() ? 0xFFB7E9FF : 0xFFBF3940);
            }
            return;
        }

        // 2. Victim Post-Revive Weakness Pill
        if (st.isWeak()) {
            var vars = player.getData(ModAttachments.PLAYER_VARS);
            boolean needsHeat = st.isHypothermia() && !vars.isWarming() && vars.getCold() >= ColdExposure.SEVERE;
            String key = needsHeat ? "hud.appletrain.downed.seek_heat"
                    : st.isHypothermia() && vars.isWarming() && vars.getCold() > 0
                    ? "hud.appletrain.downed.rewarming" : "hud.appletrain.downed.weakness";
            drawPillBanner(guiGraphics, font, Component.translatable(key), w / 2, h - 56,
                    needsHeat ? 0xFF243A51 : 0xFF1D4736, 0xFFE6FAF1);
            return;
        }

        // 3. Rescuer 1P Center Circular Progress Ring (V8 faithful!)
        if (st.isRescuingSomeone()) {
            Player target = st.getRescuingTargetUuid() != null ? mc.level.getPlayerByUUID(st.getRescuingTargetUuid()) : null;
            if (target != null) {
                PlayerDownedState ts = target.getData(ModAttachments.PLAYER_DOWNED);
                float pct = ts.getRescueProgress(partialTick);
                int pctInt = Math.round(pct * 100f);

                int cx = w / 2;
                int cy = h / 2;
                drawCircularRing(guiGraphics, cx, cy, 22f, 3.2f, 1.0f, 0x33FFFFFF);
                drawCircularRing(guiGraphics, cx, cy, 22f, 3.2f, pct, 0xFF66D4A5);

                Component label = Component.translatable(
                        ts.isRescueUsingMedkit() ? "hud.appletrain.rescue.medkit" : "hud.appletrain.rescue.normal",
                        pctInt
                );
                drawPillBanner(guiGraphics, font, label, cx, cy + 32, 0xBB0D1613, 0xFFE5FAF0);
            }
            return;
        }

        // 4. Rescuer Completion Pill
        if (DownedClientController.getRescueSuccessBannerTicks() > 0) {
            drawPillBanner(guiGraphics, font, Component.translatable("hud.appletrain.rescue.done"), w / 2, h - 56, 0xCC1D4736, 0xFFE6FAF1);
        }

        // 5. Dragger 1P Bottom Banner
        if (st.isDraggingSomeone()) {
            String dragKeyName = ClientStateCache.DRAG_KEY.getTranslatedKeyMessage().getString().toUpperCase(Locale.ROOT);
            String distStr = String.format(Locale.ROOT, "%.1f", st.getActorDragDistance());
            Component banner = Component.translatable(
                    st.isActorDragCollar() ? "hud.appletrain.drag.collar" : "hud.appletrain.drag.ankle",
                    distStr, dragKeyName
            );
            drawPillBanner(guiGraphics, font, banner, w / 2, h - 56, 0xB80E0C0C, 0xFFF2EAE2);
            return;
        }

        // 6. Bystander Proximity Prompt when looking near a downed player
        Player hovered = DownedClientController.getHoveredDownedTarget();
        if (hovered != null) {
            PlayerDownedState hs = hovered.getData(ModAttachments.PLAYER_DOWNED);
            var game = ClientStateCache.getGameState();
            if (game != null && game.privateCard() != null && game.privateCard().physician()) {
                var reason = hs.getDownReason();
                String cause = GameConstants.DeathReasons.KNIFE.equals(reason) ? "刀伤"
                        : GameConstants.DeathReasons.GUN.equals(reason) ? "枪伤"
                        : GameConstants.DeathReasons.POISON.equals(reason) ? "中毒"
                        : hs.isHypothermia() ? "严重失温"
                        : GameConstants.DeathReasons.BAT.equals(reason) ? "钝伤"
                        : GameConstants.DeathReasons.GRENADE.equals(reason) ? "爆炸伤" : "伤因不明";
                String care = hs.isBeingRescued() ? "已有旅客施救" : "需要急救";
                drawPillBanner(guiGraphics, font, Component.literal("医生检查 · " + cause + " · " + care),
                        w / 2, h / 2 - 35, 0xD1183335, 0xFFE6FAF1);
            }
            String reviveKeyName = ClientStateCache.REVIVE_KEY.getTranslatedKeyMessage().getString().toUpperCase(Locale.ROOT);
            String dragKeyName = ClientStateCache.DRAG_KEY.getTranslatedKeyMessage().getString().toUpperCase(Locale.ROOT);
            String remStr = String.format(Locale.ROOT, "%.1f", hs.getBleedSecondsRemaining());
            Component modeLabel = PlayerDownedState.hasMedkitInHands(player)
                    ? Component.translatable("hud.appletrain.prompt.downed_medkit")
                    : Component.translatable("hud.appletrain.prompt.downed_normal");

            Component prompt = Component.translatable("hud.appletrain.prompt.downed", remStr, reviveKeyName, modeLabel, dragKeyName);
            drawPillBanner(guiGraphics, font, prompt, w / 2, h / 2 + 24, 0xB00C0B0D, 0xFFF0E9E0);

            if (player.getMainHandItem().is(ModItems.BODY_BAG.get())) {
                drawPillBanner(guiGraphics, font, Component.translatable("hud.appletrain.prompt.body_bag"), w / 2, h / 2 + 42, 0xC03D1014, 0xFFFFD8DA);
            }
        }
    }

    private static void drawPillBanner(GuiGraphics g, Font font, Component text, int cx, int cy, int bgArgb, int textArgb) {
        int tw = font.width(text);
        int x0 = cx - tw / 2 - 6;
        int y0 = cy - 3;
        g.fill(x0, y0, cx + tw / 2 + 6, y0 + font.lineHeight + 5, bgArgb);
        g.drawString(font, text, cx - tw / 2, cy, textArgb, true);
    }

    private static void drawFullscreenTintedTexture(GuiGraphics g, ResourceLocation tex, int w, int h,
                                                    float r, float gr, float b, float a) {
        if (a <= 0.004f) {
            return;
        }
        g.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, tex);
        RenderSystem.setShaderColor(r, gr, b, a);

        Matrix4f mat = g.pose().last().pose();
        BufferBuilder buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        buf.addVertex(mat, 0, h, 0).setUv(0f, 1f);
        buf.addVertex(mat, w, h, 0).setUv(1f, 1f);
        buf.addVertex(mat, w, 0, 0).setUv(1f, 0f);
        buf.addVertex(mat, 0, 0, 0).setUv(0f, 0f);
        BufferUploader.drawWithShader(buf.buildOrThrow());
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    /**
     * Draws V8's smooth curved upper & lower eyelids with quadratic arch:
     * arch = 0.085 * (1 - xC^2), soft feathered edge.
     */
    private static void drawCurvedEyelids(GuiGraphics g, int w, int h, float eyelidOpen) {
        g.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        Matrix4f mat = g.pose().last().pose();
        int cols = 32;
        float halfGap = Math.max(0f, eyelidOpen * 0.56f - 0.01f);
        float feather = Mth.lerp(eyelidOpen, 0.055f, 0.14f);

        BufferBuilder buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < cols; i++) {
            float u0 = (float) i / cols;
            float u1 = (float) (i + 1) / cols;
            float x0 = u0 * w;
            float x1 = u1 * w;

            float xC0 = (u0 - 0.5f) * 2.0f;
            float xC1 = (u1 - 0.5f) * 2.0f;
            float arch0 = 0.085f * (1f - xC0 * xC0) * eyelidOpen;
            float arch1 = 0.085f * (1f - xC1 * xC1) * eyelidOpen;

            // Upper eyelid solid + soft inner rim
            float topSolid0 = Mth.clamp(0.5f - (halfGap + arch0 + feather * 0.45f), 0f, 0.52f) * h;
            float topSolid1 = Mth.clamp(0.5f - (halfGap + arch1 + feather * 0.45f), 0f, 0.52f) * h;
            float topSoft0  = Mth.clamp(0.5f - (halfGap + arch0 - feather * 0.55f), 0f, 0.52f) * h;
            float topSoft1  = Mth.clamp(0.5f - (halfGap + arch1 - feather * 0.55f), 0f, 0.52f) * h;

            // Solid top
            buf.addVertex(mat, x0, topSolid0, 0).setColor(0.014f, 0.008f, 0.010f, 0.99f);
            buf.addVertex(mat, x1, topSolid1, 0).setColor(0.014f, 0.008f, 0.010f, 0.99f);
            buf.addVertex(mat, x1, 0, 0).setColor(0.014f, 0.008f, 0.010f, 0.99f);
            buf.addVertex(mat, x0, 0, 0).setColor(0.014f, 0.008f, 0.010f, 0.99f);
            // Feathered top edge
            buf.addVertex(mat, x0, topSoft0, 0).setColor(0.014f, 0.008f, 0.010f, 0.0f);
            buf.addVertex(mat, x1, topSoft1, 0).setColor(0.014f, 0.008f, 0.010f, 0.0f);
            buf.addVertex(mat, x1, topSolid1, 0).setColor(0.014f, 0.008f, 0.010f, 0.99f);
            buf.addVertex(mat, x0, topSolid0, 0).setColor(0.014f, 0.008f, 0.010f, 0.99f);

            // Lower eyelid solid + soft inner rim
            float botSolid0 = Mth.clamp(0.5f + (halfGap + arch0 + feather * 0.45f), 0.48f, 1.0f) * h;
            float botSolid1 = Mth.clamp(0.5f + (halfGap + arch1 + feather * 0.45f), 0.48f, 1.0f) * h;
            float botSoft0  = Mth.clamp(0.5f + (halfGap + arch0 - feather * 0.55f), 0.48f, 1.0f) * h;
            float botSoft1  = Mth.clamp(0.5f + (halfGap + arch1 - feather * 0.55f), 0.48f, 1.0f) * h;

            // Solid bottom
            buf.addVertex(mat, x0, h, 0).setColor(0.014f, 0.008f, 0.010f, 0.99f);
            buf.addVertex(mat, x1, h, 0).setColor(0.014f, 0.008f, 0.010f, 0.99f);
            buf.addVertex(mat, x1, botSolid1, 0).setColor(0.014f, 0.008f, 0.010f, 0.99f);
            buf.addVertex(mat, x0, botSolid0, 0).setColor(0.014f, 0.008f, 0.010f, 0.99f);
            // Feathered bottom edge
            buf.addVertex(mat, x0, botSolid0, 0).setColor(0.014f, 0.008f, 0.010f, 0.99f);
            buf.addVertex(mat, x1, botSolid1, 0).setColor(0.014f, 0.008f, 0.010f, 0.99f);
            buf.addVertex(mat, x1, botSoft1, 0).setColor(0.014f, 0.008f, 0.010f, 0.0f);
            buf.addVertex(mat, x0, botSoft0, 0).setColor(0.014f, 0.008f, 0.010f, 0.0f);
        }
        BufferUploader.drawWithShader(buf.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private static void drawDragMotionEdge(GuiGraphics g, int w, int h, float strength, float timeSec) {
        g.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        Matrix4f mat = g.pose().last().pose();
        BufferBuilder buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        int rays = 16;
        for (int i = 0; i < rays; i++) {
            float ang = (i / (float) rays) * Mth.TWO_PI + Mth.sin(timeSec * 6f + i) * 0.04f;
            float rIn = Math.min(w, h) * (0.34f + 0.04f * Mth.sin(timeSec * 12f + i * 2.1f));
            float rOut = (float) (Math.hypot(w, h) * 0.58);
            float da = 0.045f;
            float a = strength * (0.45f + 0.55f * Math.abs(Mth.sin(timeSec * 9f + i * 1.7f)));

            float x0 = cx + Mth.cos(ang - da) * rIn, y0 = cy + Mth.sin(ang - da) * rIn;
            float x1 = cx + Mth.cos(ang + da) * rIn, y1 = cy + Mth.sin(ang + da) * rIn;
            float x2 = cx + Mth.cos(ang + da * 1.4f) * rOut, y2 = cy + Mth.sin(ang + da * 1.4f) * rOut;
            float x3 = cx + Mth.cos(ang - da * 1.4f) * rOut, y3 = cy + Mth.sin(ang - da * 1.4f) * rOut;

            buf.addVertex(mat, x0, y0, 0).setColor(0.18f, 0.08f, 0.08f, 0f);
            buf.addVertex(mat, x1, y1, 0).setColor(0.18f, 0.08f, 0.08f, 0f);
            buf.addVertex(mat, x2, y2, 0).setColor(0.18f, 0.08f, 0.08f, a);
            buf.addVertex(mat, x3, y3, 0).setColor(0.18f, 0.08f, 0.08f, a);
        }
        BufferUploader.drawWithShader(buf.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private static void drawCircularRing(GuiGraphics g, float cx, float cy, float radius, float thickness, float fraction, int argb) {
        if (fraction <= 0.005f) {
            return;
        }
        int totalSegs = 48;
        int segs = Math.max(1, Math.round(totalSegs * Mth.clamp(fraction, 0f, 1f)));
        float a = ((argb >>> 24) & 0xFF) / 255f;
        float r = ((argb >>> 16) & 0xFF) / 255f;
        float gr = ((argb >>> 8) & 0xFF) / 255f;
        float b = (argb & 0xFF) / 255f;

        g.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        Matrix4f mat = g.pose().last().pose();
        BufferBuilder buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        float rIn = radius - thickness * 0.5f;
        float rOut = radius + thickness * 0.5f;

        for (int i = 0; i < segs; i++) {
            float a0 = -Mth.HALF_PI + (i / (float) totalSegs) * Mth.TWO_PI;
            float a1 = -Mth.HALF_PI + ((i + 1) / (float) totalSegs) * Mth.TWO_PI;
            float c0 = Mth.cos(a0), s0 = Mth.sin(a0);
            float c1 = Mth.cos(a1), s1 = Mth.sin(a1);

            buf.addVertex(mat, cx + c0 * rIn, cy + s0 * rIn, 0).setColor(r, gr, b, a);
            buf.addVertex(mat, cx + c0 * rOut, cy + s0 * rOut, 0).setColor(r, gr, b, a);
            buf.addVertex(mat, cx + c1 * rOut, cy + s1 * rOut, 0).setColor(r, gr, b, a);
            buf.addVertex(mat, cx + c1 * rIn, cy + s1 * rIn, 0).setColor(r, gr, b, a);
        }
        BufferUploader.drawWithShader(buf.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private static float smoothstep(float e0, float e1, float x) {
        float t = Mth.clamp((x - e0) / (e1 - e0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }
}
