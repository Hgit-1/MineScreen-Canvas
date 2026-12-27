package dev.minescreen.client;

import java.util.function.Consumer;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** Both WEB editors submit the chosen page through their normal, policy-checked navigation path. */
final class BilibiliLiveScreen extends ResponsiveMineScreen {
    private static final String KEY = "screen.minescreen.bili.";
    private static final int WIDTH = 376, HEIGHT = 192;
    private final Screen parent;
    private final Consumer<String> navigate;
    private String draft;
    private boolean danmaku;
    private int left, top;
    private MineScreenEditBox input;
    private MineScreenButton gala, comments, room, player;
    private BilibiliLive live;

    BilibiliLiveScreen(Screen parent, String source, Consumer<String> navigate) {
        super(Component.translatable(KEY + "title"));
        this.parent = parent;
        this.navigate = navigate;
        var current = BilibiliLive.parse(source);
        draft = current == null ? "" : current.room();
        danmaku = current == null || current.danmaku();
    }

    @Override
    protected void init() {
        configureResponsiveLayout(WIDTH + 12, HEIGHT + 12);
        left = (layoutWidth() - WIDTH) / 2;
        top = (layoutHeight() - HEIGHT) / 2;
        input = addRenderableWidget(new MineScreenEditBox(font, left + 14, top + 53, WIDTH - 28, 22,
                Component.translatable(KEY + "input")));
        input.setHint(Component.literal("1231  /  https://live.bilibili.com/1231"));
        input.setValue(draft);
        input.setResponder(value -> {
            draft = value;
            var parsed = BilibiliLive.parse(value);
            if (parsed != null && value.contains("live-activity-player.html")) danmaku = parsed.danmaku();
            refresh(parsed);
        });
        gala = addRenderableWidget(MineScreenButton.create(Component.translatable(KEY + "gala"),
                b -> input.setValue(BilibiliLive.GALA), left + 14, top + 82, 196, 21));
        comments = addRenderableWidget(MineScreenButton.create(Component.empty(), b -> {
            danmaku = !danmaku;
            refresh(live);
        }, left + 216, top + 82, 146, 21));
        addRenderableWidget(MineScreenButton.create(Component.translatable("gui.cancel"), b -> onClose(),
                left + 14, top + 156, 76, 22));
        room = addRenderableWidget(MineScreenButton.create(Component.translatable(KEY + "room"),
                b -> open(false), left + 96, top + 156, 130, 22));
        player = addRenderableWidget(MineScreenButton.create(Component.translatable(KEY + "player"),
                b -> open(true), left + 232, top + 156, 130, 22).primary());
        refresh(BilibiliLive.parse(draft));
        setInitialFocus(input);
        input.setHighlightPos(0);
    }

    private void refresh(BilibiliLive parsed) {
        live = parsed;
        input.setInvalid(!draft.isBlank() && live == null);
        gala.setSelected(live != null && BilibiliLive.GALA.equals(live.room()));
        room.active = live != null;
        player.active = live != null && live.supportsPlayer();
        comments.active = live == null || player.active;
        comments.setMessage(Component.translatable(KEY + (danmaku ? "comments_on" : "comments_off")));
    }

    private void open(boolean playerOnly) {
        if (live == null) return;
        String url = playerOnly ? new BilibiliLive(live.room(), danmaku).playerUrl() : live.roomUrl();
        minecraft.setScreen(parent);
        navigate.accept(url);
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (input.isFocused() && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            open(player.active);
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        renderResponsive(graphics, mouseX, mouseY, partialTick, (x, y, tick) -> {
            graphics.fill(left, top, left + WIDTH, top + HEIGHT, 0xFF111923);
            graphics.fill(left, top, left + WIDTH, top + 30, 0xFF1D2B3A);
            graphics.fill(left, top, left + 4, top + 30, 0xFFFFD43B);
            graphics.drawString(font, title, left + 14, top + 11, 0xFFF4F7FB, false);
            graphics.drawString(font, Component.translatable(KEY + "input"), left + 14, top + 40, 0xFFD8E2EE, false);
            boolean invalid = live == null && !draft.isBlank();
            String hint = invalid ? "invalid" : room.active && !player.active ? "short" : "help";
            graphics.drawWordWrap(font, Component.translatable(KEY + hint), left + 14, top + 112,
                    WIDTH - 28, invalid ? 0xFFFF8888 : 0xFFB8C7D9);
            for (var child : children()) {
                if (child instanceof AbstractWidget widget) widget.render(graphics, x, y, tick);
            }
        });
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
