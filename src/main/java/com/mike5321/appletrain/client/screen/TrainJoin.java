package com.mike5321.appletrain.client.screen;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.BackupConfirmScreen;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DatapackLoadFailureScreen;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.NoticeWithLinkScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.RecoverWorldDataScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.progress.StoringChunkProgressListener;
import net.minecraft.util.Mth;
import net.minecraft.world.level.storage.LevelSummary;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** One saved-server or saved-world click. The title owns the moving train, vanilla owns the load. */
public final class TrainJoin {
    static final int TUNNEL_MS = 1000;
    private static TrainJoin pending;
    private final AppleTrainTitleScreen title;
    private final Button stop;
    private final boolean local;
    private final TitleCamera departure = new TitleCamera();
    private final long started = Util.getMillis();
    private long lastFrame = started;
    private ConnectScreen connecting;

    private TrainJoin(AppleTrainTitleScreen title, Button stop, boolean local) {
        this.title = title;
        this.stop = stop;
        this.local = local;
    }

    static void connect(AppleTrainTitleScreen title, Button stop, ServerData server) {
        Minecraft client = Minecraft.getInstance();
        // startConnecting first forces a frame of ProgressScreen, even with no world to disconnect.
        TrainJoin join = new TrainJoin(title, stop, false);
        pending = join;
        try {
            ConnectScreen.startConnecting(title, client, ServerAddress.parseString(server.ip), server, false, null);
        } finally {
            if (client.screen instanceof ConnectScreen screen) join.connecting = screen;
            else pending = null;
        }
    }

    static void openWorld(AppleTrainTitleScreen title, Button stop, LevelSummary summary) {
        Minecraft client = Minecraft.getInstance();
        if (summary instanceof LevelSummary.SymlinkLevelSummary) {
            client.setScreen(NoticeWithLinkScreen.createWorldSymlinkWarningScreen(() -> client.setScreen(title)));
            return;
        }
        TrainJoin join = new TrainJoin(title, stop, true);
        pending = join;
        try {
            client.createWorldOpenFlows().openWorld(summary.getLevelId(), () -> {
                if (pending == join) pending = null;
                client.setScreen(title);
            });
        } catch (Throwable t) {
            if (pending == join) pending = null;
            throw t;
        }
    }

    public static void onOpening(ScreenEvent.Opening event) {
        TrainJoin join = pending;
        if (join == null) return;
        if (!join.local && join.connecting == null) return;
        Screen next = event.getNewScreen();
        if (next instanceof ReceivingLevelScreen loading && next.getClass() == ReceivingLevelScreen.class) {
            // setLevel forces a placeholder frame before the player and levelReady supplier exist.
            if (Minecraft.getInstance().player == null) return;
            event.setNewScreen(new Arrival(loading, join));
            pending = null;
            return;
        }
        if (join.local) {
            // Keep the departure alive through local data read, integrated server startup, and
            // reversible warning prompts before LevelLoadingScreen takes over.
            if (next instanceof GenericMessageScreen
                    || next instanceof ProgressScreen
                    || next instanceof LevelLoadingScreen
                    || next instanceof ConfirmScreen
                    || next instanceof BackupConfirmScreen
                    || next instanceof DatapackLoadFailureScreen
                    || next instanceof RecoverWorldDataScreen) {
                return;
            }
        } else {
            // Server pack confirmations temporarily replace ConnectScreen, then restore it.
            if (next == join.connecting || next instanceof ConfirmScreen) return;
        }
        // Hand off once. Cancel, disconnect, error alerts and unrelated screens keep their own UI.
        pending = null;
    }

    public static void onRender(ScreenEvent.Render.Post event) {
        TrainJoin join = pending;
        if (join == null) return;
        Screen screen = event.getScreen();
        ConnectScreen connection = null;
        Component status;
        if (join.local) {
            if (screen instanceof GenericMessageScreen) {
                status = screen.getTitle();
            } else if (screen instanceof LevelLoadingScreen) {
                StoringChunkProgressListener progress = Minecraft.getInstance().getProgressListener();
                status = progress == null
                        ? Component.translatable("appletrain.menu.loading_world")
                        : Component.translatable("appletrain.menu.loading_world")
                                .append(" ")
                                .append(Component.translatable("loading.progress", Mth.clamp(progress.getProgress(), 0, 100)));
            } else if (screen instanceof ProgressScreen) {
                status = Component.translatable("appletrain.menu.loading_world");
            } else if (screen instanceof ReceivingLevelScreen) {
                status = Component.translatable("multiplayer.downloadingTerrain");
            } else {
                return;
            }
        } else {
            if (screen == join.connecting) {
                connection = join.connecting;
                status = connection.status;
            } else if ((join.connecting == null && screen instanceof ProgressScreen)
                    || screen instanceof ReceivingLevelScreen) {
                status = Component.translatable("multiplayer.downloadingTerrain");
            } else {
                return;
            }
        }
        // Keep the underlying screen's narration, focus, loading tick and original cancel callback.
        GuiGraphics g = event.getGuiGraphics();
        g.flush();
        g.pose().pushPose();
        try {
            g.pose().translate(0, 0, 100);
            join.draw(g, connection, status, -1);
        } finally {
            g.pose().popPose();
        }
    }

    private static float ease(long ms, int start, int end) {
        float t = Mth.clampedMap((float) ms, start, end, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private void draw(GuiGraphics g, ConnectScreen connection, Component status, long crossing) {
        long now = Util.getMillis();
        long age = now - started;
        double seconds = Math.clamp(now - lastFrame, 0, 150) / 1000.0;
        float pan = title.motionEnabled() ? departure.advance(true, seconds * .46, true) : 0;
        lastFrame = now;
        title.drawDeparture(g, stop, connection, status, age, pan, crossing);
    }

    public static boolean isDeparting() {
        return pending != null;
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
            else if (Util.getMillis() - ready >= finishedAt) {
                TitleMusicController.onTunnelFinished();
                super.onClose();
            }
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            long ms = ready < 0 ? -1 : Util.getMillis() - ready;
            if (ms >= 0) {
                TitleMusicController.onTunnelCrossing(Mth.clamp((float) ms / (float) Math.max(1, coveredAt), 0.0F, 1.0F));
            }
            if (ms < coveredAt) join.draw(g, null, Component.translatable("multiplayer.downloadingTerrain"), moving ? ms : -1);
            float dark = ms < coveredAt ? ease(ms, moving ? coveredAt - 200 : 0, coveredAt)
                    : 1 - ease(ms, coveredAt, finishedAt);
            if (dark > 0) g.fill(0, 0, width, height, Math.round(255 * dark) << 24 | 0x010203);
        }
    }
}
