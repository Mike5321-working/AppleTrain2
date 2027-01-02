package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.config.ClientConfig;
import com.mojang.math.Axis;
import com.mojang.realmsclient.RealmsMainScreen;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlainTextButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.CreditsAndAttributionScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.SafetyScreen;
import net.minecraft.client.gui.screens.options.AccessibilityOptionsScreen;
import net.minecraft.client.gui.screens.options.LanguageSelectScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.storage.LevelStorageException;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.LevelSummary;
import net.neoforged.neoforge.client.gui.ModListScreen;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** The train follows a continuous route behind the stationary menu. */
public final class AppleTrainTitleScreen extends Screen {
    private enum View {
        HOME,
        SERVERS,
        WORLDS
    }

    private final TitleTrainScene scene = new TitleTrainScene();
    private static final ResourceLocation SYMBOLS = AppleTrainMod.id("textures/gui/title/symbols.png");
    private static final ResourceLocation STARTUP = AppleTrainMod.id("startup/atlas.png");
    private final List<Button> stops = new ArrayList<>();
    private Button selected;
    private int railX;
    private int spacing;
    private int firstRow;
    private int panelRight;
    private int footer;
    private int arrowSize;

    // Keep the route running while the camera moves. Swap controls during the fade through zero.
    private static final float MENU_SWAP = .47f;
    private final TitleCamera camera = new TitleCamera();
    private final TitleWheel wheel = new TitleWheel();
    private boolean zoomed;
    private View zoomedView = View.SERVERS;
    private View activeView = View.HOME;
    private float travel;
    private long lastFrame = -1;
    private double frameSeconds;
    private boolean snapWheel = true;
    private ServerList servers;
    private List<LevelSummary> worlds;
    private boolean loadingWorlds;
    private int worldLoadGeneration;
    private int page;
    private int pageCount;
    private boolean warningAccepted;

    public AppleTrainTitleScreen() {
        super(Component.translatable("narrator.screen.title"));
    }

    @Override
    protected void init() {
        int previousIndex = selected == null ? -1 : stops.indexOf(selected);
        stops.clear();
        if (activeView == View.SERVERS) {
            initServers(previousIndex);
            return;
        }
        if (activeView == View.WORLDS) {
            initWorlds(previousIndex);
            return;
        }
        railX = Math.round(width * .12f);
        spacing = Math.max(22, Math.round(Math.min(height * .108f, width * .084f)));
        firstRow = Math.round(height * (stacked() ? .49f : .46f) - 2f * spacing);
        panelRight = stacked() ? width - railX : Math.round(width * .39f);
        Button multi = stop(Component.translatable("menu.multiplayer"), b -> {
            zoomedView = View.SERVERS;
            zoomed = true;
        });
        Button single = stop(Component.translatable("menu.singleplayer"), b -> {
            zoomedView = View.WORLDS;
            zoomed = true;
            startWorldLoad();
        });
        stop(Component.translatableWithFallback("appletrain.menu.options", "%s", Component.translatable("options.title")),
                b -> minecraft.setScreen(new OptionsScreen(this, minecraft.options)));
        stop(Component.translatable("menu.quit"), b -> minecraft.stop());

        shortcut(0, "options.language", b -> minecraft.setScreen(
                new LanguageSelectScreen(this, minecraft.options, minecraft.getLanguageManager())));
        shortcut(1, "options.accessibility", b -> minecraft.setScreen(new AccessibilityOptionsScreen(this, minecraft.options)));
        shortcut(2, "fml.menu.mods", b -> minecraft.setScreen(new ModListScreen(this)));
        Button realms = shortcut(3, "menu.online", b -> minecraft.setScreen(new RealmsMainScreen(this)));
        Button credits = shortcut(4, "title.credits", b -> minecraft.setScreen(new CreditsAndAttributionScreen(this)));
        int x = credits.getX() + credits.getWidth() + spacing / 3;
        textButton(x, credits.getY(), Math.min(width - x, 3 * spacing), credits.getHeight(),
                Component.translatable("appletrain.menu.vanilla"), b -> openVanilla());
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
        selectInitial(multi.active ? multi : single, previousIndex);
    }

