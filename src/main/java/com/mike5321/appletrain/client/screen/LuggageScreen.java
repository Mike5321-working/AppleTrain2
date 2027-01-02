package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.game.Boarding;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.Luggage;
import com.mike5321.appletrain.network.LuggagePayload;
import com.mike5321.appletrain.network.PackPayload;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;
import org.lwjgl.glfw.GLFW;

import java.util.List;

public final class LuggageScreen extends Screen {
    private final GameState game;
    private final LuggagePayload data;
    private final List<DeskItem> items;
    private final ResourceLocation background;
    private final long opened = Util.getMillis();
    private long lastFrame = opened;
    private long mailStart = -1;
    private long warningUntil;
    private long waitingSince;
    private boolean rendered;
    private long impact;
    private float departure;
    private int mask;
    private float lid;
    private boolean latched;
    private DeskItem pressed;
    private float downX, downY;
    private boolean dragging;
    private DeskItem.Pose held;

    public LuggageScreen(GameState game, LuggagePayload data) {
        super(Component.translatable(data.ending() ? "boarding.register" : "boarding.luggage"));
        this.game = game;
        this.data = data;
        mask = data.mask();
        items = Luggage.OPTIONS.stream().map(item -> new DeskItem(item, mask, !data.alive())).toList();
        background = data.ending() ? Carriage.texture((data.won() ? "win" : "loss") + (data.alive() ? "" : "_dead")) : null;
        lid = game.boarding().ticks() > Boarding.SELECTION + Boarding.CLOSING ? SuitcaseMotion.DURATION : 0;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        GameState.GameStatus expected = data.ending() ? GameState.GameStatus.INACTIVE : GameState.GameStatus.STARTING;
        if (ClientStateCache.getGameState() != game || game.getGameStatus() != expected) onClose();
    }

    private float scale() {
        return Math.min(width / 960f, height / 495f);
    }

    private float x(double screenX) {
        return (float) (screenX - width / 2f) / scale() + 480;
    }

    private float y(double screenY) {
        return (float) (screenY - height / 2f) / scale() + 247.5f;
    }

    private static boolean clasp(float x, float y) {
        return Math.abs(x - 604) < 28 && Math.abs(y - 350) < 23
                || Math.abs(x - 774) < 28 && Math.abs(y - 362) < 23;
    }

    private boolean envelope(float x, float y) {
        return data.won() && x > 229 && x < 460 && y > 273 && y < 407;
    }

    private DeskItem pick(float x, float y) {
        if (latched || lid > 0 || !game.boarding().selecting()) return null;
        for (var item : items) if (item.hit(x, y)) return item;
        return null;
    }

