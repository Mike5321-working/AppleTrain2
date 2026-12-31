package com.mike5321.appletrain.client.trunk;

import com.mike5321.appletrain.block.RoomTrunkBlock;
import com.mike5321.appletrain.network.TrunkAction;
import com.mike5321.appletrain.network.TrunkAction.Kind;
import com.mike5321.appletrain.network.TrunkView;
import com.mike5321.appletrain.network.TrunkView.Event;
import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.state.world.TrunkPiece;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;

import static com.mike5321.appletrain.client.trunk.TrunkScene.*;

/** Transparent input surface. The camera stays in the current world, looking at the actual block. */
public final class TrunkScreen extends Screen {
    private final long session;
    private final TrunkScene scene;
    private final BlockPos pos;
    private final float facing;
    private final long opened = Util.getMillis();
    private long closing;
    private float closeFrom;
    private double fov;
    private int held = -1, lastClick = -1;
    private long clickedAt, movedAt, noticeUntil;
    private double offsetX, offsetZ, startX;
    private int initialAngle;
    private boolean outside;
    private TrunkPiece.Position target;
    private Component notice;
    private int ticks;

    private TrunkScreen(TrunkView view, TrunkScene scene, float facing) {
        super(Component.translatable("block.appletrain.room_trunk"));
        this.scene = scene;
        this.facing = facing;
        pos = view.pos();
        session = view.session();
    }

