package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.client.gui.RoleNameRenderer;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mike5321.appletrain.state.world.GameState;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

public final class PlayerInteractionScreen extends Screen {
    private static final String PREFIX = "appletrain.gui.interaction.";
    private static final Component HEADER_TITLE = Component.translatable(PREFIX + "header");
    private static final Component DETAIL_HEADER = Component.translatable(PREFIX + "detail_header");
    private static final Component CONTROLS_HINT = Component.translatable(PREFIX + "controls");
    private static final Component HIDDEN_TITLE = Component.translatable(PREFIX + "title", "???");
    private static final Action[] ACTIONS = Action.values();

    private final Player target;
    private final boolean fromHold;
    private final InteractionMotion motion = new InteractionMotion(Util.getMillis(), 0);
    private final PlayerInteractionView view = new PlayerInteractionView(motion);
    private int lastMouseX = Integer.MIN_VALUE;
    private int lastMouseY = Integer.MIN_VALUE;

    public PlayerInteractionScreen(Player target) {
        this(target, false);
    }

    public PlayerInteractionScreen(Player target, boolean fromHold) {
        super(Component.translatable(PREFIX + "title", target.getDisplayName()));
        this.target = target;
        this.fromHold = fromHold;
    }

    public static boolean canInteract(Minecraft client, Player target) {
        Player player = client.player;
        PlayerDownedState local = ClientStateCache.getLocalDowned();
        if (local == null || local.isIncapacitated() || local.isRescuingSomeone() || local.isDraggingSomeone()) {
            return false;
        }
        GameState game = ClientStateCache.getGameState();
        return player != null && player != target && player.isAlive() && !player.isSpectator() && !player.isSleeping()
                && client.level == target.level() && target.isAlive() && !target.isSpectator()
                && !target.getData(ModAttachments.PLAYER_DOWNED).isIncapacitated()
                && !target.isInvisibleTo(player) && player.canInteractWithEntity(target, 0) && player.hasLineOfSight(target)
                && (game == null || game.getFade() <= 0);
    }

    public static void zoom(ViewportEvent.ComputeFov event) {
        if (event.usedConfiguredFov() && Minecraft.getInstance().screen instanceof PlayerInteractionScreen screen) {
            long now = Util.getMillis();
            float t = screen.motion.enter(now, 0, 420) * screen.motion.fade(now, 260);
            event.setFOV(event.getFOV() * (1 - .018 * t));
        }
    }

    public static void renderHoldPreview(GuiGraphics graphics, Player target, float progress) {
        Player viewer = ClientStateCache.getLocalPlayer();
        Component targetLabel = viewer != null && RoleNameRenderer.hasEnoughLight(viewer)
                ? Component.translatable(PREFIX + "title", target.getDisplayName())
                : HIDDEN_TITLE;
        Component holdHint = Component.translatable(PREFIX + "hold_hint",
                ClientStateCache.REVIVE_KEY.getTranslatedKeyMessage());
        PlayerInteractionView.renderHoldPreview(graphics, HEADER_TITLE, targetLabel, holdHint, progress);
    }

    public int blurRadius() {
        if (minecraft == null) {
            return 0;
        }
        float focus = motion.focus(Util.getMillis());
        return Math.round(focus * Math.clamp(minecraft.getWindow().getWidth() * .0058f, 3, 9));
    }

    @Override
    public @NotNull Component getTitle() {
        Player viewer = ClientStateCache.getLocalPlayer();
        return viewer != null && RoleNameRenderer.hasEnoughLight(viewer)
                ? super.getTitle() : HIDDEN_TITLE;
    }

    private @Nullable String resolveBadge() {
        Player viewer = ClientStateCache.getLocalPlayer();
        GameState game = ClientStateCache.getGameState();
        if (viewer == null || !RoleNameRenderer.hasEnoughLight(viewer) || game == null || !game.isRunning()
                || ClientStateCache.story.getBoolean("finished")) {
            return null;
        }
        String badge = ClientStateCache.story.getCompound("badges").getString(target.getStringUUID());
        return badge.isBlank() ? null : badge;
    }

