package dev.minescreen.client;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.lwjgl.PointerBuffer;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import dev.minescreen.TextDisplayBlockEntity;
import dev.minescreen.client.traffic.JrLcdStyle;
import dev.minescreen.client.traffic.LcdStyle;
import dev.minescreen.client.traffic.TrafficImportResult;
import dev.minescreen.client.traffic.TrafficTemplateRepository;
import dev.minescreen.client.traffic.TrafficTemplateRepository.Template;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;

/** Shared LCD picker and form. Reuse field values when Minecraft rebuilds the screen. */
abstract class LcdEditorScreen extends ResponsiveMineScreen {
    protected static final String LCD = "screen.minescreen.lcd.";
    protected static final String TRAFFIC = "screen.minescreen.traffic.";
    private static final int WIDTH = 604;
    private static final int HEIGHT = 302;
    protected int left;
    protected int top;
    protected MineScreenEditBox template;
    protected MineScreenEditBox overlayTemplate;
    protected MineScreenEditBox transfers;
    protected Component error = Component.empty();
    protected int messageColor = 0xFFFF6B6B;
    private final List<MineScreenButton> styles = new ArrayList<>();
    private final List<MineScreenButton> melbourneStyles = new ArrayList<>();
    private final List<MineScreenButton> jrStyles = new ArrayList<>();
    private MineScreenButton regularTab;
    private MineScreenButton melbourneTab;
    private MineScreenButton jrTab;
    private enum Gallery { REGULAR, MELBOURNE, JR }
    private Gallery gallery = Gallery.REGULAR;
    private MineScreenButton importButton;
    private MineScreenButton importOverlayButton;
    private MineScreenButton clearOverlayButton;
    private MineScreenButton stationAliasButton;
    private MineScreenButton editId;
    private boolean showId;
    private boolean pickerVisible;
    private String previousTemplate = "";

    protected LcdEditorScreen(Component title) {
        super(title);
    }

    protected abstract void submit(boolean close);
    protected abstract void imported(TrafficImportResult result);
    protected abstract void openStationAliases();

    protected static LcdBoard.Data sampleData() {
        return new LcdBoard.Data("A2", Component.translatable(LCD + "sample_end").getString(),
                Component.translatable(LCD + "sample_from").getString(),
                Component.translatable(LCD + "sample_next").getString(), "01:20",
                Component.translatable(LCD + "sample_notice").getString(), "");
    }

    protected void initPanel() {
        configureResponsiveLayout(WIDTH + 12, HEIGHT + 12);
        left = (layoutWidth() - WIDTH) / 2;
        top = (layoutHeight() - HEIGHT) / 2;
    }

    protected MineScreenButton button(Component label, int x, int y, int width, Runnable action) {
        return addRenderableWidget(MineScreenButton.create(label, b -> action.run(),
                left + x, top + y, width, 20));
    }

    protected MineScreenEditBox field(MineScreenEditBox old, int x, int y, int width,
            String label, String value) {
        var box = new MineScreenEditBox(font, left + x, top + y, width, 18,
                Component.translatable(label));
        box.setMaxLength(TextDisplayBlockEntity.MAX_TRAFFIC_FIELD_LENGTH);
        box.setValue(old == null ? value == null ? "" : value : old.getValue());
        return addRenderableWidget(box);
    }

    protected final boolean jrSelected() {
        return JrLcdStyle.find(template.getValue()) != null;
    }

    protected final void initTransfers(int x, int y, int width, String routes) {
        transfers = field(transfers, x, y, width, LCD + "jr.transfer", routes);
        transfers.moveCursorToStart(false);
        transfers.setHint(Component.translatable(LCD + "jr.example"));
        transfers.setResponder(value -> {
            error = Component.empty();
            transfers.setInvalid(false);
        });
    }

