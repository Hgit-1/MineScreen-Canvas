package dev.minescreen.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.lwjgl.glfw.GLFW;

import dev.minescreen.TextDisplayAnimation;
import dev.minescreen.TextDisplayBlockEntity;
import dev.minescreen.MineScreenConfig;
import dev.minescreen.DisplayBackMode;
import dev.minescreen.StationDisplayMode;
import dev.minescreen.TrafficDisplayRole;
import dev.minescreen.client.compat.MovingStructureCompat;
import dev.minescreen.client.traffic.CreateTrainScheduleService;
import dev.minescreen.client.traffic.TrafficImportResult;
import dev.minescreen.client.traffic.JrLcdStyle;
import dev.minescreen.client.traffic.TrafficTemplateRepository;
import dev.minescreen.client.traffic.TrafficStationLocator;
import dev.minescreen.network.TrafficDisplayUpdatePayload;
import dev.minescreen.network.MovingTrafficDisplayUpdatePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Manual content, station binding and the LCD picker share the main page. */
public final class TrafficDisplayEditorScreen extends LcdEditorScreen {
    private static final int[] SCAN_RADIUS_STEPS = {32, 64, 128, 256, 512};
    private MineScreenButton scanRadiusButton;
    private MineScreenButton hideSuffixButton;
    private MineScreenEditBox quickLineColors;
    private MineScreenEditBox track;
    private MineScreenButton trackSide;
    private boolean trackRight;
    private boolean hideStationSuffix;
    private final TextDisplayBlockEntity initial;
    private final net.minecraft.core.BlockPos pos;
    private final boolean backSide;
    private final int movingEntityId;
    private final String initialTemplateId;
    private final MelbourneLine initialLine;
    private final String initialOverlayTemplateId;
    private MineScreenEditBox line;
    private MineScreenEditBox destination;
    private MineScreenEditBox current;
    private MineScreenEditBox next;
    private MineScreenEditBox eta;
    private MineScreenEditBox status;
    private MineScreenEditBox textColor;
    private MineScreenEditBox backgroundColor;
    private MineScreenEditBox trainType;
    private MineScreenEditBox mapTemplate;
    private MineScreenEditBox stationBinding;
    private MineScreenEditBox stationTurnaround;
    private MineScreenButton animationButton;
    private MineScreenButton fontButton;
    private MineScreenButton backModeButton;
    private MineScreenButton manualModeButton;
    private MineScreenButton nextModeButton;
    private MineScreenButton mapModeButton;
    private MineScreenButton bindStationButton;
    private MineScreenButton clearBindingButton;
    private MineScreenButton roleButton;
    private TextDisplayAnimation animation;
    private int fontSize;
    private DisplayBackMode backMode;
    private StationDisplayMode stationMode;
    private TrafficDisplayRole trafficRole;
    private boolean advanced;
    private MineScreenButton advancedButton;
    private MineScreenButton exampleButton;
    private LcdBoard.Data beforeExample;
    private StationDisplayMode platformMode;
    private List<StationSuggestion> stationSuggestions = List.of();
    private int selectedSuggestion;
    private MineScreenEditBox suggestionTarget;

    public TrafficDisplayEditorScreen(TextDisplayBlockEntity display) {
        this(display, false, -1);
    }

    public TrafficDisplayEditorScreen(TextDisplayBlockEntity display, boolean backSide) {
        this(display, backSide, -1);
    }