    private void selectInitial(Button fallback, int previousIndex) {
        if (!snapWheel && previousIndex >= 0 && previousIndex < stops.size() && stops.get(previousIndex).active) {
            selected = stops.get(previousIndex);
        } else {
            selected = fallback;
        }
        int index = selected == null ? -1 : stops.indexOf(selected);
        if (index < 0) {
            wheel.reset();
        } else if (snapWheel || !wheel.ready() || previousIndex >= stops.size()) {
            wheel.snap(index);
        }
        snapWheel = false;
    }

    private void openVanilla() {
        // ClientEventHandler only replaces exact TitleScreen instances, including on return from options.
        Screen home = this;
        minecraft.setScreen(new TitleScreen() {
            @Override
            protected void init() {
                super.init();
                Component back = Component.literal("← AppleTrain");
                addRenderableWidget(new PlainTextButton(8, 8, font.width(back), 12, back,
                        b -> minecraft.setScreen(home), font));
            }
        });
    }

    @Override
    public void added() {
        // Vanilla may have added, removed, edited, or reordered entries while this screen was away.
        servers = null;
        invalidateWorlds();
        snapWheel = true;
        lastFrame = -1;
    }

    private void invalidateWorlds() {
        worlds = null;
        loadingWorlds = false;
        worldLoadGeneration++;
    }

    private void startWorldLoad() {
        if (worlds != null || loadingWorlds) return;
        LevelStorageSource.LevelCandidates candidates;
        try {
            candidates = minecraft.getLevelSource().findLevelCandidates();
        } catch (LevelStorageException e) {
            AppleTrainMod.LOGGER.warn("Couldn't read local world list for title menu", e);
            worlds = List.of();
            return;
        }
        if (candidates.isEmpty()) {
            worlds = List.of();
            return;
        }
        loadingWorlds = true;
        int generation = ++worldLoadGeneration;
        minecraft.getLevelSource().loadLevelSummaries(candidates).whenComplete((loaded, error) -> minecraft.execute(() -> {
            if (generation != worldLoadGeneration) return;
            loadingWorlds = false;
            if (error != null) {
                AppleTrainMod.LOGGER.warn("Couldn't load local world summaries for title menu", error);
                worlds = List.of();
            } else {
                worlds = List.copyOf(loaded);
            }
            if (activeView == View.WORLDS && minecraft.screen == this) {
                snapWheel = true;
                rebuildWidgets();
            }
        }));
    }

    private void layoutList(int width, int height) {
        boolean narrow = width < height * 1.15f;
        railX = Math.round(width * .105f);
        panelRight = Math.round(width * (narrow ? .555f : .445f));
        spacing = Math.max(25, Math.round(Math.min(height * .119f, width * .092f)));
        firstRow = Math.round(height * (narrow ? .18f : .215f));
        footer = Math.round(height * (narrow ? .77f : .855f));
    }

    private void addPagingButtons() {
        if (pageCount > 1) {
            arrowSize = Math.max(16, spacing * 2 / 3);
            textButton(panelRight - 2 * arrowSize, firstRow - spacing, arrowSize, arrowSize, Component.literal("<"),
                    b -> changePage(-1)).active = page > 0;
            textButton(panelRight - arrowSize, firstRow - spacing, arrowSize, arrowSize, Component.literal(">"),
                    b -> changePage(1)).active = page + 1 < pageCount;
        }
    }

    private void initServers(int previousIndex) {
        if (servers == null) {
            servers = new ServerList(minecraft);
            servers.load();
        }
        layoutList(width, height);
        int rows = Math.max(1, (footer - firstRow - 4) / spacing);
        pageCount = Math.max(1, (servers.size() + rows - 1) / rows);
        page = Mth.clamp(page, 0, pageCount - 1);
        int start = page * rows;
        for (int i = start; i < Math.min(servers.size(), start + rows); i++) {
            ServerData data = servers.get(i);
            Component name = data.name.isBlank() ? Component.translatable("selectServer.defaultName") : Component.literal(data.name);
            stop(name, b -> withWarning(() -> TrainJoin.connect(this, b, data)),
                    minecraft.options.hideServerAddress ? null : data.ip);
        }
        selectInitial(stops.isEmpty() ? null : stops.getFirst(), previousIndex);
        int left = railX - spacing / 5;
        int tabWidth = (panelRight - left) / 2;
        textButton(left, footer, tabWidth, spacing, Component.literal("← ").append(CommonComponents.GUI_BACK), b -> onClose());
        textButton(left + tabWidth, footer, tabWidth, spacing, Component.translatable("selectServer.edit"),
                b -> withWarning(() -> minecraft.setScreen(new JoinMultiplayerScreen(this))));
        addPagingButtons();
    }

