package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.network.DialTelephonePayload;
import com.mike5321.appletrain.network.OpenTelephonePayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.CommonComponents;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

public final class TelephoneScreen extends Screen {
    private static final int PAGE_SIZE = 4;
    private static final int GOLD = 0xFFE8C374;
    private final OpenTelephonePayload phone;
    private EditBox target;
    private Button dial;
    private int page;
    private int left;
    private int top;

    public TelephoneScreen(OpenTelephonePayload phone) {
        super(Component.translatable("appletrain.telephone.title", phone.number()));
        this.phone = phone;
    }

    @Override
    protected void init() {
        left = width / 2 - 126;
        top = height / 2 - 100;
        Component hint = Component.translatable("appletrain.telephone.hint");
        target = addRenderableWidget(new EditBox(font, left + 12, top + 28, 228, 20, target, hint));
        target.setMaxLength(DialTelephonePayload.MAX_LENGTH);
        target.setTextColor(GOLD);
        setInitialFocus(target);

        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "@", "0", "<-"};
        for (int i = 0; i < keys.length; i++) {
            String key = keys[i];
            button(Component.literal(key), 12 + (i % 3) * 37, 60 + (i / 3) * 24, 35, b -> {
                if (key.equals("<-")) {
                    target.deleteChars(-1);
                } else {
                    target.insertText(key);
                }
            });
        }

        int start = page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && i + start < phone.directory().size(); i++) {
            String number = phone.directory().get(i + start).toString();
            button(Component.literal("# " + number), 136, 70 + i * 22, 104, b -> {
                target.setValue(number);
            });
        }
        if (phone.directory().size() > PAGE_SIZE) {
            button(Component.literal("<"), 136, 166, 25, b -> {
                page--;
                rebuildWidgets();
            }).active = page > 0;
            button(Component.literal(">"), 215, 166, 25, b -> {
                page++;
                rebuildWidgets();
            }).active = start + PAGE_SIZE < phone.directory().size();
        }
        dial = button(Component.translatable("appletrain.telephone.dial"), 12, 166, 65, b -> dial());
        button(CommonComponents.GUI_CANCEL, 79, 166, 42, b -> onClose());
        target.setResponder(this::updateInput);
        updateInput(target.getValue());
    }

    private void updateInput(String value) {
        target.setSuggestion(value.isEmpty() ? "  " + target.getMessage().getString() : null);
        dial.active = !value.isBlank() && !value.equals("@");
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        boolean handled = super.mouseClicked(x, y, button);
        // ContainerEventHandler focuses the clicked button after its onPress callback.
        // Keep the field ready for typing after using the keypad or choosing an extension.
        if (handled) {
            setFocused(target);
        }
        return handled;
    }

    private Button button(Component label, int x, int y, int w, Button.OnPress press) {
        return addRenderableWidget(Button.builder(label, press).bounds(left + x, top + y, w, 20).build());
    }

    private void dial() {
        if (dial.active) {
            PacketDistributor.sendToServer(new DialTelephonePayload(phone.number(), target.getValue().strip()));
            onClose();
        }
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (target.isFocused() && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            dial();
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderTransparentBackground(graphics);
        graphics.fill(left, top, left + 252, top + 200, 0xFF241317);
        graphics.renderOutline(left + 2, top + 2, 248, 196, GOLD);
        graphics.fillGradient(left + 4, top + 4, left + 248, top + 196, 0xFF6E2827, 0xFF32161A);
        graphics.fill(left + 128, top + 58, left + 129, top + 186, 0xFFAA733E);
        graphics.drawCenteredString(font, title, left + 126, top + 12, GOLD);
        graphics.drawCenteredString(font, Component.translatable("appletrain.telephone.directory"), left + 188, top + 56, GOLD);
        if (phone.directory().isEmpty()) {
            graphics.drawCenteredString(font, Component.translatable("appletrain.telephone.empty"), left + 188, top + 104, 0xFFCFAE9B);
        } else if (phone.directory().size() > PAGE_SIZE) {
            graphics.drawCenteredString(font, (page + 1) + "/" + Math.ceilDiv(phone.directory().size(), PAGE_SIZE),
                    left + 188, top + 172, GOLD);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