    public TrafficDisplayEditorScreen(TextDisplayBlockEntity display, boolean backSide,
            int movingEntityId) {
        super(Component.translatable("screen.minescreen.traffic.title"));
        initial = display;
        hideStationSuffix = display.hideStationSuffix(backSide);
        pos = display.getBlockPos().immutable();
        this.backSide = backSide;
        this.movingEntityId = movingEntityId;
        animation = display.animation(backSide);
        fontSize = display.fontSize(backSide);
        backMode = display.backMode();
        stationMode = display.stationMode(backSide);
        trafficRole = movingEntityId >= 0 ? TrafficDisplayRole.ONBOARD : display.trafficRole();
        platformMode = stationMode;
        boolean legacyTextMode = stationMode == StationDisplayMode.TEXT_SEQUENCE;
        initialTemplateId = legacyTextMode ? "builtin_transit" : display.templateId(backSide);
        initialLine = MelbourneLine.parse(display.trafficLine(backSide), melbourneTemplate(initialTemplateId));
        initialOverlayTemplateId = legacyTextMode ? display.templateId(backSide)
                : display.overlayTemplateId(backSide);
        if (legacyTextMode) {
            stationMode = trafficRole == TrafficDisplayRole.ONBOARD
                    ? StationDisplayMode.STATION_NEXT : StationDisplayMode.MANUAL;
        } else if (trafficRole == TrafficDisplayRole.ONBOARD) {
            stationMode = StationDisplayMode.STATION_NEXT;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        initPanel();
        manualModeButton = button(Component.translatable(TRAFFIC + "mode_manual"), 14, 40, 96,
                () -> selectStationMode(StationDisplayMode.MANUAL));
        nextModeButton = button(Component.translatable(TRAFFIC + "mode_next"), 114, 40, 96,
                () -> selectStationMode(StationDisplayMode.STATION_NEXT));
        mapModeButton = button(Component.translatable(TRAFFIC + "mode_map"), 214, 40, 96,
                () -> selectStationMode(StationDisplayMode.STATION_MAP));
        var sign = JrLcdStyle.find(initialTemplateId) == null ? new JrPlatformBoard.Sign(initialLine.names(), "", false)
                : JrPlatformBoard.Sign.decode(initialLine.names());
        line = entry(line, 14, 78, "line", sign.line());
        if (track == null) trackRight = sign.right();
        track = field(track, 14, 185, 54, LCD + "jr.track", sign.number());
        track.setMaxLength(4);
        track.setFilter(value -> value.matches("[0-9]{0,3}[A-Za-z]?"));
        track.setHint(Component.translatable(LCD + "automatic"));
        trackSide = button(trackSideLabel(), 72, 184, 75, () -> {
            trackRight = !trackRight;
            trackSide.setMessage(trackSideLabel());
        });
        quickLineColors = field(quickLineColors, 164, 148, 146, LCD + "line_colors", initialLine.colors());
        quickLineColors.setHint(Component.literal("#279FD5, #008542"));
        destination = entry(destination, 164, 78, "destination", initial.trafficDestination(backSide));
        current = entry(current, 14, 113, "current", initial.trafficCurrentStop(backSide));
        next = entry(next, 164, 113, "next", initial.trafficNextStop(backSide));
        eta = entry(eta, 14, 148, "eta", initial.trafficEta(backSide));
        String savedStatus = initial.trafficStatus(backSide);
        var info = JrLcdStyle.find(initialTemplateId) == null ? new JrTransfers(savedStatus, "")
                : JrTransfers.decode(savedStatus);
        status = entry(status, 164, 148, "status", info.notice());
        initTransfers(14, 185, 296, info.routes());
        stationBinding = field(stationBinding, 14, 78, 296, TRAFFIC + "station_binding",
                initial.stationBindingName(backSide));
        stationBinding.setHint(fieldHint(TRAFFIC + "station_binding"));
        bindStationButton = button(Component.translatable(TRAFFIC + "scan_bind"), 14, 101, 126,
                this::bindNearestStation);
        scanRadiusButton = button(scanRadiusLabel(), 144, 101, 96, this::cycleScanRadius);
        clearBindingButton = button(Component.translatable(LCD + "clear"), 244, 101, 66,
                this::clearStationBinding);
        trainType = entry(trainType, 14, 148, "station_train_type", initial.stationTrainType(backSide));
        stationTurnaround = entry(stationTurnaround, 164, 148, "station_turnaround",
                initial.stationTurnaroundName(backSide));
        mapTemplate = field(mapTemplate, 14, 148, 296, TRAFFIC + "station_map_template",
                initial.stationMapTemplateId(backSide));
        mapTemplate.setHint(fieldHint(TRAFFIC + "station_map_template"));
        textColor = field(textColor, 14, 78, 146, "screen.minescreen.text_display.text_color",
                colorString(initial.textColor(backSide)));
        backgroundColor = field(backgroundColor, 164, 78, 146,
                "screen.minescreen.text_display.background_color", colorString(initial.backgroundColor(backSide)));
        animationButton = button(animationLabel(), 14, 106, 146, this::cycleAnimation);
        fontButton = button(fontLabel(), 164, 106, 146, this::cycleFontSize);
        advancedButton = button(Component.empty(), 14, 219, 146, () -> {
            advanced = !advanced;
            error = Component.empty();
            showPage();
        });
        hideSuffixButton = button(hideSuffixLabel(), 164, 219, 146, this::toggleHideSuffix);
        exampleButton = button(Component.empty(), 164, 219, 146, this::example);
        backModeButton = button(backModeLabel(), 449, 6, 141, this::cycleBackMode);
        backModeButton.visible = !backSide;
        roleButton = button(roleLabel(), backSide ? 449 : 304, 6, 141, this::cycleTrafficRole);
        roleButton.active = movingEntityId < 0;
        initPicker(initialTemplateId, initialOverlayTemplateId, 185);
        alignMelbourneRole();
        showPage();
    }

    private MineScreenEditBox entry(MineScreenEditBox old, int x, int y, String key, String value) {
        MineScreenEditBox box = field(old, x, y, 146, TRAFFIC + key, value);
        box.setHint(fieldHint(TRAFFIC + key));
        return box;
    }

    private Component trackSideLabel() {
        return Component.translatable(LCD + (trackRight ? "jr.right" : "jr.left"));
    }

    @Override
    protected JrPlatformBoard.Sign platformSign(String line) {
        return new JrPlatformBoard.Sign(line, track.getValue(), trackRight)
                .at(requiresPlatformStation() ? stationBinding.getValue() : current.getValue());
    }

    private LcdBoard.Data data() {
        return new LcdBoard.Data(line.getValue(), destination.getValue(), current.getValue(),
                next.getValue(), eta.getValue(), status.getValue(), "", jrSelected() ? transfers.getValue() : "");
    }

    private void example() {
        boolean restore = beforeExample != null;
        LcdBoard.Data data = restore ? beforeExample
                : JrLcdStyle.find(template.getValue()) == null ? sampleData() : JrLcdPages.SAMPLE;
        beforeExample = restore ? null : data();
        line.setValue(data.line());
        destination.setValue(data.destination());
        current.setValue(data.from());
        next.setValue(data.next());
        eta.setValue(data.eta());
        status.setValue(data.notice());
        transfers.setValue(data.transfers());
        transfers.moveCursorToStart(false);
        showPage();
    }

    private static Component fieldHint(String label) {
        return switch (label) {
            case "screen.minescreen.traffic.line" -> Component.translatable(
                    "screen.minescreen.traffic.hint_line");
            case "screen.minescreen.traffic.destination" -> Component.translatable(
                    "screen.minescreen.traffic.hint_destination");
            case "screen.minescreen.traffic.current" -> Component.translatable(
                    "screen.minescreen.traffic.hint_origin");
            case "screen.minescreen.traffic.next" -> Component.translatable(
                    "screen.minescreen.traffic.hint_next");
            case "screen.minescreen.traffic.eta" -> Component.translatable(
                    "screen.minescreen.traffic.hint_eta");
            case "screen.minescreen.traffic.status" -> Component.translatable(
                    "screen.minescreen.traffic.hint_status");
            case "screen.minescreen.traffic.station_binding" -> Component.translatable(
                    "screen.minescreen.traffic.hint_station_binding");
            case "screen.minescreen.traffic.station_turnaround" -> Component.translatable(
                    "screen.minescreen.traffic.hint_station_turnaround");
            case "screen.minescreen.traffic.station_train_type" -> Component.translatable(
                    "screen.minescreen.traffic.hint_train_type");
            case "screen.minescreen.traffic.station_map_template" -> Component.translatable(
                    "screen.minescreen.traffic.hint_map_template");
            default -> Component.empty();
        };
    }

    /**
     * Both station fields accept Tab completion. The bound-station field stores Create's exact
     * name, while the turnaround field prefers an imported LCD code (C5 etc.) when a mapping is
     * available. The popup makes that distinction visible instead of requiring users to guess.
     */
    private void refreshStationSuggestions() {
        MineScreenEditBox target = focusedStationField();
        if (target == null || !suggestionsVisibleOnCurrentPage(target)) {
            suggestionTarget = null;
            stationSuggestions = List.of();
            selectedSuggestion = 0;
            return;
        }
        String query = target.getValue().trim().toLowerCase(Locale.ROOT);
        Map<String, StationSuggestion> values = new LinkedHashMap<>();
        if (target == line) {
            addSuggestion(values, "@line",
                    "@line  ·  使用配置器线路名 (Use Train Line Name)");
            addSuggestion(values, "@train",
                    "@train  ·  显示列车名称 (Use Create Train Name)");
            addSuggestion(values, "@dest",
                    "@dest  ·  显示终点站名称 (Use Destination Station)");
            suggestionTarget = target;
            stationSuggestions = List.copyOf(values.values());
            selectedSuggestion = Math.max(0,
                    Math.min(selectedSuggestion, Math.max(0, stationSuggestions.size() - 1)));
            return;
        }
        if (target == quickLineColors) {
            addSuggestion(values, "#008542", "#008542  ·  Melbourne Green (Frankston / Werribee)");
            addSuggestion(values, "#279FD5", "#279FD5  ·  Melbourne Light Blue (Cranbourne / Pakenham)");
            addSuggestion(values, "#152C6B", "#152C6B  ·  Melbourne Dark Blue (Glen Waverley / Belgrave)");
            addSuggestion(values, "#FFB81C", "#FFB81C  ·  Melbourne Yellow (Sunbury / Craigieburn)");
            addSuggestion(values, "#D22630", "#D22630  ·  Melbourne Red (Mernda / Hurstbridge)");
            addSuggestion(values, "#F178AF", "#F178AF  ·  Melbourne Pink (Sandringham)");
            addSuggestion(values, "#D22630, #FFB81C",
                    "#D22630, #FFB81C  ·  2 Platforms (Plat 1 Red, Plat 2 Yellow)");
            addSuggestion(values, "#D22630, #152C6B, #FFB81C, #008542",
                    "#D22630, #152C6B, #FFB81C, #008542  ·  4 Platforms (Melbourne Central)");
            suggestionTarget = target;
            stationSuggestions = List.copyOf(values.values());
            selectedSuggestion = Math.max(0,
                    Math.min(selectedSuggestion, Math.max(0, stationSuggestions.size() - 1)));
            return;
        }
        if (target == template) {
            List<TrafficTemplateRepository.Template> allTemplates = new ArrayList<>(
                    TrafficTemplateRepository.availableTemplates());
            if (trafficRole == TrafficDisplayRole.ONBOARD) {
                allTemplates.sort(java.util.Comparator.comparingInt(
                        entry -> entry.id().startsWith("melbourne_cabin") ? 0 : 1));
            }
            for (TrafficTemplateRepository.Template entry : allTemplates) {
                addSuggestion(values, entry.id(), entry.id() + "  ·  " + entry.name());
            }
            boolean exactCurrent = values.containsKey(query);
            List<StationSuggestion> rankedTemplates = new ArrayList<>();
            for (StationSuggestion suggestion : values.values()) {
                String haystack = (suggestion.value() + " " + suggestion.label())
                        .toLowerCase(Locale.ROOT);
                if (query.isBlank() || exactCurrent || haystack.contains(query)) {
                    rankedTemplates.add(suggestion);
                }
            }
            suggestionTarget = target;
            stationSuggestions = List.copyOf(rankedTemplates.stream().limit(8).toList());
            selectedSuggestion = Math.max(0,
                    Math.min(selectedSuggestion, Math.max(0, stationSuggestions.size() - 1)));
            return;
        }
        String templateId = template == null ? initial.templateId(backSide) : template.getValue();
        Map<String, String> bindings = TrafficTemplateRepository.metadata(templateId)
                .stationBindings();
        if (target == stationTurnaround) {
            for (TrafficTemplateRepository.StationProfile station :
                    TrafficTemplateRepository.stationProfiles(templateId)) {
                String code = station.code().isBlank() ? station.displayName() : station.code();
                if (code.isBlank()) continue;
                String createName = bindings.getOrDefault(station.code(), "");
                String label = station.displayName().isBlank() ? code
                        : code + "  ·  " + station.displayName();
                if (!createName.isBlank()) label += "  →  " + createName;
                addSuggestion(values, code, label);
            }
        }
        for (Map.Entry<String, String> binding : bindings.entrySet()) {
            if (target == stationBinding) {
                addSuggestion(values, binding.getValue(),
                        binding.getValue() + "  ←  " + binding.getKey());
            } else {
                addSuggestion(values, binding.getKey(),
                        binding.getKey() + "  →  " + binding.getValue());
            }
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null) {
            for (TrafficStationLocator.StationMatch match : TrafficStationLocator.nearbyStations(
                    minecraft.level, pos, MineScreenConfig.CREATE_STATION_SCAN_RADIUS.get())) {
                String label = Component.translatable(
                        "screen.minescreen.traffic.station_suggestion_nearby",
                        match.createStationName(), Math.round(match.distance())).getString();
                addSuggestion(values, match.createStationName(), label);
            }
            if (target == stationTurnaround) {
                CreateTrainScheduleService.Snapshot schedule =
                        CreateTrainScheduleService.snapshotForDisplay(minecraft.level, pos,
                                templateId, stationBinding.getValue(),
                                initial.trafficCurrentStop(backSide), trainType.getValue(), "",
                                8).snapshot();
                for (CreateTrainScheduleService.Departure departure : schedule.departures()) {
                    addSuggestion(values, departure.origin(), departure.origin());
                    addSuggestion(values, departure.destination(), departure.destination());
                }
            }
        }
        if (movingEntityId >= 0 && target == stationTurnaround) {
            MovingStructureCompat.CarriageTrainStatus train =
                    MovingStructureCompat.carriageTrainStatus(initial.getLevel());
            if (train != null) {
                addSuggestion(values, train.stationName(), train.stationName());
                addSuggestion(values, train.terminalStation(), train.terminalStation());
                for (String stop : train.upcomingStops()) addSuggestion(values, stop, stop);
            }
        }
        List<StationSuggestion> ranked = new ArrayList<>();
        for (StationSuggestion suggestion : values.values()) {
            String haystack = (suggestion.value() + " " + suggestion.label())
                    .toLowerCase(Locale.ROOT);
            if (query.isBlank() || haystack.contains(query)) ranked.add(suggestion);
        }
        ranked.sort(java.util.Comparator
                .comparingInt((StationSuggestion suggestion) -> matchRank(suggestion, query))
                .thenComparing(StationSuggestion::label, String.CASE_INSENSITIVE_ORDER));
        suggestionTarget = target;
        stationSuggestions = List.copyOf(ranked.stream().limit(6).toList());
        selectedSuggestion = Math.max(0,
                Math.min(selectedSuggestion, Math.max(0, stationSuggestions.size() - 1)));
    }

    private static int matchRank(StationSuggestion suggestion, String query) {
        if (query.isBlank()) return 2;
        String value = suggestion.value().toLowerCase(Locale.ROOT);
        String label = suggestion.label().toLowerCase(Locale.ROOT);
        if (value.equals(query)) return 0;
        if (value.startsWith(query) || label.startsWith(query)) return 1;
        return 2;
    }

    private static void addSuggestion(Map<String, StationSuggestion> values, String value,
            String label) {
        String safe = value == null ? "" : value.trim();
        if (safe.isBlank()) return;
        values.putIfAbsent(safe.toLowerCase(Locale.ROOT),
                new StationSuggestion(safe, label == null ? safe : label));
    }

    private MineScreenEditBox focusedStationField() {
        if (template != null && template.visible && template.isFocused()) return template;
        if (line != null && line.visible && line.isFocused()
                && (quickLineColors.visible || melbourneTemplate(template.getValue())
                        || line.getValue().startsWith("@"))) return line;
        if (quickLineColors != null && quickLineColors.visible && quickLineColors.isFocused()) return quickLineColors;
        if (stationBinding != null && stationBinding.isFocused()) return stationBinding;
        if (stationTurnaround != null && stationTurnaround.isFocused()) return stationTurnaround;
        return null;
    }

    private boolean suggestionsVisibleOnCurrentPage(MineScreenEditBox target) {
        return target.visible;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        MineScreenEditBox target = focusedStationField();
        if (target != null && suggestionsVisibleOnCurrentPage(target)) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE && !stationSuggestions.isEmpty()) {
                setFocused(null);
                refreshStationSuggestions();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_TAB && !stationSuggestions.isEmpty()) {
                applySuggestion(target);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_DOWN && !stationSuggestions.isEmpty()) {
                selectedSuggestion = (selectedSuggestion + 1) % stationSuggestions.size();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_UP && !stationSuggestions.isEmpty()) {
                selectedSuggestion = Math.floorMod(selectedSuggestion - 1,
                        stationSuggestions.size());
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER && !stationSuggestions.isEmpty()) {
                applySuggestion(target);
                return true;
            }
        }
        boolean handled = super.keyPressed(keyCode, scanCode, modifiers);
        refreshStationSuggestions();
        return handled;
    }

    private void applySuggestion(MineScreenEditBox target) {
        StationSuggestion suggestion = stationSuggestions.get(selectedSuggestion);
        if (target == template) choose(suggestion.value());
        else target.setValue(suggestion.value());
        target.setCursorPosition(suggestion.value().length());
        error = Component.translatable("screen.minescreen.traffic.station_suggestion_selected",
                suggestion.label());
        messageColor = 0xFF62E6A7;
        setFocused(null);
        refreshStationSuggestions();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double logicalX = logicalMouseX(mouseX);
        double logicalY = logicalMouseY(mouseY);
        refreshStationSuggestions();
        if (suggestionTarget != null && suggestionsVisibleOnCurrentPage(suggestionTarget)
                && !stationSuggestions.isEmpty()) {
            int popupY = suggestionPopupY();
            int popupHeight = stationSuggestions.size() * 14;
            if (logicalX >= suggestionTarget.getX()
                    && logicalX < suggestionTarget.getX() + suggestionTarget.getWidth()
                    && logicalY >= popupY && logicalY < popupY + popupHeight) {
                selectedSuggestion = Math.max(0, Math.min(stationSuggestions.size() - 1,
                        ((int) logicalY - popupY) / 14));
                applySuggestion(suggestionTarget);
                return true;
            }
        }
        boolean handled = super.mouseClicked(mouseX, mouseY, button);
        refreshStationSuggestions();
        return handled;
    }

    @Override
    protected void templateChanged() {
        boolean live = requiresPlatformStation();
        boolean departures = live && stationMode == StationDisplayMode.STATION_NEXT;
        quickLineColors.visible = melbourneTemplate(template.getValue()) && (advanced || departures);
        line.visible = !advanced && !live || quickLineColors.visible;
        line.setY(top + (advanced ? 185 : live ? 148 : 78));
        quickLineColors.setY(line.getY());
        stationTurnaround.visible = advanced || departures && !quickLineColors.visible;
        trainType.visible = trafficRole == TrafficDisplayRole.PLATFORM && stationTurnaround.visible;
        boolean jr = jrSelected();
        transfers.visible = jr && !advanced;
        boolean station = transfers.visible && !cabinStyles() && stationMode != StationDisplayMode.STATION_MAP;
        track.visible = trackSide.visible = station;
        transfers.setX(left + (station ? 152 : 14));
        transfers.setWidth(station ? 158 : 296);
        // JR uses the notice row for transfers; TXT overlays remain available in Appearance.
        updatePicker(true, jr ? advanced : !advanced);
    }

    private void showPage() {
        boolean platform = trafficRole == TrafficDisplayRole.PLATFORM;
        boolean live = requiresPlatformStation();
        boolean map = live && stationMode == StationDisplayMode.STATION_MAP;
        boolean content = !advanced && !live;
        hideSuffixButton.visible = advanced;
        scanRadiusButton.visible = !advanced && live;
        templateChanged();
        destination.visible = current.visible = next.visible = eta.visible =
                status.visible = content;
        manualModeButton.visible = mapModeButton.visible = platform;
        nextModeButton.setX(left + (platform ? 114 : 14));
        nextModeButton.setWidth(platform ? 96 : 296);
        nextModeButton.active = platform;
        nextModeButton.setMessage(Component.translatable(TRAFFIC + (platform ? "mode_next" : "mode_onboard_auto")));
        manualModeButton.setSelected(stationMode == StationDisplayMode.MANUAL);
        nextModeButton.setSelected(stationMode == StationDisplayMode.STATION_NEXT);
        mapModeButton.setSelected(map);
        stationBinding.visible = bindStationButton.visible = clearBindingButton.visible = !advanced && live;
        clearBindingButton.active = !stationBinding.getValue().isBlank();
        stationTurnaround.setX(left + (platform ? 164 : 14));
        stationTurnaround.setWidth(platform ? 146 : 296);
        mapTemplate.visible = map && !advanced;
        textColor.visible = backgroundColor.visible = animationButton.visible = fontButton.visible = advanced;
        advancedButton.setMessage(Component.translatable(LCD + (advanced ? "back" : "advanced")));
        advancedButton.setSelected(advanced);
        exampleButton.visible = content && platform;
        exampleButton.setMessage(Component.translatable(LCD + (beforeExample == null ? "fill" : "undo")));
        setFocused(null);
        refreshStationSuggestions();
    }

    @Override
    public void tick() {
        super.tick();
        clearBindingButton.active = !stationBinding.getValue().isBlank();
        refreshStationSuggestions();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        renderResponsive(graphics, mouseX, mouseY, partialTick,
                (logicalX, logicalY, tick) -> renderLayer(graphics, logicalX, logicalY, tick));
    }

    private void renderLayer(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        panel(graphics, backSide ? title.copy().append(" · ").append(
                Component.translatable("screen.minescreen.back.editing")) : title);
        boolean live = requiresPlatformStation();
        boolean map = stationMode == StationDisplayMode.STATION_MAP;
        boolean onboard = trafficRole == TrafficDisplayRole.ONBOARD;
        if (advanced) {
            label(graphics, LCD + "foreground", 14, 66);
            label(graphics, LCD + "background", 164, 66);
            if (!quickLineColors.visible && !jrSelected()) {
                wrapped(graphics, Component.translatable(LCD + "colors_hint"), 14, 179, 296, 0xFF9EB0C4, 3);
            }
        } else if (live) {
            label(graphics, LCD + "station", 14, 66);
            if (map) label(graphics, TRAFFIC + "station_map_template", 14, 136);
        } else {
            label(graphics, TRAFFIC + "line", 14, 66);
            label(graphics, TRAFFIC + "destination", 164, 66);
            label(graphics, !onboard && jrSelected() ? LCD + "jr.now" : TRAFFIC + "current", 14, 101);
            label(graphics, TRAFFIC + "next", 164, 101);
            label(graphics, !onboard && jrSelected() ? LCD + "jr.eta" : TRAFFIC + "eta", 14, 136);
            label(graphics, TRAFFIC + "status", 164, 136);
        }
        if (quickLineColors.visible) {
            label(graphics, TRAFFIC + "line", 14, advanced ? 173 : 136);
            label(graphics, LCD + "line_colors", 164, advanced ? 173 : 136);
        }
        if (trainType.visible) label(graphics, TRAFFIC + "station_train_type", 14, 136);
        if (stationTurnaround.visible) label(graphics, LCD + "turnaround", onboard ? 14 : 164, 136);
        if (overlayTemplate.visible) label(graphics, LCD + "overlay", 14, 173);
        if (track.visible) {
            label(graphics, LCD + "jr.track", 14, 173);
            label(graphics, LCD + "jr.transfer", 152, 173);
        } else if (transfers.visible) label(graphics, LCD + "jr.routes", 14, 173);
        Preview type = live ? map ? Preview.MAP : Preview.DEPARTURES
                : onboard && !jrSelected() ? Preview.SAMPLE : Preview.CONTENT;
        var fields = live && !jrSelected() ? sampleData() : data();
        var previewData = jrSelected() && !onboard
                ? JrPlatformBoard.formatStations(fields, name -> LcdBoard.stationName(name, hideStationSuffix))
                : fields.withSuffixHidden(hideStationSuffix);
        preview(graphics, previewData, type,
                parseColor(textColor.getValue(), 0xFFFFFFFF),
                parseColor(backgroundColor.getValue(), 0xFF101820), fontSize / 100F);
        Component hint = quickLineColors.visible && advanced ? Component.translatable(LCD + "line_hint")
                : Component.translatable(live && !TrafficStationLocator.available()
                ? TRAFFIC + "quick_next_create_missing"
                : LCD + (live ? map ? "map_hint" : "live_hint" : onboard ? "onboard_hint" : "hint"));
        if (track.visible && (!live || track.isFocused())) hint = Component.translatable(LCD + "jr.track_hint");
        controls(graphics, mouseX, mouseY, partialTick, hint);
        renderStationSuggestions(graphics, mouseX, mouseY);
        graphics.flush();
    }

    private int suggestionPopupY() {
        int below = suggestionTarget.getY() + suggestionTarget.getHeight() + 1;
        int height = stationSuggestions.size() * 14;
        return below + height <= top + 245 ? below : suggestionTarget.getY() - 1 - height;
    }

    private void renderStationSuggestions(GuiGraphics graphics, int mouseX, int mouseY) {
        if (suggestionTarget == null || !suggestionsVisibleOnCurrentPage(suggestionTarget)
                || stationSuggestions.isEmpty()) return;
        int popupX = suggestionTarget.getX();
        int popupY = suggestionPopupY();
        int popupWidth = suggestionTarget.getWidth();
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 400);
        graphics.fill(popupX - 1, popupY - 1, popupX + popupWidth + 1,
                popupY + stationSuggestions.size() * 14 + 1, 0xFF0A0F16);
        for (int index = 0; index < stationSuggestions.size(); index++) {
            int rowY = popupY + index * 14;
            boolean hovered = mouseX >= popupX && mouseX < popupX + popupWidth
                    && mouseY >= rowY && mouseY < rowY + 14;
            int background = index == selectedSuggestion ? 0xFF294765
                    : hovered ? 0xFF203247 : 0xFF121B26;
            graphics.fill(popupX, rowY, popupX + popupWidth, rowY + 13, background);
            String label = font.plainSubstrByWidth(stationSuggestions.get(index).label(),
                    popupWidth - 10);
            graphics.drawString(font, label, popupX + 5, rowY + 3,
                    index == selectedSuggestion ? 0xFFF4F7FB : 0xFFC4D0DE, false);
        }
        graphics.pose().popPose();
    }

    private void cycleAnimation() {
        TextDisplayAnimation[] values = {TextDisplayAnimation.STATIC, TextDisplayAnimation.MARQUEE,
                TextDisplayAnimation.PULSE, TextDisplayAnimation.ALERT};
        animation = values[(indexOf(values, animation) + 1) % values.length];
        animationButton.setMessage(animationLabel());
    }

    @Override
    protected void imported(TrafficImportResult result) {
        applyImportedDefaults(result.defaults());
        beforeExample = null;
        if (stationMode == StationDisplayMode.STATION_MAP) mapTemplate.setValue(result.templateId());
        showPage();
    }

    @Override
    protected void openStationAliases() {
        Minecraft minecraft = Minecraft.getInstance();
        if (TrafficTemplateRepository.stationProfiles(template.getValue()).isEmpty()) {
            error = Component.translatable("screen.minescreen.station_alias.no_stations");
            messageColor = 0xFFFFC26B;
            return;
        }
        minecraft.setScreen(new StationAliasEditorScreen(template.getValue(), minecraft.level,
                pos, this));
    }

    private void applyImportedDefaults(TrafficImportResult.Defaults defaults) {
        if (!defaults.present()) return;
        line.setValue(defaults.line());
        quickLineColors.setValue("");
        destination.setValue(defaults.destination());
        current.setValue(defaults.currentStop());
        next.setValue(defaults.nextStop());
        eta.setValue(defaults.eta());
        status.setValue(defaults.status());
        transfers.setValue("");
    }

    private void cycleFontSize() {
        fontSize = switch (fontSize) {
            case 25 -> 50; case 50 -> 75; case 75 -> 100; case 100 -> 125;
            case 125 -> 150; case 150 -> 200; default -> 25;
        };
        fontButton.setMessage(fontLabel());
    }

    private void toggleHideSuffix() {
        hideStationSuffix = !hideStationSuffix;
        hideSuffixButton.setMessage(hideSuffixLabel());
    }

    private Component hideSuffixLabel() {
        return Component.translatable(hideStationSuffix
                ? "screen.minescreen.traffic.hide_suffix_on"
                : "screen.minescreen.traffic.hide_suffix_off");
    }

    private void cycleScanRadius() {
        int currentRadius = MineScreenConfig.CREATE_STATION_SCAN_RADIUS.get();
        int nextRadius = SCAN_RADIUS_STEPS[0];
        for (int step : SCAN_RADIUS_STEPS) {
            if (step > currentRadius) {
                nextRadius = step;
                break;
            }
        }
        MineScreenConfig.CREATE_STATION_SCAN_RADIUS.set(nextRadius);
        MineScreenConfig.SPEC.save();
        TrafficStationLocator.clearCache();
        scanRadiusButton.setMessage(scanRadiusLabel());
        error = Component.translatable("screen.minescreen.traffic.scan_radius_changed", nextRadius);
        messageColor = 0xFF4AA8FF;
        refreshStationSuggestions();
    }

    private Component scanRadiusLabel() {
        return Component.translatable("screen.minescreen.traffic.scan_radius",
                MineScreenConfig.CREATE_STATION_SCAN_RADIUS.get());
    }

    private void cycleBackMode() {
        backMode = backMode.next();
        backModeButton.setMessage(backModeLabel());
    }

    private void cycleTrafficRole() {
        if (movingEntityId >= 0) return;
        if (trafficRole == TrafficDisplayRole.PLATFORM) platformMode = stationMode;
        trafficRole = trafficRole == TrafficDisplayRole.PLATFORM
                ? TrafficDisplayRole.ONBOARD : TrafficDisplayRole.PLATFORM;
        if (trafficRole == TrafficDisplayRole.ONBOARD) {
            stationMode = StationDisplayMode.STATION_NEXT;
            error = Component.translatable("screen.minescreen.traffic.role_changed_onboard");
        } else {
            stationMode = platformMode == StationDisplayMode.TEXT_SEQUENCE ? StationDisplayMode.MANUAL : platformMode;
            error = Component.empty();
        }
        messageColor = 0xFF4AA8FF;
        roleButton.setMessage(roleLabel());
        alignMelbourneRole();
        showPage();
    }

    private void alignMelbourneRole() {
        var selected = TrafficTemplateRepository.resolve(template.getValue());
        var compatible = selected.forRole(cabinStyles());
        if (selected == compatible) return;
        template.setValue(compatible.id());
        if (!cabinStyles()) stationMode = StationDisplayMode.STATION_NEXT;
    }

    @Override
    protected boolean cabinStyles() {
        return trafficRole == TrafficDisplayRole.ONBOARD;
    }

    @Override
    protected void choose(String id) {
        super.choose(id);
        if (JrLcdStyle.find(id) != null && stationMode == StationDisplayMode.STATION_MAP) {
            selectStationMode(cabinStyles() ? StationDisplayMode.STATION_NEXT : StationDisplayMode.MANUAL);
        } else if (!cabinStyles() && melbourneTemplate(id) && !id.startsWith("melbourne_cabin")) {
            selectStationMode(StationDisplayMode.STATION_NEXT);
        }
    }

    private void selectStationMode(StationDisplayMode selected) {
        stationMode = selected;
        if (stationMode == StationDisplayMode.STATION_MAP
                && (mapTemplate.getValue().isBlank() || mapTemplate.getValue().equals("builtin_transit"))) {
            var selectedTemplate = TrafficTemplateRepository.resolve(template.getValue());
            if (selectedTemplate.rmpDiagram() != null || !selectedTemplate.scene().isEmpty()) {
                mapTemplate.setValue(selectedTemplate.id());
            }
        }
        error = Component.empty();
        advanced = false;
        showPage();
    }

    private void bindNearestStation() {
        if (trafficRole == TrafficDisplayRole.ONBOARD) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return;
        if (!TrafficStationLocator.available()) {
            error = Component.translatable("screen.minescreen.traffic.create_missing");
            messageColor = 0xFFFF6B6B;
            return;
        }
        TrafficStationLocator.StationMatch match = TrafficStationLocator.resolveNearby(
                minecraft.level, pos, "", MineScreenConfig.CREATE_STATION_SCAN_RADIUS.get());
        if (match == null) {
            error = Component.translatable("screen.minescreen.traffic.auto_bind_not_found");
            messageColor = 0xFFFF6B6B;
            return;
        }
        stationBinding.setValue(match.createStationName());
        clearBindingButton.active = true;
        CreateTrainScheduleService.Snapshot snapshot = CreateTrainScheduleService.snapshot(
                minecraft.level, match.position(), trainType.getValue(), 4);
        if (snapshot.stationName().isBlank()) {
            error = Component.translatable("screen.minescreen.traffic.auto_bind_syncing",
                    match.createStationName());
            messageColor = 0xFF4AA8FF;
        } else if (!snapshot.departures().isEmpty()) {
            error = Component.translatable("screen.minescreen.traffic.auto_bind_test_success",
                    match.createStationName(), snapshot.departures().size());
            messageColor = 0xFF62E6A7;
        } else {
            error = Component.translatable("screen.minescreen.traffic.auto_bind_test_empty",
                    match.createStationName()).append(" ").append(departureDiagnostic(snapshot));
            messageColor = 0xFFFFC26B;
        }
    }

    private void clearStationBinding() {
        stationBinding.setValue("");
        clearBindingButton.active = false;
        error = Component.translatable("screen.minescreen.traffic.binding_cleared");
        messageColor = 0xFFFFC26B;
        refreshStationSuggestions();
    }

    private Component departureDiagnostic(CreateTrainScheduleService.Snapshot snapshot) {
        return switch (snapshot.departureState(trainType.getValue())) {
            case NO_TRAINS -> Component.translatable("screen.minescreen.station.no_trains");
            case NO_ACTIVE_SCHEDULES -> Component.translatable(
                    "screen.minescreen.station.no_active_schedules");
            case FILTER_NO_MATCH -> Component.translatable(
                    "screen.minescreen.station.filter_no_match", trainType.getValue());
            case NO_STATION_PREDICTIONS, AVAILABLE -> Component.translatable(
                    "screen.minescreen.station.no_station_predictions");
        };
    }

    @Override
    protected void submit(boolean close) {
        if (save(close) && !close) {
            error = Component.translatable(LCD + "applied");
            messageColor = 0xFF62E6A7;
        }
    }

    private boolean save(boolean close) {
        alignMelbourneRole();
        if (!prepareWorkflowForSave()) return false;
        String savedStatus = status.getValue();
        if (jrSelected()) {
            if (!validTransfers(savedStatus)) {
                advanced = false;
                showPage();
                setFocused(transfers);
                return false;
            }
            savedStatus = new JrTransfers(savedStatus, transfers.getValue()).encode();
        }
        String combinedLine = line.getValue();
        if (jrSelected()) {
            combinedLine = new JrPlatformBoard.Sign(combinedLine, track.getValue(), trackRight).encode();
        }
        if (melbourneTemplate(template.getValue())) {
            for (String color : quickLineColors.getValue().split("[,;/]")) {
                if (!color.isBlank() && parseColorStrict(color) == null) {
                    advanced = true;
                    showPage();
                    setFocused(quickLineColors);
                    error = Component.translatable(LCD + "error_line_colors");
                    messageColor = 0xFFFF6B6B;
                    return false;
                }
            }
            combinedLine = initialLine.encode(combinedLine, quickLineColors.getValue());
        }
        if (!TextDisplayBlockEntity.validTrafficField(combinedLine) || !valid(destination)
                || !valid(current) || !valid(next) || !valid(eta)
                || !valid(status) || !valid(template) || !valid(overlayTemplate)
                || !valid(trainType)
                || !valid(mapTemplate) || !valid(stationBinding)
                || !valid(stationTurnaround)) {
            error = Component.translatable("screen.minescreen.traffic.error_field");
            messageColor = 0xFFFF6B6B;
            return false;
        }
        Integer foreground = parseColorStrict(textColor.getValue());
        Integer background = parseColorStrict(backgroundColor.getValue());
        if (foreground == null || background == null) {
            advanced = true;
            showPage();
            setFocused(foreground == null ? textColor : backgroundColor);
            error = Component.translatable("screen.minescreen.text_display.error_color");
            messageColor = 0xFFFF6B6B;
            return false;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return false;
        if (movingEntityId >= 0) {
            PacketDistributor.sendToServer(new MovingTrafficDisplayUpdatePayload(movingEntityId,
                    pos, combinedLine, destination.getValue(), current.getValue(),
                    next.getValue(), eta.getValue(), savedStatus, template.getValue(),
                    overlayTemplate.getValue(), foreground, background, animation, 1.0F,
                    fontSize, backSide, backMode,
                    trafficRole, stationMode, savedStationBinding(), trainType.getValue(),
                    stationTurnaround.getValue(), mapTemplate.getValue(), hideStationSuffix));
        } else {
            PacketDistributor.sendToServer(new TrafficDisplayUpdatePayload(
                    minecraft.level.dimension().location(), pos, combinedLine,
                    destination.getValue(), current.getValue(), next.getValue(), eta.getValue(),
                    savedStatus, template.getValue(), overlayTemplate.getValue(),
                    foreground, background, animation, 1.0F, fontSize, backSide, backMode,
                    trafficRole, stationMode,
                    savedStationBinding(),
                    trainType.getValue(), stationTurnaround.getValue(), mapTemplate.getValue(), hideStationSuffix));
        }
        if (close) onClose();
        return true;
    }

    /**
     * Live fixed boards are made deterministic at save time. Leaving the station field blank is a
     * useful shorthand, but persisting an explicit nearby Create name prevents a board from
     * switching stations later when another platform is built inside the scan radius.
     */
    private boolean prepareWorkflowForSave() {
        if (template.getValue().isBlank()) template.setValue("builtin_transit");
        if (stationMode == StationDisplayMode.TEXT_SEQUENCE) {
            stationMode = trafficRole == TrafficDisplayRole.ONBOARD
                    ? StationDisplayMode.STATION_NEXT : StationDisplayMode.MANUAL;
        }
        if (trafficRole == TrafficDisplayRole.ONBOARD
                || stationMode == StationDisplayMode.MANUAL) return true;
        if (!TrafficStationLocator.available()) {
            advanced = false;
            showPage();
            error = Component.translatable("screen.minescreen.traffic.quick_next_create_missing");
            messageColor = 0xFFFF6B6B;
            return false;
        }
        if (!stationBinding.getValue().isBlank()) return true;
        Minecraft minecraft = Minecraft.getInstance();
        TrafficStationLocator.StationMatch match = minecraft.level == null ? null
                : TrafficStationLocator.resolveNearby(minecraft.level, pos, "",
                        MineScreenConfig.CREATE_STATION_SCAN_RADIUS.get());
        if (match == null) {
            advanced = false;
            showPage();
            error = Component.translatable("screen.minescreen.traffic.save_needs_station");
            messageColor = 0xFFFF6B6B;
            return false;
        }
        stationBinding.setValue(match.createStationName());
        return true;
    }

    private boolean valid(MineScreenEditBox box) {
        return TextDisplayBlockEntity.validTrafficField(box.getValue());
    }

    private Component animationLabel() {
        return Component.translatable("screen.minescreen.text_display.animation",
                Component.translatable("screen.minescreen.text_display.animation."
                        + animation.name().toLowerCase(java.util.Locale.ROOT)));
    }

    private Component fontLabel() {
        return Component.translatable("screen.minescreen.text_display.font_size", fontSize);
    }

    private boolean requiresPlatformStation() {
        return trafficRole == TrafficDisplayRole.PLATFORM
                && (stationMode == StationDisplayMode.STATION_NEXT
                        || stationMode == StationDisplayMode.STATION_MAP);
    }

    private String savedStationBinding() {
        return trafficRole == TrafficDisplayRole.ONBOARD ? "" : stationBinding.getValue();
    }

    private Component roleLabel() {
        Component role = Component.translatable(trafficRole == TrafficDisplayRole.ONBOARD
                ? "screen.minescreen.traffic.role.onboard"
                : "screen.minescreen.traffic.role.platform");
        return Component.translatable(movingEntityId >= 0
                ? "screen.minescreen.traffic.role_locked"
                : "screen.minescreen.traffic.role", role);
    }

    private Component backModeLabel() {
        return Component.translatable("screen.minescreen.back.mode",
                Component.translatable("screen.minescreen.back.mode."
                        + backMode.name().toLowerCase(java.util.Locale.ROOT)));
    }

    private static int indexOf(TextDisplayAnimation[] values, TextDisplayAnimation target) {
        for (int index = 0; index < values.length; index++) {
            if (values[index] == target) return index;
        }
        return 0;
    }

    private record StationSuggestion(String value, String label) {
    }

    private static String colorString(int color) { return String.format("#%08X", color); }
    private static int parseColor(String value, int fallback) {
        Integer parsed = parseColorStrict(value);
        return parsed == null ? fallback : parsed;
    }
    private static Integer parseColorStrict(String value) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.startsWith("#")) normalized = normalized.substring(1);
        if (normalized.length() == 6) normalized = "FF" + normalized;
        if (normalized.length() != 8) return null;
        try { return (int) Long.parseLong(normalized, 16); }
        catch (NumberFormatException ignored) { return null; }
    }
}