    private void initWorlds(int previousIndex) {
        if (worlds == null) {
            startWorldLoad();
        }
        layoutList(width, height);
        List<LevelSummary> list = worlds == null ? List.of() : worlds;
        int rows = Math.max(1, (footer - firstRow - 4) / spacing);
        pageCount = Math.max(1, (list.size() + rows - 1) / rows);
        page = Mth.clamp(page, 0, pageCount - 1);
        int start = page * rows;
        Button firstActive = null;
        for (int i = start; i < Math.min(list.size(), start + rows); i++) {
            LevelSummary summary = list.get(i);
            String title = summary.getLevelName().isBlank() ? summary.getLevelId() : summary.getLevelName();
            Component info = summary.getInfo();
            Button button = stop(Component.literal(title), b -> TrainJoin.openWorld(this, b, summary), info.getString());
            if (!summary.primaryActionActive()) {
                button.active = false;
                button.setTooltip(Tooltip.create(info));
            } else if (firstActive == null) {
                firstActive = button;
            }
        }
        selectInitial(firstActive, previousIndex);
        int left = railX - spacing / 5;
        int totalWidth = panelRight - left;
        if (worlds != null && worlds.isEmpty()) {
            int tabWidth = totalWidth / 2;
            textButton(left, footer, tabWidth, spacing, Component.literal("← ").append(CommonComponents.GUI_BACK), b -> onClose());
            textButton(left + tabWidth, footer, totalWidth - tabWidth, spacing, Component.translatable("selectWorld.create"),
                    b -> CreateWorldScreen.openFresh(minecraft, this));
        } else {
            int tabWidth = totalWidth / 3;
            textButton(left, footer, tabWidth, spacing, Component.literal("← ").append(CommonComponents.GUI_BACK), b -> onClose());
            textButton(left + tabWidth, footer, tabWidth, spacing, Component.translatable("appletrain.menu.new_world"),
                    b -> CreateWorldScreen.openFresh(minecraft, this));
            textButton(left + 2 * tabWidth, footer, totalWidth - 2 * tabWidth, spacing, Component.translatable("selectWorld.edit"),
                    b -> minecraft.setScreen(new SelectWorldScreen(this)));
        }
        addPagingButtons();
    }

    private void changePage(int direction) {
        int next = Mth.clamp(page + direction, 0, pageCount - 1);
        if (next != page) {
            page = next;
            snapWheel = true;
            // Let the mouse click finish assigning focus to the old button before replacing it.
            minecraft.tell(this::rebuildWidgets);
        }
    }

    // Reading local names needs no connection. Keep the vanilla warning before joining or pinging.
    private void withWarning(Runnable proceed) {
        if (!minecraft.allowsMultiplayer()) return;
        if (warningAccepted || minecraft.options.skipMultiplayerWarning) {
            proceed.run();
            return;
        }
        minecraft.setScreen(new SafetyScreen(this) {
            @Override
            protected Layout addFooterButtons() {
                LinearLayout buttons = LinearLayout.horizontal().spacing(8);
                buttons.addChild(Button.builder(CommonComponents.GUI_PROCEED, b -> {
                    if (!minecraft.allowsMultiplayer()) return;
                    if (stopShowing != null && stopShowing.selected()) {
                        minecraft.options.skipMultiplayerWarning = true;
                        minecraft.options.save();
                    }
                    warningAccepted = true;
                    proceed.run();
                }).build());
                buttons.addChild(Button.builder(CommonComponents.GUI_BACK, b -> onClose()).build());
                return buttons;
            }
        });
    }

