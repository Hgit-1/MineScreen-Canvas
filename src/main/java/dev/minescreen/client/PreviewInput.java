package dev.minescreen.client;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** One focus owner per console. A drag cannot cross into another session or region. */
final class PreviewInput {
    record Pointer(UUID groupId, int regionId, ScreenInputTarget target, int x, int y) {
        boolean sameSurface(Pointer other) {
            return other != null && other.target == target && other.regionId == regionId
                    && groupId.equals(other.groupId);
        }
    }

    private record Key(int scanCode, int modifiers) {
    }

    private final Set<Integer> buttons = new HashSet<>();
    private final Map<Integer, Key> keys = new HashMap<>();
    private Pointer focus;

    Pointer focus() {
        return focus;
    }

    void move(Pointer pointer) {
        if (pointer == null || (!buttons.isEmpty() && !pointer.sameSurface(focus))) {
            return;
        }
        if (pointer.sameSurface(focus)) {
            focus = pointer;
        }
        pointer.target.mouseMove(pointer.x, pointer.y);
    }

    void press(Pointer pointer, int button) {
        if (!pointer.sameSurface(focus)) {
            if (!buttons.isEmpty()) {
                return;
            }
            clear();
            focus = pointer;
            pointer.target.focus(true);
        }
        move(pointer);
        if (buttons.add(button)) {
            pointer.target.mousePress(pointer.x, pointer.y, button);
        }
    }

    boolean release(Pointer pointer, int button) {
        if (!buttons.remove(button)) {
            return false;
        }
        if (focus.sameSurface(pointer)) {
            focus = pointer;
        }
        focus.target.mouseRelease(focus.x, focus.y, button);
        return true;
    }

    void keyPress(int key, int scanCode, int modifiers) {
        keys.putIfAbsent(key, new Key(scanCode, modifiers));
        focus.target.keyPress(key, scanCode, modifiers);
    }

    void keyRelease(int key, int scanCode, int modifiers) {
        if (keys.remove(key) != null) {
            focus.target.keyRelease(key, scanCode, modifiers);
        }
    }

    void clear() {
        if (focus == null) {
            return;
        }
        for (int button : buttons) {
            focus.target.mouseRelease(focus.x, focus.y, button);
        }
        buttons.clear();
        keys.forEach((code, key) -> focus.target.keyRelease(code, key.scanCode, key.modifiers));
        keys.clear();
        focus.target.focus(false);
        focus = null;
    }
}
