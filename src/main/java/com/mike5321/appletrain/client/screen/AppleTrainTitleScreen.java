package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.client.startup.AppleTrainLoadingOverlay;
import com.mike5321.appletrain.config.ClientConfig;
import com.mojang.realmsclient.RealmsMainScreen;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.CreditsAndAttributionScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.SafetyScreen;
import net.minecraft.client.gui.screens.options.AccessibilityOptionsScreen;
import net.minecraft.client.gui.screens.options.LanguageSelectScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.gui.ModListScreen;
import net.neoforged.neoforge.client.loading.NeoForgeLoadingOverlay;

import java.util.ArrayList;
import java.util.List;

/** The startup wordmark and wheel become the destination board and selected stop. */
public final class AppleTrainTitleScreen extends Screen {
    private static final ResourceLocation NIGHT = AppleTrainMod.id("textures/gui/title/night.png");
    private static final ResourceLocation SYMBOLS = AppleTrainMod.id("textures/gui/title/symbols.png");
    private static final ResourceLocation STARTUP = AppleTrainMod.id("startup/atlas.png");
    private final List<Button> stops = new ArrayList<>();
    private Button selected;
    private int railX;
    private int spacing;
    private long lastStartupFrame = -1;

    public AppleTrainTitleScreen() {
        super(Component.translatable("narrator.screen.title"));
    }

    @Override
    protected void init() {
        stops.clear();
        railX = Math.round(width * .12f);
        spacing = Math.max(22, Math.round(Math.min(height * .108f, width * .084f)));
        Button multi = stop(Component.translatable("menu.multiplayer"), b -> minecraft.setScreen(minecraft.options.skipMultiplayerWarning
                ? new JoinMultiplayerScreen(this) : new SafetyScreen(this)));
        Button single = stop(Component.translatable("menu.singleplayer"), b -> minecraft.setScreen(new SelectWorldScreen(this)));
        stop(Component.translatableWithFallback("appletrain.menu.options", "%s", Component.translatable("options.title")),
                b -> minecraft.setScreen(new OptionsScreen(this, minecraft.options)));
        stop(Component.translatable("menu.quit"), b -> minecraft.stop());

        shortcut(0, "options.language", b -> minecraft.setScreen(
                new LanguageSelectScreen(this, minecraft.options, minecraft.getLanguageManager())));
        shortcut(1, "options.accessibility", b -> minecraft.setScreen(new AccessibilityOptionsScreen(this, minecraft.options)));
        shortcut(2, "fml.menu.mods", b -> minecraft.setScreen(new ModListScreen(this)));
        Button realms = shortcut(3, "menu.online", b -> minecraft.setScreen(new RealmsMainScreen(this)));
        shortcut(4, "title.credits", b -> minecraft.setScreen(new CreditsAndAttributionScreen(this)));
        if (!minecraft.allowsMultiplayer()) {
            String reason = "title.multiplayer.disabled";
            if (minecraft.isNameBanned()) {
                reason += ".banned.name";
            } else if (minecraft.multiplayerBan() != null) {
                reason += minecraft.multiplayerBan().expires() == null ? ".banned.permanent" : ".banned.temporary";
            }
            for (Button button : List.of(multi, realms)) {
                button.active = false;
                button.setTooltip(Tooltip.create(Component.translatable(reason)));
            }
        }
        selected = multi.active ? multi : single;
    }