    private Button textButton(int x, int y, int w, int h, Component label, Button.OnPress action) {
        return addRenderableWidget(new Button(x, y, w, h, label, action, supplier -> supplier.get()) {
            @Override
            protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
                drawTextButton(g, this);
            }
        });
    }

    private void drawTextButton(GuiGraphics g, Button button) {
        Component label = button.getMessage();
        int w = button.getWidth(), h = button.getHeight();
        boolean highlight = button.active && button.isHoveredOrFocused();
        float scale = Math.min(Math.max(1, h / 22f), (w - 4f) / Math.max(1, font.width(label)));
        float length = font.width(label) * scale;
        int left = button.getX() + Math.round((w - length) / 2);
        int middle = button.getY() + h / 2;
        text(g, label, left, middle, scale, !button.active ? 0x54585D : highlight ? 0xFFFFFF : 0xAFB4BA);
        if (highlight) g.fill(left, middle + h / 3, left + Math.round(length), middle + h / 3 + 1, 0xFFD9DDE0);
    }

    private void text(GuiGraphics g, Component label, float x, float y, float scale, int color) {
        g.pose().pushPose();
        g.pose().translate(x, y - 4 * scale, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, label, 0, 0, color, false);
        g.pose().popPose();
    }

    private int stopShift() {
        return Math.round(spacing * .06f);
    }

    private static int mixColor(int from, int to, float t) {
        int r = Math.round(Mth.lerp(t, (from >> 16) & 0xFF, (to >> 16) & 0xFF));
        int g = Math.round(Mth.lerp(t, (from >> 8) & 0xFF, (to >> 8) & 0xFF));
        int b = Math.round(Mth.lerp(t, from & 0xFF, to & 0xFF));
        return (r << 16) | (g << 8) | b;
    }

    private Button stop(Component label, Button.OnPress action) {
        return stop(label, action, null);
    }

    private Button stop(Component label, Button.OnPress action, String address) {
        int index = stops.size();
        int left = railX - spacing / 2;
        int x = railX + Math.round(spacing * .69f);
        int shift = stopShift();
        float preferred = spacing / (activeView != View.HOME ? 22f : 19f);
        int available = Math.max(1, panelRight - x - shift);
        float scale = Math.min(preferred, Math.max(1, (float) available / Math.max(1, font.width(label))));
        Component printed = fit(label, (int) (available / scale));
        float small = Math.max(.8f, spacing / 32f);
        Component detail = address == null ? null : fit(Component.literal(address), (int) (available / small));
        Button button = new Button(left, firstRow + index * spacing, panelRight - left, spacing,
                label, action, supplier -> supplier.get()) {
            @Override
            protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
                int y = getY() + spacing / 2;
                float dist = wheel.ready() ? Math.abs(wheel.slot() - index) : (this == selected ? 0f : 1f);
                float ring = ease(dist, .26f, .52f);
                if (ring > 0) {
                    int ringRadius = Math.round(spacing * .14f);
                    float ringScale = Mth.lerp(ring, .70f, 1f);
                    g.pose().pushPose();
                    g.pose().translate(railX, y, 0);
                    g.pose().scale(ringScale, ringScale, 1);
                    symbol(g, 5, 0, 0, ringRadius, active ? .72f : .35f, ring);
                    g.pose().popPose();
                }
                float focus = active ? 1 - ease(dist, 0f, .72f) : 0f;
                float labelX = x + focus * shift;
                text(g, printed, labelX, detail == null ? y : y - spacing / 5, scale,
                        !active ? 0x62666B : mixColor(0xB2B7BC, 0xFFFFFF, focus));
                if (detail != null) {
                    text(g, detail, labelX, y + spacing / 5, small, mixColor(0x838990, 0xADB2B8, focus));
                }
            }
        };
        if (printed != label || (detail != null && !detail.getString().equals(address))) {
            button.setTooltip(Tooltip.create(address == null ? label : label.copy().append("\n").append(address)));
        }
        stops.add(button);
        return addRenderableWidget(button);
    }

    private float wheelY() {
        return firstRow + spacing / 2 + wheel.slot() * spacing;
    }

    private void drawWheel(GuiGraphics g) {
        if (stops.isEmpty() || !wheel.ready()) return;
        int radius = Math.round(spacing * .22f);
        g.pose().pushPose();
        g.pose().translate(railX, wheelY(), 0);
        if (motionEnabled()) g.pose().mulPose(Axis.ZP.rotationDegrees(wheel.angle()));
        wheel(g, 0, 0, radius);
        g.pose().popPose();
    }

    private static void wheel(GuiGraphics g, int x, int y, int radius) {
        // Wheel and lettering share the 717 x 264 logical startup atlas.
        g.innerBlit(STARTUP, x - radius, x + radius, y - radius, y + radius, 0,
                0, 96f / 717, 166f / 264, 262f / 264, 1, 1, 1, 1);
    }

    private Component fit(Component label, int width) {
        if (font.width(label) <= width) return label;
        return Component.literal(font.plainSubstrByWidth(label.getString(), width - font.width("…")) + "…");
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
        symbol(g, icon, x, y, radius, light, 1);
    }

    private static void symbol(GuiGraphics g, int icon, int x, int y, int radius, float light, float alpha) {
        g.innerBlit(SYMBOLS, x - radius, x + radius, y - radius, y + radius, 0,
                icon / 6f, (icon + 1) / 6f, 0, 1, light, light, light, alpha);
    }

    private boolean stacked() {
        return width < height * 1.15f;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        long now = Util.getMillis();
        double seconds = lastFrame < 0 ? 0 : Math.clamp(now - lastFrame, 0, 150) / 1000.0;
        lastFrame = now;
        frameSeconds = seconds;
        travel = camera.advance(zoomed, seconds, motionEnabled());
        View desired = travel >= MENU_SWAP ? zoomedView : View.HOME;
        if (activeView != desired) {
            activeView = desired;
            if (activeView == View.HOME) {
                servers = null;
                invalidateWorlds();
                page = 0;
                warningAccepted = false;
            }
            snapWheel = true;
            rebuildWidgets();
        }
        drawNight(g, 0, travel);
        drawWordmark(g, 1 - ease(travel, 0, .68f));
        float alpha = activeView != View.HOME ? ease(travel, MENU_SWAP, .96f) : 1 - ease(travel, 0, MENU_SWAP);
        drawControls(g, mouseX, mouseY, partialTick, alpha);
        TitleMusicController.onTitleRender(travel);
    }

    boolean motionEnabled() {
        return !ClientConfig.isScreenShakeDisabled() && minecraft.options.panoramaSpeed().get() > 0;
    }

    /** Draw the first stretch of track and return the opacity of the original loading artwork. */
    public float renderArrival(GuiGraphics g, float partialTick, float t) {
        boolean moving = motionEnabled();
        frameSeconds = 0;
        TitleMusicController.onTitleRender(0.0F);
        drawNight(g, moving ? 1 - t : 0, 0);
        // Hold the frame clear of type while the headlamp emerges from the tunnel.
        drawWordmark(g, ease(t, .57f, .91f));
        drawControls(g, -1, -1, partialTick, ease(t, .68f, 1));
        return 1 - ease(t, 0, moving ? .31f : .52f);
    }

    private void drawControls(GuiGraphics g, int x, int y, float tick, float alpha) {
        if (alpha <= 0) return;
        g.setColor(1, 1, 1, alpha);
        try {
            super.render(g, x, y, tick);
            g.flush();
            drawWheel(g);
        } finally {
            g.setColor(1, 1, 1, 1);
        }
    }

    private static float ease(float progress, float start, float end) {
        float t = Mth.clampedMap(progress, start, end, 0f, 1f);
        return t * t * (3 - 2 * t);
    }

    private void drawNight(GuiGraphics g, float approach, float close) {
        drawNight(g, approach, close, 0, 0, close);
    }

    private void drawNight(GuiGraphics g, float approach, float close, float departure, float portal, float shadeAmount) {
        // The title may no longer be the active screen when the window is resized.
        int width = g.guiWidth(), height = g.guiHeight();
        boolean narrow = width < height * 1.15f;
        g.fill(0, 0, width, height, 0xFF010203);
        int sceneWidth = Math.min(Math.round(height * 2.25f), narrow ? Math.round(width * 1.25f) : width);
        int sceneHeight = Math.round(sceneWidth * 9f / 16);
        int left = narrow ? (width - sceneWidth) / 2 : width - sceneWidth;
        // Anchor the bridge at the lower fifth while preserving the train's proportions.
        int top = Math.max(height - sceneHeight, Math.round(.81f * height - 423f / 540 * sceneHeight));
        scene.render(g, left, top, sceneWidth, sceneHeight, minecraft.options.panoramaSpeed().get(),
                approach, close, departure, portal);
        if (shadeAmount > 0) {
            // Shield the type from the headlight, leaving the right half of the shot untouched.
            g.pose().pushPose();
            g.pose().mulPose(Axis.ZP.rotationDegrees(-90));
            int shade = Math.round(242 * shadeAmount) << 24 | 0x010203;
            int edge = Math.round(width * (narrow ? .445f : .345f));
            g.fill(-height, 0, 0, edge, shade);
            g.fillGradient(-height, edge, 0, edge + width / 4, shade, 0x00010203);
            g.pose().popPose();
            g.fillGradient(0, 0, width, height / 3, (Math.round(155 * shadeAmount) << 24) | 0x010203, 0x00010203);
            g.flush();
        }
    }

    void drawDeparture(GuiGraphics g, Button stop, ConnectScreen connection, Component loadingStatus,
                       long age, float pan, long crossing) {
        // A fast click can arrive while the original push towards the cab is still settling.
        long now = Util.getMillis();
        double seconds = lastFrame < 0 ? 0 : Math.clamp(now - lastFrame, 0, 150) / 1000.0;
        travel = camera.advance(true, seconds, motionEnabled());
        lastFrame = now;
        frameSeconds = seconds;
        float caption = 1 - ease(crossing, 0, 200);
        float shade = (1 - .57f * ease(age, 130, 1200)) * caption;
        drawNight(g, 0, travel, pan, Math.clamp((float) crossing / TrainJoin.TUNNEL_MS, 0, 1), shade);

        float oldMenu = 1 - ease(age, 0, 290);
        layoutList(g.guiWidth(), g.guiHeight());
        selected = stop;
        if (g.guiWidth() == width && g.guiHeight() == height) {
            drawControls(g, -1, -1, 0, oldMenu * ease(travel, MENU_SWAP, .96f));
        }
        float alpha = (1 - oldMenu) * caption;
        if (alpha <= 0) return;
        g.setColor(1, 1, 1, alpha);
        try {
            int y = Math.min(footer - spacing / 2, firstRow + stops.indexOf(stop) * spacing + spacing / 2);
            int x = railX + Math.round(spacing * .69f) + stopShift();
            g.pose().pushPose();
            g.pose().translate(railX, y, 0);
            if (motionEnabled()) g.pose().mulPose(Axis.ZP.rotationDegrees(-age * .12f));
            wheel(g, 0, 0, Math.round(spacing * .22f));
            g.pose().popPose();
            Component status = loadingStatus != null
                    ? loadingStatus
                    : connection == null ? Component.translatable("multiplayer.downloadingTerrain") : connection.status;
            Component name = stop.getMessage();
            int available = Math.max(1, panelRight - x);
            float scale = Math.min(spacing / 22f, Math.max(1, (float) available / Math.max(1, font.width(name))));
            float small = Math.max(.8f, spacing / 32f);
            text(g, fit(name, (int) (available / scale)), x, y - spacing / 5, scale, 0xFFFFFF);
            text(g, fit(status, (int) (available / small)), x, y + spacing / 5, small, 0xC7CBCF);
            if (connection != null) {
                for (var child : connection.children()) {
                    if (child instanceof Button cancel && cancel.getMessage().equals(CommonComponents.GUI_CANCEL)) {
                        int left = railX - spacing / 5;
                        cancel.setRectangle((panelRight - left) / 2, spacing, left, footer);
                        drawTextButton(g, cancel);
                    }
                }
            }
            g.flush();
        } finally {
            g.setColor(1, 1, 1, 1);
        }
    }

    private void drawWordmark(GuiGraphics g, float opacity) {
        if (opacity <= 0) return;
        float cx = width * (stacked() ? .5f : .69f);
        float cy = height * (stacked() ? .18f : .31f);
        float scale = Math.min(width * (stacked() ? .76f : .442f), height * .95f) / 717f;
        g.pose().pushPose();
        g.pose().translate(cx - 358.5f * scale, cy - 82 * scale, 0);
        g.pose().scale(scale, scale, 1);
        g.innerBlit(STARTUP, 0, 717, 0, 164, 0, 0, 1, 0, 164f / 264, 1, 1, 1, opacity);
        g.pose().popPose();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (activeView != View.HOME) {
            int left = railX - spacing / 5;
            int y = firstRow - spacing * 2 / 3;
            Component heading = Component.translatable(activeView == View.SERVERS ? "menu.multiplayer" : "menu.singleplayer");
            int headingEnd = panelRight;
            if (pageCount > 1) {
                String index = (page + 1) + "/" + pageCount;
                headingEnd -= 2 * arrowSize + font.width(index) + 4;
                g.drawString(font, index, headingEnd, y - 4, 0xA0A5AB, false);
            }
            float size = Math.min(spacing / 19f, Math.max(1, headingEnd - left - 4) / (float) font.width(heading));
            text(g, heading, left, y, size, 0xFFFFFF);
            g.fill(left, firstRow - 3, panelRight, firstRow - 2, 0xFF555A61);
            g.fill(left, footer - 1, panelRight, footer, 0xFF555A61);
            if (stops.isEmpty()) {
                Component empty = activeView == View.SERVERS
                        ? Component.translatable("appletrain.menu.empty")
                        : Component.translatable(loadingWorlds ? "selectWorld.loading_list" : "appletrain.menu.empty_worlds");
                text(g, empty, left, (firstRow + footer) / 2, Math.min(spacing / 24f,
                        (panelRight - left) / (float) font.width(empty)), 0xB2B7BC);
            }
        }
        for (Button stop : stops) {
            if (stop.active && (minecraft.getLastInputType().isKeyboard() ? stop.isFocused() : stop.isMouseOver(mouseX, mouseY))) {
                selected = stop;
            }
        }
        int target = selected == null ? -1 : stops.indexOf(selected);
        if (target >= 0) {
            wheel.advance(target, frameSeconds, motionEnabled());
        }
        frameSeconds = 0;

        float wheelGap = spacing * .25f;
        int ringGap = Math.round(spacing * .12f);
        int clearTop = Math.round(wheelY() - wheelGap);
        int clearBot = Math.round(wheelY() + wheelGap);
        for (int i = 1; i < stops.size(); i++) {
            int y1 = stops.get(i - 1).getY() + spacing / 2 + ringGap;
            int y2 = stops.get(i).getY() + spacing / 2 - ringGap;
            if (!wheel.ready()) {
                if (y1 < y2) g.fill(railX, y1, railX + 1, y2, 0xFF54585D);
            } else {
                int upperEnd = Math.min(y2, clearTop);
                if (y1 < upperEnd) g.fill(railX, y1, railX + 1, upperEnd, 0xFF54585D);
                int lowerStart = Math.max(y1, clearBot);
                if (lowerStart < y2) g.fill(railX, lowerStart, railX + 1, y2, 0xFF54585D);
            }
        }
    }

    private boolean switchingMenus() {
        return (activeView != View.HOME) != zoomed || (travel > .30f && travel < .68f);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (switchingMenus()) return true;
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (!switchingMenus() && activeView != View.HOME && pageCount > 1 && vertical != 0) {
            changePage(vertical < 0 ? 1 : -1);
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE && zoomed) {
            onClose();
            return true;
        }
        if (switchingMenus()) return true;
        if (activeView != View.HOME && (key == GLFW.GLFW_KEY_PAGE_UP || key == GLFW.GLFW_KEY_PAGE_DOWN)) {
            changePage(key == GLFW.GLFW_KEY_PAGE_UP ? -1 : 1);
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public void onClose() {
        zoomed = false;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return zoomed;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