    protected final boolean validTransfers(String notice) {
        if (!jrSelected() || transfers.getValue().isBlank()) return true;
        var info = new JrTransfers(notice, transfers.getValue());
        boolean valid = info.valid();
        if (valid && TextDisplayBlockEntity.validTrafficField(info.encode())) return true;
        transfers.setInvalid(!valid);
        error = Component.translatable(LCD + (valid ? "jr.limit" : "jr.syntax"));
        messageColor = 0xFFFF6B6B;
        setFocused(transfers);
        return false;
    }

    protected void initPicker(String id, String overlay, int overlayY) {
        styles.clear();
        for (LcdStyle style : LcdStyle.values()) {
            int i = styles.size();
            styles.add(button(Component.translatable(LCD + style.id), 334 + i % 2 * 130,
                    146 + i / 2 * 23, 126, () -> choose(style.id)));
        }
        melbourneStyles.clear();
        int platforms = 0;
        int cabins = 0;
        for (Template preset : Template.MELBOURNE_TEMPLATES) {
            int i = preset.id().startsWith("melbourne_cabin") ? cabins++ : platforms++;
            melbourneStyles.add(button(Component.translatable(LCD + preset.id()), 334 + i % 2 * 130,
                    146 + i / 2 * 23, 126, () -> choose(preset.id())));
        }
        jrStyles.clear();
        for (JrLcdStyle style : JrLcdStyle.values()) {
            int i = style.ordinal();
            jrStyles.add(button(Component.translatable(LCD + style.id), 334 + i % 2 * 130,
                    146 + i / 2 * 23, 126, () -> choose(style.id)));
        }
        regularTab = button(Component.translatable(LCD + "regular"), 110, 271, 79,
                () -> showGallery(Gallery.REGULAR));
        melbourneTab = button(Component.translatable(LCD + "melbourne"), 192, 271, 70,
                () -> showGallery(Gallery.MELBOURNE));
        jrTab = button(Component.translatable(LCD + "jr"), 265, 271, 63,
                () -> showGallery(Gallery.JR));
        template = field(template, 334, 220, 200, TRAFFIC + "template", id);
        template.setMaxLength(64);
        template.setHint(Component.translatable(TRAFFIC + "template"));
        overlayTemplate = field(overlayTemplate, 14, overlayY, 158, TRAFFIC + "overlay_template", overlay);
        overlayTemplate.setEditable(false);
        overlayTemplate.setHint(Component.translatable(LCD + "none"));
        importOverlayButton = button(Component.translatable(TRAFFIC + "import_txt"), 176, overlayY, 78,
                () -> importFile(true));
        clearOverlayButton = button(Component.translatable(LCD + "clear"), 258, overlayY, 52,
                () -> overlayTemplate.setValue(""));
        importButton = button(Component.translatable(TRAFFIC + "import_short"), 334, 219, 73,
                () -> importFile(false));
        stationAliasButton = button(Component.empty(), 411, 219, 123, () -> {
            if (TrafficTemplateRepository.stationProfiles(template.getValue()).isEmpty()) {
                choose(previousTemplate);
            } else {
                openStationAliases();
            }
        });
        editId = button(Component.empty(), 538, 219, 52, () -> {
            showId = !showId;
            updatePicker(pickerVisible, overlayTemplate.visible);
            if (showId) {
                setFocused(template);
                template.setHighlightPos(0);
            }
        });
        button(Component.translatable("gui.cancel"), 14, 271, 90, this::onClose);
        button(Component.translatable("screen.minescreen.apply"), 334, 271, 100,
                () -> submit(false));
        button(Component.translatable("screen.minescreen.save_close"), 438, 271, 152,
                () -> submit(true)).primary();
        gallery = galleryFor(template.getValue());
        template.setResponder(value -> {
            showGallery(galleryFor(value));
            templateChanged();
        });
        overlayTemplate.setResponder(value -> clearOverlayButton.active = !value.isBlank());
    }

    protected void templateChanged() {}

    protected boolean cabinStyles() {
        return true;
    }

