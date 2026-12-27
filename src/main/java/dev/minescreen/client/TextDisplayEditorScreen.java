package dev.minescreen.client;

import org.lwjgl.glfw.GLFW;

import dev.minescreen.DisplayBackMode;
import dev.minescreen.TextDisplayAnimation;
import dev.minescreen.TextDisplayBlockEntity;
import dev.minescreen.network.TextDisplayUpdatePayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Plain and electric boards share a live, editable color and type preview. */
public final class TextDisplayEditorScreen extends ResponsiveMineScreen {
    private static final String TEXT = "screen.minescreen.text_display.";
    private static final int WIDTH = 520, HEIGHT = 302;
    private final BlockPos pos;
    private final boolean backSide;
    private final boolean electric;
    private String text;
    private String foreground;
    private String background;
    private TextDisplayAnimation animation;
    private float speed;
    private int fontSize;
    private DisplayBackMode backMode;
    private MineScreenEditBox textBox;
    private MineScreenEditBox textColorBox;
    private MineScreenEditBox backgroundColorBox;
    private Button speedButton;
    private Button saveButton;
    private Integer fg;
    private Integer bg;
    private int left;
    private int top;

    public TextDisplayEditorScreen(TextDisplayBlockEntity display) {
        this(display, false);
    }

    public TextDisplayEditorScreen(TextDisplayBlockEntity display, boolean backSide) {
        super(Component.translatable(display.isElectric()
                ? "screen.minescreen.electric_display.title" : TEXT + "title"));
        pos = display.getBlockPos().immutable();
        this.backSide = backSide;
        electric = display.isElectric();
        text = display.text(backSide);
        foreground = String.format("#%08X", display.textColor(backSide));
        background = String.format("#%08X", display.backgroundColor(backSide));
        animation = display.animation(backSide);
        speed = display.speed(backSide);
        fontSize = display.fontSize(backSide);
        backMode = display.backMode();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        configureResponsiveLayout(WIDTH + 20, HEIGHT + 20);
        left = (layoutWidth() - WIDTH) / 2;
        top = (layoutHeight() - HEIGHT) / 2;
        textBox = field("text", 16, 54, 488, TextDisplayBlockEntity.MAX_TEXT_LENGTH, text);
        textColorBox = field("text_color", 16, 103, 216, 9, foreground);
        backgroundColorBox = field("background_color", 264, 103, 216, 9, background);
        button(Component.translatable(TEXT + "swap"), 16, 131, 116, b -> colors(background, foreground));
        button(Component.translatable(TEXT + "light"), 140, 131, 116, b -> colors("#132135", "#F5F8FC"));
        button(Component.translatable(TEXT + "dark"), 264, 131, 116, b -> colors("#F5F8FC", "#132135"));
        button(Component.translatable(TEXT + "amber"), 388, 131, 116, b -> colors("#FFBC31", "#120E08"));
        button(animationLabel(), 16, 159, 240, b -> {
            var values = TextDisplayAnimation.values();
            animation = values[(animation.ordinal() + 1) % values.length];
            b.setMessage(animationLabel());
            speedButton.active = animation != TextDisplayAnimation.STATIC;
        });
        speedButton = button(Component.translatable(TEXT + "speed", speed), 264, 159, 116, b -> {
            speed = speed < 0.75F ? 1.0F : speed < 1.5F ? 2.0F : speed < 3.0F ? 4.0F : 0.5F;
            b.setMessage(Component.translatable(TEXT + "speed", speed));
        });
        speedButton.active = animation != TextDisplayAnimation.STATIC;
        button(Component.translatable(TEXT + "font_size", fontSize), 388, 159, 116, b -> {
            fontSize = switch (fontSize) {
                case 25 -> 50; case 50 -> 75; case 75 -> 100; case 100 -> 125;
                case 125 -> 150; case 150 -> 200; default -> 25;
            };
            b.setMessage(Component.translatable(TEXT + "font_size", fontSize));
        });
        if (!backSide && !electric) {
            button(backModeLabel(), 360, 7, 144, b -> {
                backMode = backMode.next();
                b.setMessage(backModeLabel());
            });
        }
        button(Component.translatable("gui.cancel"), 16, 268, 240, b -> onClose());
        saveButton = button(Component.translatable("screen.minescreen.save_close"), 264, 268, 240,
                b -> save()).primary();
        textBox.setResponder(value -> validateDraft());
        textColorBox.setResponder(value -> validateDraft());
        backgroundColorBox.setResponder(value -> validateDraft());
        validateDraft();
        setInitialFocus(textBox);
    }

    private MineScreenButton button(Component label, int x, int y, int width, Button.OnPress action) {
        return addRenderableWidget(MineScreenButton.create(label, action, left + x, top + y, width, 20));
    }

    private MineScreenEditBox field(String key, int x, int y, int width, int limit, String value) {
        var box = new MineScreenEditBox(font, left + x, top + y, width, 20, Component.translatable(TEXT + key));
        box.setMaxLength(limit);
        box.setValue(value);
        return addRenderableWidget(box);
    }