    @Override
    public void tick() {
        if (minecraft == null) {
            return;
        }
        long now = Util.getMillis();
        if (motion.finished(now)) {
            minecraft.setScreen(null);
            return;
        }
        GameState game = ClientStateCache.getGameState();
        Player player = minecraft.player;
        if ((game != null && game.getFade() > 0) || player == null || !player.isAlive()
                || ClientStateCache.isLocalPlayerDowned()) {
            minecraft.setScreen(null);
            return;
        }
        if (!canInteract(minecraft, target)) {
            motion.close(now);
        }
    }

    @Override
    public void removed() {
        view.release();
    }

    @Override
    public void onClose() {
        motion.close(Util.getMillis());
    }

    private void select(Action action) {
        if (minecraft == null || motion.closing()) {
            return;
        }
        if (!canInteract(minecraft, target)) {
            onClose();
            return;
        }
        // Future actions use this screen's target, never the current crosshair hit.
        motion.showFeedback(Util.getMillis(), Component.translatable(PREFIX + "unavailable", action.label));
    }

    private void moveSelection(int delta) {
        int next = Math.floorMod(motion.selected + delta, ACTIONS.length);
        motion.select(Util.getMillis(), next);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (motion.closing()) {
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            onClose();
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            int index = view.hit(mouseX, mouseY, ACTIONS.length);
            if (index >= 0) {
                motion.select(Util.getMillis(), index);
                select(ACTIONS[index]);
                return true;
            }
            if (!view.inPanel(mouseX, mouseY)) {
                onClose();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (motion.closing()) {
            return true;
        }
        if (scrollY > 0) {
            moveSelection(-1);
            return true;
        }
        if (scrollY < 0) {
            moveSelection(1);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (motion.closing()) {
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_UP || keyCode == GLFW.GLFW_KEY_W) {
            moveSelection(-1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_DOWN || keyCode == GLFW.GLFW_KEY_S) {
            moveSelection(1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER || keyCode == GLFW.GLFW_KEY_SPACE) {
            select(ACTIONS[motion.selected]);
            return true;
        }
        int shortcut = shortcutIndex(keyCode);
        if (shortcut >= 0 && shortcut < ACTIONS.length) {
            motion.select(Util.getMillis(), shortcut);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private static int shortcutIndex(int keyCode) {
        if (keyCode >= GLFW.GLFW_KEY_1 && keyCode <= GLFW.GLFW_KEY_9) {
            return keyCode - GLFW.GLFW_KEY_1;
        }
        if (keyCode >= GLFW.GLFW_KEY_KP_1 && keyCode <= GLFW.GLFW_KEY_KP_9) {
            return keyCode - GLFW.GLFW_KEY_KP_1;
        }
        return -1;
    }

    @Override
    public void render(@NotNull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        long now = Util.getMillis();
        if (mouseX != lastMouseX || mouseY != lastMouseY) {
            if (lastMouseX != Integer.MIN_VALUE) {
                int hovered = view.hit(mouseX, mouseY, ACTIONS.length);
                if (hovered >= 0) {
                    motion.select(now, hovered);
                }
            }
            lastMouseX = mouseX;
            lastMouseY = mouseY;
        }
        graphics.flush();
        renderBlurredBackground(partialTick);
        RenderSystem.enableDepthTest();
        view.render(graphics, now, fromHold, HEADER_TITLE, getTitle(), resolveBadge(),
                ACTIONS, DETAIL_HEADER, CONTROLS_HINT);
    }

    @Override
    public void renderBackground(@NotNull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    enum Action {
        GIFT("gift"),
        TRADE("trade"),
        COMMISSION("commission"),
        VIEW("view");

        private final Component label;
        private final Component description;

        Action(String id) {
            this.label = Component.translatable(PREFIX + id);
            this.description = Component.translatable(PREFIX + id + ".desc");
        }

        Component label() {
            return label;
        }

        Component description() {
            return description;
        }
    }
}
