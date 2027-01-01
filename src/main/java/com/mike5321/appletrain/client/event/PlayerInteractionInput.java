package com.mike5321.appletrain.client.event;

import com.mike5321.appletrain.client.downed.DownedClientController;
import com.mike5321.appletrain.client.screen.PlayerInteractionScreen;
import com.mike5321.appletrain.client.shove.ShoveClientController;
import com.mike5321.appletrain.client.state.ClientStateCache;
import net.minecraft.Util;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.neoforge.client.event.InputEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

public final class PlayerInteractionInput {
    // Share the existing F binding so remapping it also moves both tap-F shove and hold-F interaction menu.
    private static final KeyMapping KEY = ClientStateCache.REVIVE_KEY;
    private static final int HOLD_TICKS = 10;
    // Delay the hold-menu preview slightly so quick tap-F shoves do not flash the hold bar.
    private static final long PREVIEW_DELAY_MS = 140L;
    private static final float HOLD_DURATION_MS = HOLD_TICKS * 50f;
    private static @Nullable Player heldTarget;
    private static @Nullable Player tapShoveTarget;
    private static boolean pressActive;
    private static boolean openedInteractionMenu;
    private static int heldTicks;
    private static long holdStartMs;

    private PlayerInteractionInput() {
    }

    // Fresh press arms both tap-F shove (on quick release) and hold-F interaction menu (after HOLD_TICKS).
    static void onKey(InputEvent.Key event) {
        if (!KEY.matches(event.getKey(), event.getScanCode())) {
            return;
        }
        if (event.getAction() == GLFW.GLFW_PRESS) {
            beginPress();
        } else if (event.getAction() == GLFW.GLFW_RELEASE) {
            endPress();
        }
    }

    static void onMouseButton(InputEvent.MouseButton.Post event) {
        if (!KEY.matchesMouse(event.getButton())) {
            return;
        }
        if (event.getAction() == GLFW.GLFW_PRESS) {
            beginPress();
        } else if (event.getAction() == GLFW.GLFW_RELEASE) {
            endPress();
        }
    }

    private static void beginPress() {
        Minecraft client = Minecraft.getInstance();
        pressActive = true;
        openedInteractionMenu = false;
        heldTicks = 0;
        heldTarget = aimedPlayer(client);
        tapShoveTarget = ShoveClientController.findShoveTarget(client);
        holdStartMs = heldTarget != null ? Util.getMillis() : 0L;
    }

    private static void endPress() {
        if (!pressActive) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        boolean wasTap = !openedInteractionMenu
                && heldTicks < HOLD_TICKS
                && DownedClientController.getHoveredDownedTarget() == null;
        Player candidate = tapShoveTarget;
        reset();
        if (wasTap && client.screen == null && client.getOverlay() == null && !client.isPaused()) {
            ShoveClientController.tryTriggerShove(client, candidate);
        }
    }

    private static @Nullable Player aimedPlayer(Minecraft client) {
        if (client.screen != null || client.getOverlay() != null || client.isPaused() || !client.isWindowActive()
                || !KEY.isDown() || DownedClientController.getHoveredDownedTarget() != null
                || !(client.hitResult instanceof EntityHitResult hit)
                || !(hit.getEntity() instanceof Player target) || !PlayerInteractionScreen.canInteract(client, target)) {
            return null;
        }
        return target;
    }

    public static boolean shouldDeferSwap(KeyMapping mapping) {
        return (heldTarget != null || tapShoveTarget != null)
                && mapping == Minecraft.getInstance().options.keySwapOffhand
                && KEY.isDown() && KEY.getKey().equals(mapping.getKey());
    }

    static void renderHoldPreview(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Player target = heldTarget;
        if (target == null || holdStartMs <= 0L) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        if (client.screen != null || client.options.hideGui || client.isPaused() || !KEY.isDown()) {
            return;
        }
        float elapsed = Util.getMillis() - holdStartMs - PREVIEW_DELAY_MS;
        if (elapsed <= 0f) {
            return;
        }
        float progress = Mth.clamp(elapsed / (HOLD_DURATION_MS - PREVIEW_DELAY_MS), 0f, 1f);
        PlayerInteractionScreen.renderHoldPreview(graphics, target, progress);
    }

    static void tick(Minecraft client) {
        if (!pressActive) {
            return;
        }
        if (client.screen != null || !KEY.isDown()) {
            if (heldTarget != null && !KEY.isDown()) {
                heldTarget = null;
                holdStartMs = 0L;
            }
            return;
        }
        if (heldTarget == null) {
            heldTicks++;
            return;
        }
        if (heldTarget != aimedPlayer(client)) {
            heldTarget = null;
            holdStartMs = 0L;
        } else if (++heldTicks >= HOLD_TICKS) {
            Player target = heldTarget;
            openedInteractionMenu = true;
            heldTarget = null;
            tapShoveTarget = null;
            holdStartMs = 0L;
            client.setScreen(new PlayerInteractionScreen(target, true));
        }
    }

    static void reset() {
        heldTarget = null;
        tapShoveTarget = null;
        pressActive = false;
        openedInteractionMenu = false;
        heldTicks = 0;
        holdStartMs = 0L;
    }
}