    private void sound(SoundEvent event, float pitch, float volume) {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(event, pitch, volume));
    }

    private void toggle(DeskItem item) {
        if (item.airborne() || latched || lid > 0 || !game.boarding().selecting()) return;
        long now = Util.getMillis();
        int next = mask ^ item.option.bit();
        if (!Luggage.valid(next)) {
            warningUntil = now + 420;
            sound(SoundEvents.WOOD_HIT, .6f, .45f);
            return;
        }
        mask = next;
        PacketDistributor.sendToServer(new PackPayload(data.session(), mask));
        for (var other : items) other.arrange(mask, now, other == item, other == item ? held : null);
        sound(SoundEvents.ITEM_FRAME_REMOVE_ITEM, 1.35f, .22f);
    }

    private void latch() {
        if (!game.boarding().selecting() || pressed != null) return;
        latched = !latched;
        sound(latched ? SoundEvents.CHAIN_HIT : SoundEvents.CHEST_OPEN, 1.1f, .24f);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return false;
        float x = x(mx), y = y(my);
        if (data.ending()) {
            if (mailStart >= 0) mailStart = -1;
            else if (envelope(x, y)) {
                mailStart = Util.getMillis();
                sound(SoundEvents.BOOK_PAGE_TURN, .86f, .38f);
            } else if (y > 434) onClose();
            return true;
        }
        if (clasp(x, y)) latch();
        else {
            pressed = pick(x, y);
            downX = x;
            downY = y;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (button != 0 || pressed == null) return false;
        if (Math.hypot(x(mx) - downX, y(my) - downY) > 9) dragging = true;
        if (dragging) held = new DeskItem.Pose(x(mx), y(my), 100, -8);
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (button != 0 || pressed == null) return false;
        boolean inCase = x(mx) > 551 && x(mx) < 832 && y(my) > 204 && y(my) < 377;
        if (!dragging || pressed.option.in(mask) != inCase) toggle(pressed);
        cancelDrag();
        return true;
    }

    private void cancelDrag() {
        pressed = null;
        dragging = false;
        held = null;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (data.ending()) {
            if (key == GLFW.GLFW_KEY_ESCAPE && mailStart >= 0) {
                mailStart = -1;
                return true;
            }
        } else if (key == GLFW.GLFW_KEY_SPACE) {
            latch();
            return true;
        } else if (key >= GLFW.GLFW_KEY_1 && key < GLFW.GLFW_KEY_1 + items.size() && pressed == null) {
            toggle(items.get(key - GLFW.GLFW_KEY_1));
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return data.ending();
    }

    private void advance(long now, float intro) {
        if (data.ending()) {
            if (mailStart >= 0) {
                long elapsed = now - mailStart;
                if (lastFrame < mailStart + 1000 && elapsed >= 1000) sound(SoundEvents.CANDLE_BREAK, .77f, .78f);
                if (lastFrame < mailStart + 1180 && elapsed >= 1180) sound(SoundEvents.BOOK_PAGE_TURN, .74f, .5f);
                if (lastFrame < mailStart + 1700 && elapsed >= 1700) sound(SoundEvents.BOOK_PAGE_TURN, 1.18f, .4f);
            }
            return;
        }
        long railBeat = (now - opened) % 2000;
        if (now - opened > 1000 && railBeat < now - lastFrame) sound(SoundEvents.WOOD_HIT, .55f, .13f);
        if (railBeat >= 185 && railBeat - 185 < now - lastFrame) sound(SoundEvents.WOOD_HIT, .64f, .08f);
        if (game.boarding().ticks() <= Boarding.CLOSING) {
            latched = true;
            cancelDrag();
        }
        boolean moving = false;
        for (var item : items) {
            if (item.contact(now)) {
                impact = now;
                sound(SoundEvents.BUNDLE_INSERT, .79f, .68f);
                sound(SoundEvents.WOOD_HIT, .78f, .28f);
            }
            moving |= item.airborne();
        }
        float previous = lid;
        if (intro < 3000) {
            lid = Mth.clamp(1900 - intro, 0, SuitcaseMotion.DURATION);
            if (previous == SuitcaseMotion.DURATION && lid < previous) sound(SoundEvents.CHEST_OPEN, .88f, .4f);
        } else if (!latched || !moving) {
            lid = Mth.clamp(lid + (latched ? 1 : -1) * (now - lastFrame), 0, SuitcaseMotion.DURATION);
        }
        if (previous < SuitcaseMotion.CONTACT && lid >= SuitcaseMotion.CONTACT) {
            impact = now;
            sound(SoundEvents.BARREL_CLOSE, .7f, .94f);
        }
        if (previous < SuitcaseMotion.LEFT_LOCK && lid >= SuitcaseMotion.LEFT_LOCK) sound(SoundEvents.IRON_TRAPDOOR_CLOSE, 1.27f, .35f);
        if (previous < SuitcaseMotion.RIGHT_LOCK && lid >= SuitcaseMotion.RIGHT_LOCK) sound(SoundEvents.IRON_TRAPDOOR_CLOSE, 1.42f, .33f);
    }

    @Override
    public void render(@NotNull GuiGraphics g, int mx, int my, float frameDelta) {
        long now = Util.getMillis();
        float age = now - opened;
        // Screen.render receives frame delta, not the fractional position within a game tick.
        float partialTick = minecraft.getTimer().getGameTimeDeltaPartialTick(false);
        float intro = (Boarding.DURATION - game.boarding().ticks() + partialTick) * 50;
        float remaining = Mth.clamp((game.boarding().ticks() - Boarding.CLOSING - partialTick) / Boarding.SELECTION, 0, 1);
        float night = Mth.clamp(1 - remaining * 30 / 7, 0, 1);
        advance(now, intro);
        lastFrame = now;
        SuitcaseLift lift = null;
        if (!data.ending() && game.getFade() > 0) {
            float tick = game.getFade() - 1 + partialTick;
            float ms = Math.max(departure, tick * 2000 / GameConstants.FADE_TIME);
            if (departure < SuitcaseLift.SLIDE && ms >= SuitcaseLift.SLIDE) sound(SoundEvents.BRUSH_GENERIC, .72f, .78f);
            if (departure < SuitcaseLift.LIFTOFF && ms >= SuitcaseLift.LIFTOFF) {
                sound(SoundEvents.BUNDLE_INSERT, .72f, .65f);
                sound(SoundEvents.CHAIN_HIT, .94f, .32f);
            }
            departure = ms;
            if (ms >= SuitcaseLift.GRIP) lift = new SuitcaseLift(ms);
        }
        float after = now - impact;
        float thud = after < 300 ? (float) (Math.cos(after * .057) * Math.exp(-after / 81) * (latched ? 4 : 1.9)) : 0;
        float wheel = age % 2000;
        float jolt = data.ending() ? 0 : axle(wheel) + .65f * axle(wheel - 185);
        var pose = g.pose();
        g.fill(0, 0, width, height, 0xff090705);
        pose.pushPose();
        pose.translate(width / 2f, height / 2f, 0);
        pose.scale(scale(), scale(), 1);
        if (lift != null) {
            int halfW = Math.round(480 * scale());
            int halfH = Math.round(247.5f * scale());
            g.enableScissor(width / 2 - halfW, height / 2 - halfH, width / 2 + halfW, height / 2 + halfH);
            lift.camera(pose);
        }
        pose.translate(-480, -247.5f + jolt + thud, 0);
        Carriage.desk(g, lift == null ? background : SuitcaseLift.DESK, age, night);
        if (lift != null) lift.shadow(g);
        float x = x(mx), y = y(my);
        DeskItem hover = pick(x, y);
        float daylight = data.ending() ? (data.won() ? 1 : 0) : 1 - night;
        int lit = 0;
        for (var item : items) {
            boolean packed = item.option.in(mask);
            if (data.ending() && !packed) continue;
            if (packed && !item.airborne() && data.alive()) lit += item.option.cost;
            if (lift != null && packed) continue;
            item.draw(g, now, hover == item && pressed == null, item == pressed ? held : null, daylight);
        }
        // The lid and paper must cover the top of the item mesh.
        pose.translate(0, 0, 205);
        if (!data.ending()) {
            if (lift == null) SuitcaseModel.lid(g, lid);
            Carriage.daylight(g, age, 1 - night);
            if (night > 0) g.fill(0, 0, 960, 495, (int) (105 * night) << 24 | 0x05132b);
        }
        Carriage.lamps(g, lit, intro, now < warningUntil);
        if (lift != null) lift.draw(g);
        else if (data.ending()) renderEnding(g, now, x, y);
        else if (game.boarding().ticks() == 1) {
            if (waitingSince == 0) waitingSince = now;
            if (now - waitingSince >= 300) {
                label(g, Component.translatable("boarding.preparing")
                        .append(".".repeat(1 + (int) ((now - waitingSince) / 450 % 3))), 474);
            }
        } else if (game.boarding().selecting() && !dragging) {
            if (hover != null) label(g, Component.translatable("boarding.cost", hover.stack.getHoverName(), hover.option.cost), 474);
            else if (clasp(x, y)) label(g, Component.translatable(latched ? "boarding.reopen" : "boarding.close"), 474);
            else if (latched) label(g, Component.translatable("boarding.wait"), 474);
        }
        if (lift != null) g.disableScissor();
        pose.popPose();

        // Fade in screen space so camera recoil cannot expose a bright edge.
        float fade = data.ending() ? game.getFade() / (float) GameConstants.FADE_TIME
                : lift == null ? 0 : lift.black;
        fade = Math.max(1 - age / 720, fade);
        if (fade > 0) g.fill(0, 0, width, height, 285, (int) (255 * Math.min(1, fade)) << 24);
        if (!rendered && !data.ending()) {
            rendered = true;
            AppleTrainMod.LOGGER.info("[AppleTrain] First luggage render (boardingTicksLeft={})", game.boarding().ticks());
        }
    }

    private static float axle(float t) {
        return t < 0 || t > 360 ? 0 : (float) (1.7 * Math.sin(t * .041) * Math.exp(-t / 105));
    }

    private void label(GuiGraphics g, Component text, int y) {
        var pose = g.pose();
        pose.pushPose();
        pose.translate(480, y, 10);
        pose.scale(1.6f, 1.6f, 1);
        g.drawCenteredString(font, text, 0, -4, 0xfff8e3b7);
        pose.popPose();
    }

    private void renderEnding(GuiGraphics g, long now, float x, float y) {
        if (data.won()) {
            int ms = mailStart < 0 ? 0 : (int) (now - mailStart);
            Carriage.mail(g, ms);
            if (ms >= 2400) renderLetter(g);
            if (mailStart >= 0) return;
        }
        label(g, Component.translatable(data.won() ? "boarding.won" : "boarding.lost"), 454);
        String action = envelope(x, y) ? "read" : "exit";
        label(g, Component.translatable("boarding." + action), 478);
    }

    private void renderLetter(GuiGraphics g) {
        String key = data.alive() ? "boarding.letter" : "boarding.memorial";
        var pose = g.pose();
        pose.pushPose();
        pose.translate(480, 145, 5);
        pose.scale(1.85f, 1.85f, 1);
        Component title = Component.translatable(key + ".title");
        g.drawString(font, title, -font.width(title) / 2, 0, 0xff803b2b, false);
        int line = 21;
        for (var part : font.split(Component.translatable(key), 262)) {
            g.drawString(font, part, -131, line, 0xff492f20, false);
            line += 13;
        }
        Component sign = Component.translatable("boarding.signature");
        g.drawString(font, sign, 128 - font.width(sign), 116, 0xff80412c, false);
        pose.popPose();
    }
}