    protected static boolean melbourneTemplate(String id) {
        return Template.MELBOURNE_TEMPLATES.contains(TrafficTemplateRepository.resolve(id));
    }

    private static Gallery galleryFor(String id) {
        if (JrLcdStyle.find(id) != null) return Gallery.JR;
        return melbourneTemplate(id) ? Gallery.MELBOURNE : Gallery.REGULAR;
    }

    private void showGallery(Gallery selected) {
        gallery = selected;
        refreshPicker();
    }

    protected void choose(String id) {
        String old = template.getValue();
        if (LcdStyle.find(old) == null && galleryFor(old) == Gallery.REGULAR) previousTemplate = old;
        template.setValue(id);
        error = Component.empty();
    }

    protected final void updatePicker(boolean visible, boolean showOverlay) {
        pickerVisible = visible;
        regularTab.visible = melbourneTab.visible = jrTab.visible = visible;
        overlayTemplate.visible = importOverlayButton.visible = clearOverlayButton.visible = showOverlay;
        template.visible = visible && showId;
        importButton.visible = stationAliasButton.visible = visible && !showId;
        editId.visible = visible;
        editId.setMessage(showId ? Component.translatable("gui.done") : Component.literal("ID"));
        refreshPicker();
    }

    private Component jrLabel(JrLcdStyle style) {
        return Component.translatable(LCD + (cabinStyles() ? "" : "jr.station.") + style.id);
    }

    private void refreshPicker() {
        String id = template.getValue();
        LcdStyle selected = LcdStyle.find(id);
        regularTab.setSelected(gallery == Gallery.REGULAR);
        melbourneTab.setSelected(gallery == Gallery.MELBOURNE);
        jrTab.setSelected(gallery == Gallery.JR);
        for (JrLcdStyle style : JrLcdStyle.values()) {
            var button = jrStyles.get(style.ordinal());
            button.visible = pickerVisible && gallery == Gallery.JR;
            button.setMessage(jrLabel(style));
            button.setSelected(style.id.equalsIgnoreCase(id.trim()));
        }
        for (LcdStyle style : LcdStyle.values()) {
            var button = styles.get(style.ordinal());
            button.visible = pickerVisible && gallery == Gallery.REGULAR;
            button.setSelected(selected == style);
        }
        for (int i = 0; i < melbourneStyles.size(); i++) {
            var button = melbourneStyles.get(i);
            String preset = Template.MELBOURNE_TEMPLATES.get(i).id();
            button.visible = pickerVisible && gallery == Gallery.MELBOURNE
                    && preset.startsWith("melbourne_cabin") == cabinStyles();
            button.setSelected(preset.equalsIgnoreCase(id.trim()));
        }
        int stations = TrafficTemplateRepository.stationProfiles(id).size();
        stationAliasButton.active = stations > 0 || !previousTemplate.isBlank() && !previousTemplate.equals(id);
        stationAliasButton.setMessage(stations > 0
                ? Component.translatable("screen.minescreen.station_alias.short_count", stations)
                : Component.translatable(previousTemplate.isBlank()
                        ? "screen.minescreen.station_alias.short" : LCD + "restore"));
        clearOverlayButton.active = !overlayTemplate.getValue().isBlank();
    }

    protected final void panel(GuiGraphics g, Component heading) {
        g.fill(left, top, left + WIDTH, top + HEIGHT, 0xFF111923);
        g.fill(left, top, left + WIDTH, top + 32, 0xFF1E2C3D);
        g.fill(left, top, left + 4, top + 32, 0xFFFFD43B);
        g.drawString(font, heading, left + 14, top + 12, 0xFFF4F7FB, false);
        g.fill(left + 14, top + 246, left + 590, top + 247, 0xFF394657);
        if (pickerVisible) g.fill(left + 322, top + 40, left + 323, top + 239, 0xFF334358);
    }

    protected enum Preview { CONTENT, SAMPLE, DEPARTURES, MAP }

