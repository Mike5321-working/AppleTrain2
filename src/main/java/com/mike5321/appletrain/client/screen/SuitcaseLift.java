package com.mike5321.appletrain.client.screen;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** The last part of boarding, timed in milliseconds against the game's existing 2 s fade. */
final class SuitcaseLift {
    static final ResourceLocation DESK = Carriage.texture("vacant");
    private static final ResourceLocation CASE = Carriage.texture("carry");

    static final int GRIP = 490;
    static final int SLIDE = 705;
    static final int LIFTOFF = 1150;
    private final float grip, slide, lift, approach, follow;
    final float black;

    SuitcaseLift(float ms) {
        // Start lifting as the slide slows, keeping the grip in continuous motion.
        grip = ease(ms, GRIP, SLIDE);
        slide = ease(ms, SLIDE, LIFTOFF + 65);
        lift = ease(ms, LIFTOFF, LIFTOFF + 470);
        float travel = Mth.clamp((ms - LIFTOFF) / 740, 0, 1);
        approach = travel * travel * (2 - travel);
        // The camera follows the weight once, then settles without oscillating.
        float dt = ms - LIFTOFF;
        follow = ease(dt, 25, 130) - ease(dt, 130, 340);
        black = ease(ms, 1690, 1880);
    }

    private static float ease(float ms, float from, float to) {
        float t = Mth.clamp((ms - from) / (to - from), 0, 1);
        return t * t * (3 - 2 * t);
    }

    void camera(PoseStack pose) {
        float zoom = 1 + .018f * grip + .045f * slide + .022f * lift;
        pose.translate(-7 * slide + 10 * lift + 3 * follow, -5 * slide + 8 * lift + 10 * follow, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(.38f * slide - .65f * follow - .85f * lift));
        pose.scale(zoom, zoom, 1);
    }

    void draw(GuiGraphics g) {
        // Handle first (0..4), then turn the case about its rear feet (5..35).
        float tilt = .54f * lift + .19f * approach;
        int cell = Math.round(4 * grip + 31 * tilt);
        float x = 687.5f - 64 * slide - 100 * lift - 42 * approach;
        float y = 285.8f + 54 * slide - 111 * lift + 15 * approach;
        float scale = 1 + .045f * slide + .34f * lift + 1.65f * approach;
        float roll = -3 * slide - 5 * lift + 3 * approach;

        var pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 5);
        pose.mulPose(Axis.ZP.rotationDegrees(roll));
        pose.scale(scale, scale, 1);
        // Keep the night tint at rest and let the brass catch light as it turns.
        float light = .61f + .26f * lift;
        g.flush();
        RenderSystem.setShaderColor(light, light + .04f, light + .12f, 1);
        Carriage.frame(g, CASE, -176, -120, 352, 240, 6, 6, cell);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        pose.popPose();
    }

    void shadow(GuiGraphics g) {
        Carriage.caseShadow(g, 684 - 64 * slide - 46 * lift, 305 + 54 * slide, lift);
    }
}