    public static void clear() { TrunkScene.clear(); }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(TrunkScreen::computeFov);
        NeoForge.EVENT_BUS.addListener((RenderHandEvent e) -> { if (active()) e.setCanceled(true); });
        NeoForge.EVENT_BUS.addListener((RenderHighlightEvent.Block e) -> { if (active()) e.setCanceled(true); });
        NeoForge.EVENT_BUS.addListener((RenderGuiEvent.Pre e) -> { if (active()) e.setCanceled(true); });
        NeoForge.EVENT_BUS.addListener((RenderPlayerEvent.Pre e) -> {
            if (Minecraft.getInstance().screen instanceof TrunkScreen screen && screen.progress() > .45f
                    && e.getEntity().getBoundingBox().inflate(.12).contains(screen.pos.getCenter())) e.setCanceled(true);
        });
    }

    private static boolean active() { return Minecraft.getInstance().screen instanceof TrunkScreen; }

    public static void receive(TrunkView view) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || view.props().size() != TrunkPiece.ALL.size()) return;
        TrunkScreen current = mc.screen instanceof TrunkScreen trunk ? trunk : null;
        if (view.event() == Event.CLOSE) {
            if (current != null && current.session == view.session()) current.close(false);
            return;
        }
        if (view.event() == Event.OPEN) {
            var state = mc.level.getBlockState(view.pos());
            if (!state.is(ModBlocks.ROOM_TRUNK.get())) {
                PacketDistributor.sendToServer(new TrunkAction(view.session(), Kind.CLOSE, -1, 0, 0, 0));
                return;
            }
            mc.setScreen(new TrunkScreen(view, TrunkScene.update(view), state.getValue(RoomTrunkBlock.FACING).toYRot()));
            return;
        }
        if (view.session() != 0 && (current == null || current.session != view.session())) return;
        TrunkScene.update(view);
        if (current != null && current.pos.equals(view.pos())) {
            switch (view.event()) {
                case FULL, MISSING, BUSY -> {
                    current.held = -1;
                    current.notice = Component.translatable("appletrain.trunk." + view.event().name().toLowerCase(Locale.ROOT));
                    current.noticeUntil = Util.getMillis() + 1500;
                }
                case TAKE, RETURN -> {
                    current.notice = describe(view);
                    current.noticeUntil = Util.getMillis() + 1200;
                }
                default -> {}
            }
        } else if (current == null && (view.event() == Event.GRAB || view.event() == Event.TAKE || view.event() == Event.RETURN)) {
            mc.player.displayClientMessage(describe(view), true);
        }
    }

    private static Component describe(TrunkView view) {
        return Component.translatable("appletrain.trunk." + view.event().name().toLowerCase(Locale.ROOT),
                view.actor(), Component.translatable(TrunkPiece.ALL.get(view.piece()).label()));
    }

    private float progress() {
        return closing == 0 ? ease((Util.getMillis() - opened) / 1030f)
                : closeFrom * (1 - ease((Util.getMillis() - closing) / 680f));
    }

    public void focus(Camera camera) {
        float t = progress();
        Vec3 end = Vec3.atBottomCenterOf(pos).add(new Vec3(0, 3.5, 1.29).scale(SCALE).yRot(-facing * Mth.DEG_TO_RAD));
        camera.setPosition(camera.getPosition().lerp(end, t).add(0, .072 * Math.sin(t * Math.PI), 0));
        camera.setRotation(Mth.rotLerp(t, camera.getYRot(), facing + 180), Mth.lerp(t, camera.getXRot(), 66.71f));
    }

    private static void computeFov(ViewportEvent.ComputeFov event) {
        if (!event.usedConfiguredFov() || !(Minecraft.getInstance().screen instanceof TrunkScreen screen)) return;
        var window = Minecraft.getInstance().getWindow();
        double aspect = (double)window.getWidth() / window.getHeight();
        double end = Math.toDegrees(2 * Math.atan(Math.tan(Math.toRadians(12.85)) * Math.max(1, 16 / (9 * aspect))));
        screen.fov = Mth.lerp(screen.progress(), event.getFOV(), end);
        event.setFOV(screen.fov);
    }

    private record Ray(Vector3f eye, Vector3f direction) {
        Vector3f floor() {
            return new Vector3f(eye).fma((FLOOR - eye.y) / direction.y, direction).mul(600).add(560, 0, 290);
        }
    }

    private Ray ray(double mx, double my) {
        Camera camera = minecraft.gameRenderer.getMainCamera();
        double k = Math.tan(Math.toRadians(fov / 2));
        Vec3 direction = new Vec3(camera.getLookVector())
                .add(new Vec3(camera.getLeftVector()).scale((width - 2 * mx) * k / height))
                .add(new Vec3(camera.getUpVector()).scale((height - 2 * my) * k / height));
        float rotation = facing * Mth.DEG_TO_RAD;
        return new Ray(camera.getPosition().subtract(Vec3.atBottomCenterOf(pos)).yRot(rotation).scale(1 / SCALE).toVector3f(),
                direction.yRot(rotation).toVector3f());
    }

    private int pick(double mx, double my) {
        Ray ray = ray(mx, my);
        float best = Float.POSITIVE_INFINITY;
        int hit = -1;
        for (Motion prop : scene.props) {
            if (prop.target.gone() || !prop.sample()) continue;
            var inverse = prop.matrix().invertAffine();
            float distance = RoomTrunkRenderer.piece(prop.index).intersect(
                    inverse.transformPosition(ray.eye, new Vector3f()), inverse.transformDirection(ray.direction, new Vector3f()));
            if (distance < best) {
                hit = prop.index;
                best = distance;
            }
        }
        return hit;
    }

    private void send(Kind kind, int i) {
        if (minecraft.getConnection() == null) return;
        var p = target == null ? new TrunkPiece.Position(0, 0, 0) : target;
        PacketDistributor.sendToServer(new TrunkAction(session, kind, i, p.x(), p.z(), p.angle()));
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 1) { onClose(); return true; }
        if (button != 0 || closing != 0 || held >= 0 || progress() < .995) return false;
        int i = pick(mx, my);
        if (i < 0) return false;
        var prop = scene.props[i].target;
        if (!prop.hand().isEmpty() && !prop.hand().equals(me())) return false;
        long now = Util.getMillis();
        send(Kind.GRAB, i);
        if (lastClick == i && now - clickedAt < 340) {
            send(Kind.TAKE, i);
            lastClick = -1;
            return true;
        }
        held = lastClick = i;
        clickedAt = now;
        Vector3f cursor = ray(mx, my).floor();
        offsetX = prop.x() - cursor.x;
        offsetZ = prop.z() - cursor.z;
        startX = cursor.x;
        initialAngle = prop.angle();
        target = new TrunkPiece.Position(prop.x(), prop.z(), initialAngle);
        outside = false;
        return true;
    }

    private void drag(double mx, double my) {
        var cursor = ray(mx, my).floor();
        outside = cursor.x < 0 || cursor.x > 1120 || cursor.z < 0 || cursor.z > 580;
        int angle = initialAngle + Mth.clamp((int)((cursor.x - startX) * .7), -280, 280);
        target = TrunkPiece.ALL.get(held).fit((int)(cursor.x + offsetX), (int)(cursor.z + offsetZ), angle);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (held < 0 || closing != 0 || button != 0) return false;
        drag(mx, my);
        if (Util.getMillis() - movedAt >= 50) {
            movedAt = Util.getMillis();
            send(Kind.MOVE, held);
        }
        lastClick = -1;
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (held < 0 || button != 0 || closing != 0) return false;
        drag(mx, my);
        send(outside ? Kind.TAKE : lastClick >= 0 ? Kind.CANCEL : Kind.RELEASE, held);
        held = -1;
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_R && held < 0 && closing == 0 && progress() > .99) {
            send(Kind.RETURN, -1);
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { close(true); }

    private void close(boolean notify) {
        if (closing != 0) return;
        if (notify) send(Kind.CLOSE, -1);
        closeFrom = progress();
        closing = Util.getMillis();
        held = -1;
    }

    @Override public void removed() { close(true); }

    @Override
    public void tick() {
        if (closing != 0) {
            if (progress() == 0) minecraft.setScreen(null);
        } else if (minecraft.level == null || !minecraft.level.getBlockState(pos).is(ModBlocks.ROOM_TRUNK.get())) {
            minecraft.setScreen(null);
        } else if (++ticks % 35 == 0) send(Kind.PING, -1);
    }

    // Project the cuff into screen space so raised sleeves cannot cover a roommate's name.
    private void drawName(GuiGraphics gui, Motion prop) {
        if (prop.reach < .68f || prop.sleeve() == 0 || prop.actor.isEmpty()) return;
        Camera camera = minecraft.gameRenderer.getMainCamera();
        double away = .36 + (1 - prop.reach) * 1.78;
        Vec3 point = new Vec3((prop.x - 560) / 600 + Mth.sin(prop.yaw) * away,
                FLOOR + .33 + (prop.y + TrunkPiece.ALL.get(prop.index).height * .82) / 600,
                (prop.z - 290) / 600 + Mth.cos(prop.yaw) * away);
        Vec3 relative = point.scale(SCALE).yRot(-facing * Mth.DEG_TO_RAD)
                .add(Vec3.atBottomCenterOf(pos)).subtract(camera.getPosition());
        double distance = relative.dot(new Vec3(camera.getLookVector()));
        if (distance <= .02) return;
        double pixels = height / (2 * distance * Math.tan(Math.toRadians(fov / 2)));
        int x = (int)(width * .5 - pixels * relative.dot(new Vec3(camera.getLeftVector())));
        int y = (int)(height * .5 - pixels * relative.dot(new Vec3(camera.getUpVector())));
        int half = font.width(prop.actor) / 2 + 5;
        gui.fill(x - half, y - 7, x + half, y + 6, 0xde201a14);
        gui.fill(x - half, y + 6, x + half, y + 7, 0xffd8ac65);
        gui.drawCenteredString(font, prop.actor, x, y - 5, 0xffffe9bb);
    }

    @Override
    public void render(GuiGraphics gui, int mx, int my, float delta) {
        if (progress() < .995f || closing != 0) return;
        for (Motion prop : scene.props) drawName(gui, prop);
        int hover = held < 0 ? pick(mx, my) : held;
        if (hover >= 0) {
            Component text = Component.translatable(held >= 0 && outside ? "appletrain.trunk.take_hint"
                    : TrunkPiece.ALL.get(hover).label());
            int x = Mth.clamp(mx + 8, 4, width - font.width(text) - 4), y = Math.max(4, my - 14);
            gui.fill(x - 3, y - 2, x + font.width(text) + 3, y + 11, 0xcb191611);
            gui.drawString(font, text, x, y, 0xffffdfa4);
        }
        if (Util.getMillis() >= noticeUntil && (held >= 0 || Util.getMillis() - opened > 6100)) return;
        var hint = Util.getMillis() < noticeUntil ? notice : Component.translatable("appletrain.trunk.help");
        float scale = Math.min(1f, (width - 12f) / font.width(hint));
        gui.pose().pushPose();
        gui.pose().translate(width / 2f, height - 14, 0);
        gui.pose().scale(scale, scale, 1);
        int half = font.width(hint) / 2 + 5;
        gui.fill(-half, -2, half, 11, 0x9a1b140d);
        gui.drawCenteredString(font, hint, 0, 0, 0xffffe3af);
        gui.pose().popPose();
    }
}
