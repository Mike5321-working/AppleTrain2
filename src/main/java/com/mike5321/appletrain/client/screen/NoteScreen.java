package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.network.NoteEditPayload;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerNoteState;
import com.mojang.blaze3d.platform.Lighting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.font.TextFieldHelper;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.CommonColors;
import net.minecraft.world.item.DyeColor;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

import java.util.Arrays;

/**
 * 4-line note editing screen opened when sneak-using a Note item.
 */
public class NoteScreen extends Screen {
    private static final ResourceLocation NOTE_SPRITE = AppleTrainMod.id("gui/note");

    private final String[] lines = new String[]{"", "", "", ""};
    private int currentRow = 0;
    private @Nullable TextFieldHelper textFieldHelper;

    public NoteScreen() {
        super(Component.literal("Edit Note"));
    }

    @Override
    protected void init() {
        this.addRenderableWidget(
                Button.builder(Component.translatable("appletrain.gui.reset"), button -> this.resetEditing())
                        .bounds(this.width / 2 - 100, this.height / 4 + 144, 98, 20)
                        .build()
        );
        this.addRenderableWidget(
                Button.builder(CommonComponents.GUI_DONE, button -> this.finishEditing())
                        .bounds(this.width / 2 + 2, this.height / 4 + 144, 98, 20)
                        .build()
        );

        if (this.minecraft == null) {
            return;
        }
        this.textFieldHelper = new TextFieldHelper(
                () -> this.lines[this.currentRow],
                this::setCurrentRowMessage,
                TextFieldHelper.createClipboardGetter(this.minecraft),
                TextFieldHelper.createClipboardSetter(this.minecraft),
                string -> this.minecraft.font.width(string) <= 90
        );
        if (this.minecraft.player != null) {
            PlayerNoteState noteState = this.minecraft.player.getData(ModAttachments.PLAYER_NOTE);
            System.arraycopy(noteState.text, 0, this.lines, 0, Math.min(noteState.text.length, this.lines.length));
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.textFieldHelper == null) {
            return false;
        }
        if (keyCode == GLFW.GLFW_KEY_UP) {
            this.currentRow = (this.currentRow - 1) & 3;
            this.textFieldHelper.setCursorToEnd();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_DOWN || keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            this.currentRow = (this.currentRow + 1) & 3;
            this.textFieldHelper.setCursorToEnd();
            return true;
        }
        return this.textFieldHelper.keyPressed(keyCode) || super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (this.textFieldHelper != null) {
            this.textFieldHelper.charTyped(codePoint);
        }
        return true;
    }

    @Override
    public void render(@NotNull GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.render(guiGraphics, mouseX, mouseY, partialTick);
        Lighting.setupForFlatItems();
        guiGraphics.drawCenteredString(this.font, this.title, this.width / 2, 40, 0xFFFFFF);
        this.renderNoteCard(guiGraphics);
        Lighting.setupFor3DItems();
    }

    @Override
    public void renderBackground(@NotNull GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        this.renderTransparentBackground(guiGraphics);
    }

    @Override
    public void onClose() {
        this.finishEditing();
    }

    @Override
    public void removed() {
        PacketDistributor.sendToServer(new NoteEditPayload(this.lines[0], this.lines[1], this.lines[2], this.lines[3]));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    protected Vector3f getTextScale() {
        return new Vector3f(0.9765628F, 0.9765628F, 0.9765628F);
    }

    private void renderNoteCard(@NotNull GuiGraphics guiGraphics) {
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate((float) this.width / 2.0F, 90.0F, 50.0F);
        this.renderNoteText(guiGraphics);
        guiGraphics.pose().popPose();
    }

    private void renderNoteText(@NotNull GuiGraphics guiGraphics) {
        if (this.minecraft == null || this.minecraft.player == null || this.textFieldHelper == null) {
            return;
        }
        guiGraphics.pose().translate(0.0F, 0.0F, 4.0F);
        Vector3f scaleVec = this.getTextScale();
        guiGraphics.pose().scale(scaleVec.x(), scaleVec.y(), scaleVec.z());

        guiGraphics.pose().pushPose();
        float spriteScale = 8f;
        guiGraphics.pose().scale(spriteScale, spriteScale, spriteScale);
        guiGraphics.pose().translate(-8f, -4f, 0f);
        guiGraphics.blitSprite(NOTE_SPRITE, 0, 0, 16, 16);
        guiGraphics.pose().popPose();

        guiGraphics.pose().translate(0f, 45f, 0f);
        int textColor = DyeColor.BLACK.getTextColor();
        boolean blinkOn = (this.minecraft.player.tickCount / 6) % 2 == 0;
        int cursorPos = this.textFieldHelper.getCursorPos();
        int selectionPos = this.textFieldHelper.getSelectionPos();
        int halfHeight = 4 * 10 / 2;
        int activeLineY = this.currentRow * 10 - halfHeight;

        for (int row = 0; row < this.lines.length; row++) {
            String line = this.lines[row];
            if (line == null) {
                continue;
            }
            if (this.font.isBidirectional()) {
                line = this.font.bidirectionalShaping(line);
            }
            int drawX = -this.font.width(line) / 2;
            guiGraphics.drawString(this.font, line, drawX, row * 10 - halfHeight, textColor, false);
            if (row == this.currentRow && cursorPos >= 0 && blinkOn && cursorPos >= line.length()) {
                int caretX = this.font.width(line.substring(0, Math.min(cursorPos, line.length()))) - this.font.width(line) / 2;
                guiGraphics.drawString(this.font, "_", caretX, activeLineY, textColor, false);
            }
        }

        String activeLine = this.lines[this.currentRow];
        if (activeLine != null && cursorPos >= 0) {
            int clampedCursor = Math.min(cursorPos, activeLine.length());
            int caretX = this.font.width(activeLine.substring(0, clampedCursor)) - this.font.width(activeLine) / 2;
            if (blinkOn && cursorPos < activeLine.length()) {
                guiGraphics.fill(caretX, activeLineY - 1, caretX + 1, activeLineY + 10, CommonColors.BLACK | textColor);
            }
            if (selectionPos != cursorPos) {
                int start = Math.min(cursorPos, selectionPos);
                int end = Math.max(cursorPos, selectionPos);
                int clampedStart = Math.min(start, activeLine.length());
                int clampedEnd = Math.min(end, activeLine.length());
                int selX1 = this.font.width(activeLine.substring(0, clampedStart)) - this.font.width(activeLine) / 2;
                int selX2 = this.font.width(activeLine.substring(0, clampedEnd)) - this.font.width(activeLine) / 2;
                guiGraphics.fill(RenderType.guiTextHighlight(), Math.min(selX1, selX2), activeLineY, Math.max(selX1, selX2), activeLineY + 10, CommonColors.BLUE);
            }
        }
    }

    private void setCurrentRowMessage(String message) {
        this.lines[this.currentRow] = message;
        if (this.minecraft != null && this.minecraft.player != null) {
            this.minecraft.player.getData(ModAttachments.PLAYER_NOTE).setNote(this.lines[0], this.lines[1], this.lines[2], this.lines[3]);
        }
    }

    private void resetEditing() {
        Arrays.fill(this.lines, "");
        if (this.minecraft != null && this.minecraft.player != null) {
            this.minecraft.player.getData(ModAttachments.PLAYER_NOTE).setNote(this.lines[0], this.lines[1], this.lines[2], this.lines[3]);
        }
    }

    private void finishEditing() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(null);
        }
    }
}