    private Button stop(Component label, Button.OnPress action) {
        int top = Math.round(height * (stacked() ? .49f : .46f)) - 2 * spacing;
        int left = railX - spacing / 2;
        int right = stacked() ? width - railX : Math.round(width * .39f);
        Button button = new Button(left, top + stops.size() * spacing, right - left, spacing,
                label, action, supplier -> supplier.get()) {
            @Override
            protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
                boolean current = this == selected;
                int y = getY() + spacing / 2;
                int radius = Math.round(spacing * (current ? .22f : .14f));
                if (current) {
                    // Wheel and lettering share the 717 x 264 logical startup atlas.
                    g.innerBlit(STARTUP, railX - radius, railX + radius, y - radius, y + radius, 0,
                            0, 96f / 717, 166f / 264, 262f / 264, 1, 1, 1, 1);
                } else {
                    symbol(g, 5, railX, y, radius, active ? .72f : .35f);
                }
                int x = railX + Math.round(spacing * .69f);
                float scale = Math.min(spacing / 19f, (float) (getX() + getWidth() - x) / Math.max(1, font.width(getMessage())));
                g.pose().pushPose();
                g.pose().translate(x, y - 4 * scale, 0);
                g.pose().scale(scale, scale, 1);
                g.drawString(font, getMessage(), 0, 0, !active ? 0x62666B : current ? 0xFFFFFF : 0xB2B7BC, false);
                g.pose().popPose();
            }
        };
        stops.add(button);
        return addRenderableWidget(button);
    }

    private Button shortcut(int icon, String key, Button.OnPress action) {
        int size = Math.max(18, Math.round(spacing * .79f));
        int x = railX - size / 2 + icon * size;
        int y = height - size - Math.round(height * .045f);
        Button button = new Button(x, y, size, size, Component.translatable(key), action, supplier -> supplier.get()) {
            @Override
            protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
                symbol(g, icon, getX() + size / 2, getY() + size / 2, Math.round(size * .26f),
                        !active ? .32f : isHoveredOrFocused() ? 1 : .64f);
            }
        };
        button.setTooltip(Tooltip.create(button.getMessage()));
        return addRenderableWidget(button);
    }

    private static void symbol(GuiGraphics g, int icon, int x, int y, int radius, float light) {
        g.innerBlit(SYMBOLS, x - radius, x + radius, y - radius, y + radius, 0,
                icon / 6f, (icon + 1) / 6f, 0, 1, light, light, light, 1);
    }

    private boolean stacked() {
        return width < height * 1.15f;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        drawNight(g);
        float progress = arrivalProgress();
        drawWordmark(g, progress);

        // Keep the controls out of the wordmark's path, including in narrow windows.
        float opacity = Mth.clampedMap(progress, .65f, 1f, 0f, 1f);
        if (opacity <= 0) return;
        g.setColor(1, 1, 1, opacity);
        try {
            super.render(g, mouseX, mouseY, partialTick);
        } finally {
            g.setColor(1, 1, 1, 1);
        }
    }

    private void drawNight(GuiGraphics g) {
        g.fill(0, 0, width, height, 0xFF010203);
        int sceneWidth = Math.min(Math.round(height * 2.25f), stacked() ? Math.round(width * 1.25f) : width);
        int sceneHeight = Math.round(sceneWidth * 9f / 16);
        int left = stacked() ? (width - sceneWidth) / 2 : width - sceneWidth;
        // Anchor the bridge at the lower fifth while preserving the train's proportions.
        int top = Math.max(height - sceneHeight, Math.round(.81f * height - 423f / 540 * sceneHeight));
        g.blit(NIGHT, left, top, sceneWidth, sceneHeight, 0f, 0f, 960, 540, 960, 540);
    }

    private float arrivalProgress() {
        long now = Util.getMillis();
        if (minecraft.getOverlay() instanceof AppleTrainLoadingOverlay
                || minecraft.getOverlay() instanceof NeoForgeLoadingOverlay) {
            lastStartupFrame = now;
            return 0;
        }
        if (lastStartupFrame < 0 || ClientConfig.isScreenShakeDisabled()) return 1;
        float t = Mth.clamp((now - lastStartupFrame) / 700f, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private void drawWordmark(GuiGraphics g, float t) {
        // Match StartupScene's centered pose while the two screens are cross-fading.
        float cx = width * Mth.lerp(t, .5f, stacked() ? .5f : .69f);
        float cy = height * Mth.lerp(t, .5f, stacked() ? .18f : .31f);
        float start = Math.min(width * (width <= height ? .736f : .46f), height * 2);
        float end = Math.min(width * (stacked() ? .76f : .442f), height * .95f);
        float scale = Mth.lerp(t, start, end) / 717f;
        g.pose().pushPose();
        g.pose().translate(cx - 358.5f * scale, cy - 82 * scale, 0);
        g.pose().scale(scale, scale, 1);
        g.innerBlit(STARTUP, 0, 717, 0, 164, 0, 0, 1, 0, 164f / 264, 1, 1, 1, 1);
        g.pose().popPose();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        for (Button stop : stops) {
            if (stop.active && (minecraft.getLastInputType().isKeyboard() ? stop.isFocused() : stop.isMouseOver(mouseX, mouseY))) {
                selected = stop;
            }
        }
        for (int i = 1; i < stops.size(); i++) {
            Button above = stops.get(i - 1);
            Button below = stops.get(i);
            int y1 = above.getY() + spacing / 2 + Math.round(spacing * (above == selected ? .25f : .12f));
            int y2 = below.getY() + spacing / 2 - Math.round(spacing * (below == selected ? .25f : .12f));
            g.fill(railX, y1, railX + 1, y2, 0xFF54585D);
        }
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