    protected final void preview(GuiGraphics g, LcdBoard.Data data, Preview type, int fg, int bg,
            float size) {
        String id = template.getValue();
        LcdStyle style = LcdStyle.find(id);
        int x = left + 334;
        int y = top + 55;
        Template preset = TrafficTemplateRepository.resolve(id);
        boolean melbourne = Template.MELBOURNE_TEMPLATES.contains(preset);
        JrLcdStyle jr = JrLcdStyle.find(id);
        boolean jrSample = type != Preview.CONTENT || data.station().isBlank()
                || data.next().equals("Next stop") && (cabinStyles() || data.destination().equals("Destination"));
        Component label = melbourne || jr != null ? Component.translatable(
                LCD + (jr != null && !jrSample ? "preview" : "sample"),
                jr != null ? jrLabel(jr) : Component.translatable(LCD + preset.id()))
                : style == null ? Component.translatable(LCD + "external", id)
                : switch (type) {
                    case DEPARTURES -> Component.translatable(LCD + "platform");
                    case MAP -> Component.translatable(LCD + "diagram");
                    default -> Component.translatable(LCD + (type == Preview.SAMPLE ? "sample" : "preview"),
                            Component.translatable(LCD + style.id));
                };
        g.drawString(font, font.plainSubstrByWidth(label.getString(), 256), x, top + 41, 0xFFC5D7E9, false);
        g.fill(x - 1, y - 1, x + 257, y + 85, 0xFF536477);
        if (jr != null) {
            previewJr(g, jr, data, jrSample, x, y);
            return;
        }
        if (melbourne) {
            previewMelbourne(g, preset, data, x, y);
            return;
        }
        if (style == null) {
            g.fill(x, y, x + 256, y + 84, 0xFF1B2A3B);
            wrapped(g, Component.translatable(LCD + (preset.id().equalsIgnoreCase(id.trim())
                    ? "external_hint" : "missing")), 345, 86, 234, 0xFFFFD166, 3);
            return;
        }
        if (style != LcdStyle.TRANSIT) {
            fg = style.foreground;
            bg = style.background;
        }
        if (type == Preview.DEPARTURES) {
            g.fill(x, y, x + 256, y + 84, bg);
            g.fill(x, y, x + 3, y + 26, style.accent);
            g.fill(x + 3, y, x + 256, y + 26, 0xFF13212E);
            g.drawString(font, data.from(), x + 9, y + 9, 0xFFFFFFFF, false);
            g.drawString(font, "12:30", x + 218, y + 9, 0xFFDCE7F3, false);
            for (int row = 0; row < 2; row++) {
                int base = y + 31 + row * 28;
                g.fill(x + 5, base - 3, x + 251, base - 2, 0xFF465363);
                g.drawString(font, row == 0 ? "↑  A2" : "↓  B1", x + 8, base, style.accent, false);
                g.drawString(font, row == 0 ? data.destination() : data.next(), x + 8, base + 11, fg, false);
                g.drawString(font, row == 0 ? "00:35" : "01:20", x + 218, base + 11, style.accent, false);
            }
        } else {
            LcdBoard.preview(font, g, x, y, 256, 84, type == Preview.MAP ? LcdStyle.LINE : style,
                    fg, bg, size, data);
        }
    }

    protected JrPlatformBoard.Sign platformSign(String line) {
        return new JrPlatformBoard.Sign(line, "", false);
    }

