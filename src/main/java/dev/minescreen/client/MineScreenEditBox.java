package dev.minescreen.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** EditBox with its high-contrast frame, text, selection and caret in the same widget pass. */
public final class MineScreenEditBox extends EditBox {
    /** MineScreen sources include long Windows paths and signed URLs; vanilla defaults to 32. */
    public static final int DEFAULT_MAX_LENGTH = 65_535;

    public MineScreenEditBox(Font font, int x, int y, int width, int height, Component message) {
        super(font, x, y, width, height, message);
        // Set this before any screen calls setValue(). Individual password/id fields lower the
        // limit before assigning their value. This prevents EditBox's vanilla 32-character default
        // from destructively truncating an already-saved path while a screen is being initialized.
        setMaxLength(DEFAULT_MAX_LENGTH);
        // Keep EditBox's native 4px horizontal padding and vertical centering. The earlier
        // borderless implementation removed both and pinned text/caret to the upper-left edge.
        setBordered(true);
        setTextColor(0xFFEAF3FF);
        setTextColorUneditable(0xFF9AA9BA);
    }

    private EditBox passwordView;
    private int selectionAnchor;
    private boolean invalid;

    void setInvalid(boolean invalid) {
        this.invalid = invalid;
    }

    public MineScreenEditBox maskPassword() {
        // Modern UI can bypass EditBox's formatter and draw the underlying string. Keep the
        // editing model private and give the renderer a field containing only mask glyphs.
        setMaxLength(256);
        passwordView = new EditBox(net.minecraft.client.Minecraft.getInstance().font,
                getX(), getY(), getWidth(), getHeight(), getMessage());
        passwordView.setMaxLength(256);
        passwordView.setTextColor(0xFFEAF3FF);
        return this;
    }

    @Override
    protected net.minecraft.network.chat.MutableComponent createNarrationMessage() {
        return passwordView != null ? getMessage().copy() : super.createNarrationMessage();
    }

    @Override
    public void setHighlightPos(int position) {
        super.setHighlightPos(position);
        selectionAnchor = Math.clamp(position, 0, getValue().length());
    }

    private void syncPasswordView() {
        passwordView.setPosition(getX(), getY());
        passwordView.setWidth(getWidth());
        int length = getValue().length();
        if (passwordView.getValue().length() != length) passwordView.setValue("*".repeat(length));
        if (passwordView.isFocused() != isFocused()) passwordView.setFocused(isFocused());
        passwordView.setHighlightPos(selectionAnchor);
        passwordView.setCursorPosition(getCursorPosition());
    }

    @Override
    public void onClick(double mouseX, double mouseY) {
        if (passwordView == null) {
            super.onClick(mouseX, mouseY);
            return;
        }
        syncPasswordView();
        passwordView.onClick(mouseX, mouseY);
        moveCursorTo(passwordView.getCursorPosition(), Screen.hasShiftDown());
    }

    /** Guidance stays visibly secondary; yellow is reserved for actual warnings and countdowns. */
    @Override
    public void setHint(Component hint) {
        super.setHint(hint == null ? null
                : hint.copy().withStyle(style -> style.withColor(0xFF8290A0)));
    }

    @Override
    public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int border = invalid ? 0xFFFF7878 : isFocused() ? 0xFFFFD43B : isHovered() ? 0xFF71869D : 0xFF43546A;
        if (passwordView == null) {
            super.renderWidget(graphics, mouseX, mouseY, partialTick);
        } else {
            syncPasswordView();
            passwordView.renderWidget(graphics, mouseX, mouseY, partialTick);
        }
        // Recolor only the outermost pixel after the native field has drawn. Background, text,
        // selection and caret remain one EditBox pass and keep their correct shared geometry.
        int left = getX();
        int top = getY();
        int right = left + getWidth();
        int bottom = top + getHeight();
        graphics.fill(left, top, right, top + 1, border);
        graphics.fill(left, bottom - 1, right, bottom, border);
        graphics.fill(left, top + 1, left + 1, bottom - 1, border);
        graphics.fill(right - 1, top + 1, right, bottom - 1, border);
    }
}
