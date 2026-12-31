package com.mike5321.appletrain.client.event;

import com.mike5321.appletrain.client.downed.DownedClientController;
import com.mike5321.appletrain.client.screen.PlayerInteractionScreen;
import com.mike5321.appletrain.client.state.ClientStateCache;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.neoforge.client.event.InputEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

public final class PlayerInteractionInput {
    // Share the existing F binding so remapping it also moves the interaction menu.
    private static final KeyMapping KEY = ClientStateCache.REVIVE_KEY;
    private static final int HOLD_TICKS = 10;
    private static @Nullable Player heldTarget;
    private static int heldTicks;

    private PlayerInteractionInput() {
    }

    // Only a fresh press can acquire a target. Key repeats must not reopen the menu.
    static void onKey(InputEvent.Key event) {
        if (event.getAction() == GLFW.GLFW_PRESS && KEY.matches(event.getKey(), event.getScanCode())) {
            beginHold();
        }
    }

    static void onMouseButton(InputEvent.MouseButton.Post event) {
        if (event.getAction() == GLFW.GLFW_PRESS && KEY.matchesMouse(event.getButton())) {
            beginHold();
        }
    }

    private static void beginHold() {
        heldTarget = aimedPlayer(Minecraft.getInstance());
        heldTicks = 0;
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
        return heldTarget != null && mapping == Minecraft.getInstance().options.keySwapOffhand
                && KEY.isDown() && KEY.getKey().equals(mapping.getKey());
    }

    static void tick(Minecraft client) {
        if (heldTarget == null) {
            return;
        }
        if (heldTarget != aimedPlayer(client)) {
            reset();
        } else if (++heldTicks >= HOLD_TICKS) {
            Player target = heldTarget;
            reset();
            client.setScreen(new PlayerInteractionScreen(target));
        }
    }

    static void reset() {
        heldTarget = null;
        heldTicks = 0;
    }
}