    private void previewJr(GuiGraphics g, JrLcdStyle style, LcdBoard.Data data, boolean sample, int x, int y) {
        if (sample) {
            var demo = JrLcdPages.SAMPLE;
            if (data.transfers().isBlank() || !cabinStyles() && !transfers.isFocused()) data = demo;
            else {
                String station = data.transfers().split("[=＝]", 2)[0].trim();
                data = new LcdBoard.Data(demo.line(), demo.destination(), cabinStyles() ? demo.from() : station,
                        cabinStyles() ? station : demo.next(), demo.eta(), data.notice(), "", data.transfers());
            }
        }
        if (transfers.isFocused() && style == JrLcdStyle.AUTO) {
            style = cabinStyles() ? JrLcdStyle.TIME : JrLcdStyle.PLATFORM;
        }
        long ticks = minecraft.level == null ? 0 : minecraft.level.getGameTime();
        var page = cabinStyles() ? JrLcdPages.resolve(style, data, List.of(), 0, 0, false, ticks)
                : JrPlatformBoard.manual(style, data, platformSign(data.line()), ticks);
        g.fill(x, y, x + 256, y + 84, 0xFF111820);
        g.flush();
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        boolean painted = JrLcdRenderer.draw(page, text -> text, 256, 84, g.pose(), g.bufferSource());
        g.flush();
        g.pose().popPose();
        if (!painted) LcdBoard.preview(font, g, x, y, 256, 84, LcdStyle.LINE,
                page.textColor(), page.backgroundColor(), 1, data);
    }

    private void previewMelbourne(GuiGraphics g, Template preset, LcdBoard.Data data, int x, int y) {
        if (data.station().isBlank()) data = sampleData();
        int accent = preset.accentColor();
        int ink = preset.textColor();
        g.fill(x, y, x + 256, y + 84, preset.backgroundColor());
        g.fill(x, y, x + 256, y + 21, accent);
        g.drawString(font, font.plainSubstrByWidth(data.line() + "   " + data.destination(), 190),
                x + 8, y + 6, 0xFFFFFFFF, false);
        g.drawString(font, font.plainSubstrByWidth(data.eta(), 44), x + 206, y + 6, 0xFFFFFFFF, false);
        if (preset == Template.MELBOURNE_CABIN_NEXT) {
            g.drawCenteredString(font, Component.translatable(TRAFFIC + "next"), x + 128, y + 36, accent);
            g.drawCenteredString(font, font.plainSubstrByWidth(data.station(), 240), x + 128, y + 55, ink);
        } else if (preset == Template.MELBOURNE_METRO || preset.id().startsWith("melbourne_cabin")) {
            g.fill(x + 25, y + 43, x + 230, y + 46, accent);
            int i = 0;
            for (String stop : List.of(data.from(), data.station(), data.destination())) {
                int cx = x + 26 + i++ * 101;
                g.fill(cx - 4, y + 40, cx + 5, y + 49, ink);
                String text = font.plainSubstrByWidth(stop, 74);
                int dx = Math.clamp(cx - font.width(text) / 2, x + 5, x + 251 - font.width(text));
                g.drawString(font, text, dx, y + 57, ink, false);
            }
        } else {
            boolean split = preset == Template.MELBOURNE_CONCOURSE_SPLIT;
            for (int i = 0; i < 2; i++) {
                int dx = x + 6 + (split ? i * 125 : 0);
                int dy = y + 27 + (split ? 0 : i * 27);
                g.fill(dx, dy, dx + (split ? 119 : 244), dy + (split ? 50 : 23), 0xFFFFFFFF);
                g.fill(dx, dy, dx + 3, dy + (split ? 50 : 23), i == 0 ? accent : 0xFF008542);
                g.drawString(font, (i + 1) + "   " + font.plainSubstrByWidth(
                        i == 0 ? data.station() : data.destination(), split ? 80 : 155), dx + 9, dy + 7, ink, false);
                String info = preset == Template.MELBOURNE_WAYFINDING ? (i == 0 ? "←" : "→")
                        : i == 0 ? "00:35" : "01:20";
                g.drawString(font, info, dx + (split ? 9 : 200), dy + (split ? 30 : 7), ink, false);
            }
        }
    }

    protected void label(GuiGraphics g, String key, int x, int y) {
        g.drawString(font, Component.translatable(key), left + x, top + y, 0xFFB6C9DB, false);
    }

