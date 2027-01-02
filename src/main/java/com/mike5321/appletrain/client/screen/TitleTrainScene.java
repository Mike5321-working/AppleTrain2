package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.AppleTrainMod;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.joml.Matrix4f;

import java.io.IOException;

/** Side-on tracking shot. All coordinates and distances are in the 960 x 540 artwork space. */
public final class TitleTrainScene {
    private static final ResourceLocation NIGHT = AppleTrainMod.id("textures/gui/title/night.png");
    private static final double LOG_CLOSE_ZOOM = Math.log(2.46);
    private static final double DRIVER_RADIUS = 12;
    private static final double SPEED = Math.TAU * DRIVER_RADIUS / 3; // one driving wheel revolution every 3s
    private static final double LEG = 24; // seconds between the centers of two tunnels
    private static final double PASS = 8; // near rock face takes 8s to clear the camera
    // Leave the last stonework outside the frame even with panorama speed set to zero.
    private static final double OPEN_TRACK = PASS + .3;
    private static final double ROCK_SPEED = (960 + 512) / PASS;
    private static final double EXHAUST_INTERVAL = Math.TAU * DRIVER_RADIUS / SPEED / 4;
    private static ShaderInstance shader;
    private long previous = -1;
    private double seconds;

    public static void registerShader(RegisterShadersEvent event) {
        shader = null;
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(), AppleTrainMod.id("title_train"),
                    DefaultVertexFormat.POSITION_TEX_COLOR), loaded -> shader = loaded);
        } catch (IOException e) {
            AppleTrainMod.LOGGER.warn("Using default alpha cutout for the title scene", e);
        }
    }

    void render(GuiGraphics g, int left, int top, int width, int height, double speed, float approach, float close,
                float departure, float portal) {
        long now = Util.getMillis();
        // A return from another screen must not fast-forward the shot.
        if (previous >= 0) seconds += Math.clamp(now - previous, 0, 150) * speed / 1000;
        previous = now;

        g.flush();
        // A tall window has extra sky above the original frame when we push in.
        g.enableScissor(left, 0, left + width, top + height);
        g.pose().pushPose();
        try {
            // Pull back from the headlamp. Decelerate into the same tracking shot the menu uses.
            float camera = approach * approach * (3 - 2 * approach);
            // Frame the driver wheels and cab on the right. The title and the server list
            // stay in screen space and never inherit the lens transform.
            float arrival = .22f * camera;
            // Interpolate magnification in log space. Lead the zoom with a shallow arc
            // toward the cab, meeting the original framing exactly at both ends.
            float push = (float) Math.expm1(LOG_CLOSE_ZOOM * close);
            float arc = close * (1 - close);
            // As the list clears, let the locomotive move into the space it occupied.
            float lens = 1 + .04f * departure;
            float zoom = (1 + arrival + push) * lens;
            float panX = (.60f * arrival + .535f * push - .075f * arc) * lens + .154f * departure;
            float panY = (.68f * arrival + .835f * push + .045f * arc) * lens + .007f * departure;
            g.pose().translate(left - width * panX, top - height * panY, 0);
            g.pose().scale(width * zoom / 960f, height * zoom / 540f, 1);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShader(() -> shader != null ? shader : GameRenderer.getPositionTexColorShader());
            RenderSystem.setShaderTexture(0, NIGHT);
            BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            // Sweep the existing portal across the visible crop, including the arch's far lip.
            double entrance = portal > 0 ? 960 * panX / zoom - 32 + (960 / zoom + 232) * portal : Double.NEGATIVE_INFINITY;
            new Layers(buffer, g.pose().last().pose()).draw(seconds, camera, close, entrance);
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        } finally {
            RenderSystem.disableBlend();
            g.pose().popPose();
            g.disableScissor();
        }
    }

    /** Back to front, in one draw call. The UI stays outside the scene transform. */
    private record Layers(BufferBuilder buffer, Matrix4f pose) {
        void draw(double time, float camera, float close, double entrance) {
            // Start halfway out of the tunnel, easing into normal speed on the trestle.
            // Use one travel distance for the portal, rods, rail, and steam emission.
            double cycle = time % (2 * LEG);
            double route = (cycle + OPEN_TRACK - (OPEN_TRACK - PASS / 2) * camera) % (2 * LEG);
            boolean lake = route >= LEG;
            double leg = route % LEG;
            boolean entering = leg > LEG / 2;
            double fromTunnel = entering ? leg - LEG : leg;
            double extent = (PASS - Math.abs(fromTunnel)) * ROCK_SPEED;

            // A rightward camera move shifts nearer planes farther left. Rail and wheels share depth.
            double offset = (56 * Math.exp(-leg / 9) - 19) * (1 - close) + 54 * camera;
            double tracking = SPEED * leg + offset - 37;
            int u = lake ? 1024 : 0;
            sprite(u, 0, 960, 540, 0, 0);
            strip(u, 544, lake ? 320 : 190, 960, tracking * (lake ? .09 : .14) + 5 * camera);
            strip(u, lake ? 870 : 942, 120, lake ? 960 : 1020, tracking);

            // The lamp and windows cut through the dark before the valley comes into view.
            if (camera > 0) {
                quad(2, 1480, 1, 1, 0, 0, 960, 540, 0, camera);
            }

            // In the close shot the camera travels inside the tunnel with the train.
            // Black out the landscape across the route cut, keeping the headlamp in view.
            double darkness = close * smooth((extent - 260) / 620);
            if (darkness > 0) {
                quad(2, 1480, 1, 1, 0, 0, 960, 540, 0, darkness);
                quad(1024, 1476, 736, 270, 112 + fromTunnel * ROCK_SPEED, 270, 736, 270, 0, darkness);
            }
            if (extent > -32) {
                quad(entering ? 524 : 620, 1476, entering ? 96 : -96, 136,
                        entering ? extent - 64 : 928 - extent, 300, 96, 136, 0, 1 - close);
            }
            if (entrance > -32) {
                quad(524, 1476, 96, 136, entrance - 64, 300, 96, 136, 0, 1);
            }
            exhaust(leg, offset, 1 - darkness);
            sprite(486, 1066, 468, 80, 530 + offset, 346);
            wheels(SPEED * leg, offset);
            windows(cycle, offset);
            sprite(486, 1192, 320, 120, 265 + offset, 321);
            quad(650, 1340, 360, 65, 420 + 34 * Math.sin(cycle * Math.TAU / (2 * LEG)), 410, 470, 67, 0, .15);
            strip(u, lake ? 1000 : 738, 200, 960, tracking * 1.63 + 40 * camera);
            if (extent > 0 && close < 1) tunnel(entering, extent, fromTunnel, 1 - close);
            if (entrance > 0) tunnel(true, entrance, entrance / ROCK_SPEED - PASS, 1);
            quad(0, 1066, 480, 270, 0, 0, 960, 540, 0, 1);
        }

        private void tunnel(boolean entering, double extent, double fromTunnel, double opacity) {
            // Mirror only the facing stonework. Share the exact float seam with the rock fill.
            double portalX = entering ? extent - 512 : 960 - extent;
            if (extent > 512) {
                double fillX = entering ? 0 : (float) (portalX + 512);
                double fillW = entering ? (float) portalX : 960 - fillX;
                if (fillW > 0) quad(2, 1480, 1, 1, fillX, 0, fillW, 540, 0, opacity);
            }
            quad(entering ? 0 : 512, 1476, entering ? 512 : -512, 540,
                    portalX, 0, 512, 540, 0, opacity);
            // The moving pool of light crosses the cut without reversing or resetting.
            double lamp = 112 + fromTunnel * ROCK_SPEED;
            if (lamp > -736) quad(1024, 1476, 736, 270, lamp, 270, 736, 270, 0, opacity);
        }

        // Split the repeating strip at the wrap point. The atlas has a one-pixel gutter on both ends.
        private void strip(int u, int v, int height, int period, double scroll) {
            double seam = scroll % period;
            double end = Math.min(seam, 960);
            if (end > 0) sprite(u + 2 + period - seam, v, end, height, 0, 540 - height);
            if (end < 960) sprite(u + 2, v, 960 - end, height, end, 540 - height);
        }

        private void wheels(double distance, double offset) {
            double crank = -distance / DRIVER_RADIUS;
            double smallAngle = -distance / 6;
            for (int i = 0; i < 3; i++) {
                driverWheel(580 + offset + 24 * i, crank);
            }
            smallWheel(553 + offset, smallAngle);
            smallWheel(565 + offset, smallAngle);
            smallWheel(647 + offset, smallAngle);
            for (int i = 0; i < 2; i++) {
                double tender = offset + 671 + i * 35;
                smallWheel(tender, smallAngle);
                smallWheel(tender + 12, smallAngle);
                for (int car = 0; car < 2; car++) {
                    double bogie = offset + 746 + car * 178 + i * 122;
                    if (bogie > 966) break;
                    smallWheel(bogie, smallAngle);
                    smallWheel(bogie + 17, smallAngle);
                }
            }
            // Steam cylinder, slidebars, running-board lip and bogie sideframes sit in front of the wheels.
            sprite(1024, 1224, 468, 32, 530 + offset, 394);
            // Coupled pins share the same phase; the main rod drives a horizontal crosshead & piston rod.
            double pinX = offset + 580 + 5.5 * Math.cos(crank);
            double pinY = 411 + 5.5 * Math.sin(crank);
            quad(816, 1232, 56, 6, pinX - 4, pinY - 3, 56, 6, 0, 1);
            double midPinX = pinX + 24;
            double cylY = 410;
            double dy = pinY - cylY;
            double dx = Math.sqrt(33 * 33 - dy * dy);
            double crossX = midPinX - dx;
            double pistonStart = 564 + offset;
            double pistonW = Math.max(2, crossX - pistonStart);
            quad(860, 1246, Math.min(20, pistonW), 4, pistonStart, cylY - 2, pistonW, 4, 0, 1);
            quad(886, 1246, 8, 6, crossX - 4, cylY - 3, 8, 6, 0, 1);
            quad(816, 1246, 36, 6, (crossX + midPinX) / 2 - 18, (cylY + pinY) / 2 - 3,
                    36, 6, Math.atan2(dy, dx), 1);
        }

        private void driverWheel(double x, double angle) {
            quad(816, 1196, 26, 26, x - 13, 411 - 13, 26, 26, angle, 1);
        }

        private void smallWheel(double x, double angle) {
            quad(852, 1196, 14, 14, x - 7, 417 - 7, 14, 14, angle, 1);
        }

        private void windows(double cycle, double offset) {
            // Separate compartments, never the cab or headlamp. Fade the glass and its spill together.
            for (int i = 0; i < 17; i++) {
                int panel = i % 11 * 15 + i / 11 * 178;
                double light = switch (i) {
                    case 4, 5 -> 1 - blackout(cycle, 3.2, 6.7);
                    case 8 -> 1 - blackout(cycle, 7.6, 9.9);
                    case 1, 2 -> 1 - blackout(cycle, 24.3, 28.1);
                    case 10 -> 1 - blackout(cycle, 31.2, 34.6);
                    default -> 1;
                };
                double x = 736 + offset + panel;
                if (x >= 960) break;
                quad(486 + panel, 1150, 15, 38, x, 366, 15, 38, 0, light);
            }
        }

        private static double blackout(double t, double start, double end) {
            return smooth((t - start) / .24) * smooth((end - t) / .48);
        }

        private static double smooth(double t) {
            t = Math.clamp(t, 0, 1);
            return t * t * (3 - 2 * t);
        }

        private void exhaust(double leg, double offset, double visibility) {
            // Four exhaust beats per driving-wheel revolution. Several overlapping wisps per beat
            // rise quickly at the stack, then spread and drift back in the slipstream.
            double step = EXHAUST_INTERVAL / 4;
            long newest = (long) (leg / step);
            for (long i = newest - 76; i <= newest; i++) {
                double age = leg - i * step;
                // Steam emitted inside the bore cannot already be floating over the next valley.
                double emitted = leg - age;
                double clearance = 1024 - ROCK_SPEED * (PASS - emitted) - (565 + offset);
                if (clearance < 0) continue;
                double rise = 1 - Math.exp(-age / 3.3);
                double pulse = Math.cos(i * Math.PI / 2);
                double radius = 9 + 33 * rise + 1.25 * age + pulse * 2.6;
                double x = offset + 565 + (SPEED + 6) * (age - .52 * (1 - Math.exp(-age / .52)));
                double y = 352 - 66 * rise - age * 1.6 + rise * (6 * Math.sin(i * .32) + 3 * Math.sin(i * .95 + age));
                double opacity = smooth(clearance / 28) * smooth(age / .32) * smooth((19 - age) / 13) * (.65 + .1 * pulse) / (1 + age * .21);
                quad((int) (i & 3) * 128, 1340, 128, 128, x - radius, y - radius,
                        radius * 2, radius * 2, .27 * Math.sin(i * 2.7 + age * .55), opacity * visibility);
            }
            // A little condensate at the front cylinder on alternate beats.
            for (long i = newest / 8 - 1; i <= newest / 8; i++) {
                double age = leg - i * step * 8;
                double alpha = .33 * smooth(age / .18) * smooth((2.8 - age) / 2.6);
                quad(512, 1340, 128, 128, offset + 548 + 10 * age, 405 - 11 * age,
                        13 + 22 * age, 10 + 12 * age, 0, alpha);
            }
        }

        private void sprite(double u, double v, double w, double h, double x, double y) {
            quad(u, v, w, h, x, y, w, h, 0, 1);
        }

        private void quad(double u, double v, double sw, double sh, double x, double y,
                          double w, double h, double angle, double opacity) {
            if (opacity < .002 || x >= 960) return;
            double c = Math.cos(angle), s = Math.sin(angle);
            double ax = w * c, ay = w * s, bx = -h * s, by = h * c;
            x += (w - ax - bx) / 2;
            y += (h - ay - by) / 2;
            int color = 0xffffff | (int) Math.round(255 * opacity) << 24;
            vertex(x, y, u, v, color);
            vertex(x + bx, y + by, u, v + sh, color);
            vertex(x + ax + bx, y + ay + by, u + sw, v + sh, color);
            vertex(x + ax, y + ay, u + sw, v, color);
        }

        private void vertex(double x, double y, double u, double v, int color) {
            buffer.addVertex(pose, (float) x, (float) y, 0).setUv((float) (u / 2048), (float) (v / 2048)).setColor(color);
        }
    }
}
