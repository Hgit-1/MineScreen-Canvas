package dev.minescreen.client;

import org.lwjgl.glfw.GLFW;

import dev.minescreen.client.web.BrowserSession;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/** Shared mouse and keyboard routing for the editor and host console. */
abstract class PreviewScreen extends ResponsiveMineScreen {
    private EditBox nextField;
    private final PreviewInput input = new PreviewInput();

    protected PreviewScreen(Component title) {
        super(title);
    }

    protected abstract PreviewInput.Pointer previewPointer(double logicalX, double logicalY);

    protected abstract boolean previewAvailable(PreviewInput.Pointer pointer);

    protected final boolean previewFocused() {
        return input.focus() != null;
    }

    protected final void releasePreviewKeyboard() {
        if (previewFocused() && input.focus().target() instanceof BrowserSession browser
                && browser.pointerLockRequested()) {
            browser.cancelPointerLock();
        }
        input.clear();
    }

    @Override
    public void tick() {
        super.tick();
        if (previewFocused() && (!minecraft.isWindowActive() || !previewAvailable(input.focus())
                || ScreenContentManager.session(input.focus().groupId(),
                        input.focus().regionId()) != input.focus().target())) {
            releasePreviewKeyboard();
        }
    }

    private PreviewInput.Pointer pointer(double x, double y) {
        return previewPointer(logicalMouseX(x), logicalMouseY(y));
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        input.move(pointer(mouseX, mouseY));
        super.mouseMoved(mouseX, mouseY);
    }

    protected final void selectField(EditBox field) {
        setFocused(field);
        field.moveCursorToEnd(false);
        field.setHighlightPos(0);
        nextField = field;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        PreviewInput.Pointer pointer = pointer(mouseX, mouseY);
        if (pointer != null) {
            setFocused(null);
            input.press(pointer, button);
            return true;
        }
        releasePreviewKeyboard();
        // ContainerEventHandler puts focus back on a clicked button after its callback runs.
        nextField = null;
        boolean handled = super.mouseClicked(mouseX, mouseY, button);
        if (nextField != null) {
            setFocused(nextField);
            nextField = null;
        } else if (getFocused() != null && !children().contains(getFocused())) {
            setFocused(null);
        }
        return handled;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return input.release(pointer(mouseX, mouseY), button)
                || super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        PreviewInput.Pointer pointer = pointer(mouseX, mouseY);
        if (pointer != null) {
            int modifiers = (hasControlDown() ? GLFW.GLFW_MOD_CONTROL : 0)
                    | (hasShiftDown() ? GLFW.GLFW_MOD_SHIFT : 0)
                    | (hasAltDown() ? GLFW.GLFW_MOD_ALT : 0);
            pointer.target().mouseWheel(pointer.x(), pointer.y(), deltaY, modifiers);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, deltaX, deltaY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!previewFocused()) {
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            releasePreviewKeyboard();
        } else {
            input.keyPress(keyCode, scanCode, modifiers);
        }
        return true;
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        if (!previewFocused()) {
            return super.keyReleased(keyCode, scanCode, modifiers);
        }
        input.keyRelease(keyCode, scanCode, modifiers);
        return true;
    }

    @Override
    public boolean charTyped(char character, int modifiers) {
        if (!previewFocused()) {
            return super.charTyped(character, modifiers);
        }
        input.focus().target().keyTyped(character, modifiers);
        return true;
    }

    /** Called by the KeyboardHandler HEAD mixin so game/mod hotkeys never see host input. */
    boolean interceptBuiltInKeyboardKey(int keyCode, int scanCode, int action, int modifiers) {
        if (!previewFocused()) {
            return false;
        }
        if (action == GLFW.GLFW_RELEASE) {
            return keyReleased(keyCode, scanCode, modifiers);
        }
        if (action == GLFW.GLFW_PRESS || action == GLFW.GLFW_REPEAT) {
            return keyPressed(keyCode, scanCode, modifiers);
        }
        return true;
    }

    /** Unicode companion to {@link #interceptBuiltInKeyboardKey}; handles surrogate pairs. */
    boolean interceptBuiltInKeyboardChar(int codePoint, int modifiers) {
        if (!previewFocused() || !Character.isValidCodePoint(codePoint)) {
            return false;
        }
        for (char character : Character.toChars(codePoint)) {
            charTyped(character, modifiers);
        }
        return true;
    }

    @Override
    public void removed() {
        releasePreviewKeyboard();
        super.removed();
    }
}
