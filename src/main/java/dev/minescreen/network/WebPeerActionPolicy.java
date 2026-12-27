package dev.minescreen.network;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.function.Predicate;

/** Dependency-light validation for server-routed WEB peer commands and input events. */
public final class WebPeerActionPolicy {
    public static final int MAX_ACTION_BYTES = 8_192;

    public static final int MESSAGE_COMMAND = 3;
    public static final int MESSAGE_INPUT = 4;

    public static final int COMMAND_NAVIGATE = 1;
    public static final int COMMAND_BACK = 2;
    public static final int COMMAND_FORWARD = 3;
    public static final int COMMAND_RELOAD = 4;
    public static final int COMMAND_OPEN_TAB = 5;
    public static final int COMMAND_ACTIVATE_TAB = 6;
    public static final int COMMAND_CLOSE_TAB = 7;
    public static final int COMMAND_SET_SPLIT_LAYOUT = 8;

    public static final int INPUT_FOCUS = 1;
    public static final int INPUT_MOUSE_MOVE = 2;
    public static final int INPUT_MOUSE_PRESS = 3;
    public static final int INPUT_MOUSE_RELEASE = 4;
    public static final int INPUT_MOUSE_WHEEL = 5;
    public static final int INPUT_KEY_PRESS = 6;
    public static final int INPUT_KEY_RELEASE = 7;
    public static final int INPUT_KEY_TYPED = 8;
    public static final int INPUT_CANCEL_POINTER_LOCK = 9;

    private static final int MAX_COORDINATE = 8_192;
    private static final int MAX_BUTTON = 15;
    private static final int MAX_KEY_CODE = 1_048_576;
    private static final int MAX_TAB_INDEX = 15;

    private WebPeerActionPolicy() {
    }

    public static boolean valid(byte[] message, Predicate<String> urlPolicy) {
        if (message == null || message.length < 2 || message.length > MAX_ACTION_BYTES
                || urlPolicy == null) {
            return false;
        }
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(message))) {
            int type = input.readUnsignedByte();
            int action = input.readUnsignedByte();
            boolean valid = type == MESSAGE_COMMAND
                    ? validCommand(action, input, urlPolicy)
                    : type == MESSAGE_INPUT && validInput(action, input);
            return valid && input.available() == 0;
        } catch (IOException | RuntimeException exception) {
            return false;
        }
    }

    public static boolean command(byte[] message) {
        return message != null && message.length >= 2
                && (message[0] & 0xFF) == MESSAGE_COMMAND;
    }

    private static boolean validCommand(int action, DataInputStream input,
            Predicate<String> urlPolicy) throws IOException {
        return switch (action) {
            case COMMAND_NAVIGATE -> urlPolicy.test(input.readUTF());
            case COMMAND_BACK, COMMAND_FORWARD, COMMAND_RELOAD -> true;
            case COMMAND_OPEN_TAB -> urlPolicy.test(input.readUTF()) && readBoolean(input);
            case COMMAND_ACTIVATE_TAB, COMMAND_CLOSE_TAB -> validTab(input.readInt());
            case COMMAND_SET_SPLIT_LAYOUT -> input.readUnsignedByte() <= 3;
            default -> false;
        };
    }

    private static boolean validInput(int action, DataInputStream input) throws IOException {
        return switch (action) {
            case INPUT_FOCUS -> readBoolean(input);
            case INPUT_MOUSE_MOVE -> validCoordinate(input.readInt())
                    && validCoordinate(input.readInt());
            case INPUT_MOUSE_PRESS, INPUT_MOUSE_RELEASE -> validCoordinate(input.readInt())
                    && validCoordinate(input.readInt()) && validButton(input.readInt());
            case INPUT_MOUSE_WHEEL -> validCoordinate(input.readInt())
                    && validCoordinate(input.readInt()) && validWheel(input.readDouble())
                    && validModifiers(input.readInt());
            case INPUT_KEY_PRESS, INPUT_KEY_RELEASE -> validKey(input.readInt())
                    && validScanCode(input.readLong()) && validModifiers(input.readInt());
            case INPUT_KEY_TYPED -> {
                input.readChar();
                yield validModifiers(input.readInt());
            }
            case INPUT_CANCEL_POINTER_LOCK -> true;
            default -> false;
        };
    }

    private static boolean readBoolean(DataInputStream input) throws IOException {
        return input.readUnsignedByte() <= 1;
    }

    private static boolean validCoordinate(int value) {
        return value >= -1 && value <= MAX_COORDINATE;
    }

    private static boolean validButton(int value) {
        return value >= 0 && value <= MAX_BUTTON;
    }

    private static boolean validWheel(double value) {
        return Double.isFinite(value) && Math.abs(value) <= 1_000.0D;
    }

    private static boolean validKey(int value) {
        return value >= -1 && value <= MAX_KEY_CODE;
    }

    private static boolean validScanCode(long value) {
        return value >= -1L && value <= 0xFFFF_FFFFL;
    }

    private static boolean validModifiers(int value) {
        return value >= 0 && value <= 0xFFFF;
    }

    private static boolean validTab(int value) {
        return value >= 0 && value <= MAX_TAB_INDEX;
    }
}
