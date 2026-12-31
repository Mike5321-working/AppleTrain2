package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.client.gui.RoleNameRenderer;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.NotNull;
import org.lwjgl.glfw.GLFW;

public final class PlayerInteractionScreen extends Screen {
    private static final int WIDTH = 228;
    private static final int HEIGHT = 164;
    private static final int WHITE = 0xFFFFFFFF;
    private static final String PREFIX = "appletrain.gui.interaction.";
    private static final Component HIDDEN_TITLE = Component.translatable(PREFIX + "title", "???");

    private final Player target;
    private Component feedback = Component.translatable(PREFIX + "controls");

    public PlayerInteractionScreen(Player target) {
        super(Component.translatable(PREFIX + "title", target.getDisplayName()));
        this.target = target;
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

    @Override
    public @NotNull Component getTitle() {
        Player viewer = ClientStateCache.getLocalPlayer();
        return viewer != null && RoleNameRenderer.hasEnoughLight(viewer)
                ? super.getTitle() : HIDDEN_TITLE;
    }

    @Override
    protected void init() {
        for (Action action : Action.values()) {
            addRenderableWidget(new ActionButton(action));
        }
    }

    @Override
    public void tick() {
        if (minecraft != null && !canInteract(minecraft, target)) {
            onClose();
        }
    }

    private void select(Action action) {
        if (minecraft == null) {
            return;
        }
        if (!canInteract(minecraft, target)) {
            onClose();
            return;
        }
        // Future actions use this screen's target, never the current crosshair hit.
        feedback = Component.translatable(PREFIX + "unavailable", action.label);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        for (GuiEventListener child : children()) {
            if (child instanceof ActionButton button && button.action.key == keyCode) {
                setFocused(button);
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void renderBackground(@NotNull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int x = width / 2;
        int y = height / 2;
        graphics.fill(x - WIDTH / 2, y - HEIGHT / 2, x + WIDTH / 2, y + HEIGHT / 2, 0xFF171717);
        graphics.renderOutline(x - WIDTH / 2, y - HEIGHT / 2, WIDTH, HEIGHT, 0xFFBBBBBB);
        drawLine(graphics, getTitle(), y - 71, WHITE);
        drawLine(graphics, feedback, y + 63, 0xFFCCCCCC);
        drawArrows(graphics, x, y);
    }

    private void drawLine(GuiGraphics graphics, Component text, int y, int color) {
        int maxWidth = WIDTH - 20;
        if (font.width(text) > maxWidth) {
            text = Component.literal(font.plainSubstrByWidth(text.getString(), maxWidth - font.width("…")) + "…");
        }
        graphics.drawCenteredString(font, text, width / 2, y, color);
    }

    private static void drawArrows(GuiGraphics graphics, int x, int y) {
        graphics.fill(x - 2, y - 3, x + 3, y + 4, WHITE);
        graphics.fill(x - 3, y - 2, x + 4, y + 3, WHITE);
        for (int side = -1; side <= 1; side += 2) {
            graphics.hLine(x + side * 8, x + side * 31, y, WHITE);
            graphics.vLine(x, y + side * 7, y + side * 26, WHITE);
            for (int i = 0; i <= 4; i++) {
                int tipX = x + side * (31 - i);
                int tipY = y + side * (25 - i);
                graphics.fill(tipX, y - i, tipX + 1, y + i + 1, WHITE);
                graphics.fill(x - i, tipY, x + i + 1, tipY + 1, WHITE);
            }
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private enum Action {
        GIFT("gift", GLFW.GLFW_KEY_UP, 0, -42),
        TRADE("trade", GLFW.GLFW_KEY_LEFT, -70, 0),
        COMMISSION("commission", GLFW.GLFW_KEY_RIGHT, 70, 0),
        VIEW("view", GLFW.GLFW_KEY_DOWN, 0, 42);

        final Component label;
        final int key;
        final int x;
        final int y;

        Action(String id, int key, int x, int y) {
            this.label = Component.translatable(PREFIX + id);
            this.key = key;
            this.x = x;
            this.y = y;
        }
    }

    private final class ActionButton extends Button {
        private final Action action;

        ActionButton(Action action) {
            super(PlayerInteractionScreen.this.width / 2 + action.x - 32, PlayerInteractionScreen.this.height / 2 + action.y - 11,
                    64, 22, action.label, button -> select(action), DEFAULT_NARRATION);
            this.action = action;
        }

        @Override
        protected void renderWidget(@NotNull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            boolean highlighted = isHoveredOrFocused();
            graphics.fill(getX(), getY(), getRight(), getBottom(), highlighted ? 0xFF505050 : 0xFF282828);
            graphics.renderOutline(getX(), getY(), getWidth(), getHeight(), highlighted ? WHITE : 0xFF999999);
            renderString(graphics, font, WHITE);
        }
    }
}
