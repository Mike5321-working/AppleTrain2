package com.mike5321.appletrain.client.screen;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** One saved-server click. The title owns the moving train, vanilla owns the connection. */
public final class TrainJoin {
    static final int TUNNEL_MS = 1000;
    private static TrainJoin pending;
    private final AppleTrainTitleScreen title;
    private final Button stop;
    private final TitleCamera departure = new TitleCamera();
    private final long started = Util.getMillis();
    private long lastFrame = started;
    private ConnectScreen connecting;

    private TrainJoin(AppleTrainTitleScreen title, Button stop) {
        this.title = title;
        this.stop = stop;
    }

    static void connect(AppleTrainTitleScreen title, Button stop, ServerData server) {
        Minecraft client = Minecraft.getInstance();
        // startConnecting first forces a frame of ProgressScreen, even with no world to disconnect.
        TrainJoin join = new TrainJoin(title, stop);
        pending = join;
        try {
            ConnectScreen.startConnecting(title, client, ServerAddress.parseString(server.ip), server, false, null);
        } finally {
            if (client.screen instanceof ConnectScreen screen) join.connecting = screen;
            else pending = null;
        }
    }

    public static void onOpening(ScreenEvent.Opening event) {
        TrainJoin join = pending;
        if (join == null || join.connecting == null) return;
        Screen next = event.getNewScreen();
        // Server pack confirmations temporarily replace ConnectScreen, then restore it.
        if (next == join.connecting || next instanceof ConfirmScreen) return;
        if (next instanceof ReceivingLevelScreen loading && next.getClass() == ReceivingLevelScreen.class) {
            // setLevel forces a placeholder frame before the player and levelReady supplier exist.
            if (Minecraft.getInstance().player == null) return;
            event.setNewScreen(new Arrival(loading, join));
        }
        // Hand off once. Cancel, disconnect and unrelated screens keep their own UI.
        pending = null;
    }

    public static void onRender(ScreenEvent.Render.Post event) {
        TrainJoin join = pending;
        if (join == null) return;
        Screen screen = event.getScreen();
        if (screen != join.connecting && !(join.connecting == null && screen instanceof ProgressScreen)
                && !(screen instanceof ReceivingLevelScreen)) return;
        // Keep ConnectScreen's narration, focus, network tick and original cancel callback.
        GuiGraphics g = event.getGuiGraphics();
        g.flush();
        g.pose().pushPose();
        try {
            g.pose().translate(0, 0, 100);
            join.draw(g, screen == join.connecting ? join.connecting : null, -1);
        } finally {
            g.pose().popPose();
        }
    }

    private static float ease(long ms, int start, int end) {
        float t = Mth.clampedMap((float) ms, start, end, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private void draw(GuiGraphics g, ConnectScreen connection, long crossing) {
        long now = Util.getMillis();
        long age = now - started;
        double seconds = Math.clamp(now - lastFrame, 0, 150) / 1000.0;
        float pan = title.motionEnabled() ? departure.advance(true, seconds * .46, true) : 0;
        lastFrame = now;
        title.drawDeparture(g, stop, connection, age, pan, crossing);
    }

    public static boolean isArriving(Screen screen) {
        return screen instanceof Arrival || (pending != null && screen instanceof ReceivingLevelScreen);
    }

    /** Keep the vanilla readiness timeout and hold input only while the portal covers the camera. */
    private static final class Arrival extends ReceivingLevelScreen {
        private final TrainJoin join;
        private final boolean moving;
        private final int coveredAt;
        private final int finishedAt;
        private long ready = -1;

        Arrival(ReceivingLevelScreen original, TrainJoin join) {
            super(original.levelReceived, Reason.OTHER);
            this.join = join;
            moving = join.title.motionEnabled();
            coveredAt = moving ? TUNNEL_MS : 140;
            finishedAt = coveredAt + (moving ? 560 : 210);
        }

        @Override
        public void onClose() {
            if (ready < 0) ready = Util.getMillis();
        }

        @Override
        public void tick() {
            if (ready < 0) super.tick();
            else if (Util.getMillis() - ready >= finishedAt) super.onClose();
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            long ms = ready < 0 ? -1 : Util.getMillis() - ready;
            if (ms < coveredAt) join.draw(g, null, moving ? ms : -1);
            float dark = ms < coveredAt ? ease(ms, moving ? coveredAt - 200 : 0, coveredAt)
                    : 1 - ease(ms, coveredAt, finishedAt);
            if (dark > 0) g.fill(0, 0, width, height, Math.round(255 * dark) << 24 | 0x010203);
        }
    }
}