    private void colors(String newFg, String newBg) {
        textColorBox.setValue(newFg);
        backgroundColorBox.setValue(newBg);
    }

    private void validateDraft() {
        text = textBox.getValue();
        foreground = textColorBox.getValue();
        background = backgroundColorBox.getValue();
        fg = parseColor(foreground);
        bg = parseColor(background);
        boolean validText = TextDisplayBlockEntity.validText(text);
        textBox.setInvalid(!validText);
        textColorBox.setInvalid(fg == null);
        backgroundColorBox.setInvalid(bg == null);
        saveButton.active = validText && fg != null && bg != null;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        renderResponsive(graphics, mouseX, mouseY, partialTick,
                (logicalX, logicalY, tick) -> renderLayer(graphics, logicalX, logicalY, tick));
    }

    private void renderLayer(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(left, top, left + WIDTH, top + HEIGHT, 0xFF111923);
        g.fill(left, top, left + WIDTH, top + 34, 0xFF1E2C3D);
        g.fill(left, top, left + 4, top + 34, electric ? 0xFF62FFF1 : 0xFFFFD43B);
        g.drawString(font, title, left + 16, top + 13, 0xFFF4F7FB, false);
        if (backSide) {
            g.drawString(font, Component.translatable("screen.minescreen.back.editing"),
                    left + 256, top + 13, 0xFFFFD43B, false);
        }
        g.drawString(font, textBox.getMessage(), left + 16, top + 42, 0xFFD8E2EE, false);
        String count = text.length() + " / " + TextDisplayBlockEntity.MAX_TEXT_LENGTH;
        g.drawString(font, count, left + 504 - font.width(count), top + 42,
                text.length() == TextDisplayBlockEntity.MAX_TEXT_LENGTH ? 0xFFFFD43B : 0xFF9EB0C4, false);
        colorLabel(g, textColorBox, fg);
        colorLabel(g, backgroundColorBox, bg);
        int ink = fg == null ? 0xFFFFFFFF : fg;
        g.fill(left + 16, top + 189, left + 504, top + 235, bg == null ? 0xFF101820 : bg);
        if (electric) {
            for (int y = top + 193; y < top + 235; y += 5) {
                g.fill(left + 16, y, left + 504, y + 1, ink & 0x24FFFFFF);
            }
        }
        float scale = fontSize / 100F;
        String preview = font.plainSubstrByWidth(text, (int) (476 / scale));
        g.pose().pushPose();
        g.pose().translate(left + WIDTH / 2, top + 212, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, preview, -font.width(preview) / 2, -font.lineHeight / 2, ink, false);
        g.pose().popPose();
        boolean same = fg != null && fg.equals(bg);
        String hint = !TextDisplayBlockEntity.validText(text) ? "error_text" : !saveButton.active
                ? "error_color" : same ? "same_color" : "shortcuts";
        g.drawString(font, Component.translatable(TEXT + hint), left + 16, top + 246,
                !saveButton.active ? 0xFFFF7878 : same ? 0xFFFFD43B : 0xFF9EB0C4, false);
        for (var child : renderables) child.render(g, mouseX, mouseY, partialTick);
        g.flush();
    }

    private void colorLabel(GuiGraphics g, MineScreenEditBox box, Integer color) {
        g.drawString(font, box.getMessage(), box.getX(), top + 91, 0xFFB6C9DB, false);
        int x = box.getX() + box.getWidth() + 4;
        g.fill(x, top + 103, x + 20, top + 123, color == null ? 0xFFFF7878 : 0xFF71869D);
        g.fill(x + 1, top + 104, x + 19, top + 122, color == null ? 0xFF111923 : color);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_S && hasControlDown()) {
            save();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    private void save() {
        if (minecraft.level == null || !saveButton.active) return;
        PacketDistributor.sendToServer(new TextDisplayUpdatePayload(minecraft.level.dimension().location(),
                pos, text, fg, bg, animation, speed, fontSize, backSide, backMode));
        onClose();
    }

    private Component animationLabel() {
        return Component.translatable(TEXT + "animation", Component.translatable(TEXT + "animation."
                + animation.name().toLowerCase(java.util.Locale.ROOT)));
    }

    private Component backModeLabel() {
        return Component.translatable("screen.minescreen.back.mode",
                Component.translatable("screen.minescreen.back.mode."
                        + backMode.name().toLowerCase(java.util.Locale.ROOT)));
    }

    static Integer parseColor(String value) {
        String normalized = value.trim();
        if (normalized.startsWith("#")) normalized = normalized.substring(1);
        if (normalized.length() == 6) normalized = "FF" + normalized;
        if (normalized.length() != 8 || normalized.startsWith("+") || normalized.startsWith("-")) return null;
        try {
            return Integer.parseUnsignedInt(normalized, 16);
        } catch (NumberFormatException invalid) {
            return null;
        }
    }
}
