package dev.minescreen.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** High-contrast panel button whose frame and text are emitted in one widget render call. */
public final class MineScreenButton extends Button {
    private boolean primary;
    private boolean selected;

    MineScreenButton primary() {
        primary = true;
        return this;
    }

    void setSelected(boolean selected) {
        this.selected = selected;
    }

    private MineScreenButton(int x, int y, int width, int height, Component message,
            OnPress onPress) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
    }

    public static MineScreenButton create(Component message, OnPress onPress,
            int x, int y, int width, int height) {
        return new MineScreenButton(x, y, width, height, message, onPress);
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int left = getX();
        int top = getY();
        int right = left + getWidth();
        int bottom = top + getHeight();
        boolean highlight = active && (isHovered() || isFocused());
        int border = selected || highlight || primary && active ? 0xFFFFD43B
                : active ? 0xFF52667D : 0xFF354456;
        int background = primary && active ? highlight ? 0xFFFFE689 : 0xFFFFD43B
                : selected ? 0xFF403824 : highlight ? 0xFF31475C : active ? 0xFF263646 : 0xFF1D2733;
        graphics.fill(left, top, right, bottom, border);
        graphics.fill(left + 1, top + 1, right - 1, bottom - 1, background);
        int color = primary && active ? 0xFF171D25 : selected ? 0xFFFFD43B
                : active ? 0xFFF4F8FC : 0xFF9AA9BA;
        var font = Minecraft.getInstance().font;
        Component label = getMessage();
        if (font.width(label) > getWidth() - 6) {
            label = Component.literal(font.plainSubstrByWidth(label.getString(),
                    Math.max(0, getWidth() - 6 - font.width("…"))) + "…");
        }
        graphics.drawString(font, label, left + (getWidth() - font.width(label)) / 2,
                top + (getHeight() - font.lineHeight) / 2, color, false);
    }
}