    protected void wrapped(GuiGraphics g, Component message, int x, int y, int width,
            int color, int max) {
        var lines = font.split(message, width);
        for (int i = 0; i < Math.min(max, lines.size()); i++) {
            g.drawString(font, lines.get(i), left + x, top + y + i * font.lineHeight, color, false);
        }
    }

    protected void controls(GuiGraphics g, int mouseX, int mouseY, float tick, Component hint) {
        boolean showHint = error.getString().isEmpty();
        if (transfers.visible && transfers.isFocused()) hint = Component.translatable(LCD + "jr.syntax");
        wrapped(g, showHint ? hint : error, 14, 250, 576, showHint ? 0xFF9EB0C4 : messageColor, 2);
        for (var child : children()) {
            if (child instanceof AbstractWidget widget) widget.render(g, mouseX, mouseY, tick);
        }
        if (pickerVisible) {
            var buttons = switch (gallery) {
                case REGULAR -> styles;
                case MELBOURNE -> melbourneStyles;
                case JR -> jrStyles;
            };
            for (int i = 0; i < buttons.size(); i++) {
                var button = buttons.get(i);
                if (!button.visible) continue;
                int x = button.getX() + 5;
                int y = button.getY() + 5;
                g.fill(x, y, x + 6, y + 10, switch (gallery) {
                    case REGULAR -> LcdStyle.values()[i].accent;
                    case MELBOURNE -> Template.MELBOURNE_TEMPLATES.get(i).accentColor();
                    case JR -> JrLcdStyle.values()[i].template.accentColor();
                });
            }
        }
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_S && hasControlDown()) {
            submit(false);
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public void onFilesDrop(List<Path> paths) {
        if (pickerVisible && paths.size() == 1) {
            Path path = paths.getFirst();
            // Dropping a script must not execute it without the normal explicit import action.
            String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
            if (name.endsWith(".txt") || name.endsWith(".json") || name.endsWith(".rmp")
                    || name.endsWith(".png")) {
                loadFile(path, name.endsWith(".txt"));
            } else {
                error = Component.translatable(LCD + "drop_hint");
                messageColor = 0xFFFFC26B;
            }
        }
    }

    private void importFile(boolean text) {
        String selected;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer filters = stack.mallocPointer(text ? 1 : 4);
            if (text) filters.put(stack.UTF8("*.txt"));
            else {
                filters.put(stack.UTF8("*.json"));
                filters.put(stack.UTF8("*.rmp"));
                filters.put(stack.UTF8("*.js"));
                filters.put(stack.UTF8("*.png"));
            }
            filters.flip();
            selected = TinyFileDialogs.tinyfd_openFileDialog(Component.translatable(
                    TRAFFIC + (text ? "import_overlay" : "import_template")).getString(),
                    "", filters, text ? "UTF-8 TXT" : "RMP / JSON / JavaScript / PNG", false);
        }
        if (selected != null && !selected.isBlank()) loadFile(Path.of(selected), text);
    }

    private void loadFile(Path path, boolean overlay) {
        try {
            TrafficImportResult result = TrafficTemplateRepository.importTemplate(path);
            if (result.sourceKind().equals("text")) {
                overlayTemplate.setValue(result.templateId());
                error = Component.translatable(TRAFFIC + "import_overlay_success", result.lineCount());
            } else if (!overlay) {
                choose(result.templateId());
                imported(result);
                error = Component.translatable(TRAFFIC + "import_success", result.sourceKind(),
                        result.stationCount(), result.lineCount());
            } else {
                throw new java.io.IOException("Expected a UTF-8 .txt document");
            }
            messageColor = 0xFF62E6A7;
            refreshPicker();
        } catch (Exception e) {
            error = Component.translatable(TRAFFIC + "import_failed",
                    e.getMessage() == null ? "invalid template" : e.getMessage());
            messageColor = 0xFFFF6B6B;
        }
    }
}
