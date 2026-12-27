package dev.minescreen.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.lwjgl.glfw.GLFW;

import dev.minescreen.TrainServiceProfile;
import dev.minescreen.network.TrainProfileSyncPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.network.chat.Component;

/**
 * Three-tab per-train service profile configurator.
 *
 * <p>Tab 1: Route & Line (line name, model, hex color + swatches, stopping pattern, circuit vs.
 * out-and-back, and expandable scrollable turnaround/apex station selector).<br>
 * Tab 2: Manual Route Chain (ordered STOP/SKIP station list with schedule import & reorder).<br>
 * Tab 3: Extra Attributes (extensible key-value metadata exposed as {@code ${attr.<key>}}).</p>
 */
public final class TrainConfiguratorScreen extends ResponsiveMineScreen {
    private static final String UI = "screen.minescreen.train_configurator.";
    private static final int PANEL_W = 460;
    private static final int PANEL_H = 304;
    private static final int SIDEBAR_W = 132;

    private static final int[] COLOR_PRESETS = {
            0xFF008542, // Metro Green (Belgrave/Lilydale)
            0xFF0072CE, // Metro Blue (Craigieburn/Upfield)
            0xFFFFBE00, // Metro Yellow (Sunbury)
            0xFFEC008C, // Metro Pink (Sandringham)
            0xFFEF4135, // Metro Red (Mernda/Hurstbridge)
            0xFF00AEEF, // Cyan (Pakenham/Cranbourne)
            0xFF8E24AA, // Purple (V/Line)
            0xFFFF6F00, // Orange
            0xFF2E7D32, // Forest
            0xFF546E7A  // Slate
    };

    private UUID selectedTrainId;
    private int activeTab = 0; // 0=Route & Line, 1=Manual Route Chain, 2=Extra Attributes

    // Working copy of selected train's profile
    private String editLineName = "";
    private String editTrainModel = "";
    private int editLineColor = 0;
    private TrainServiceProfile.StoppingPattern editPattern =
            TrainServiceProfile.StoppingPattern.AUTO;
    private boolean editCircuit = false;
    private final List<String> editTurnarounds = new ArrayList<>();
    private final List<TrainServiceProfile.RouteStopEntry> editChain = new ArrayList<>();
    private final Map<String, String> editAttributes = new LinkedHashMap<>();
    private final Map<String, String> editTerminusNames = new LinkedHashMap<>();
    private final List<String> activeTermini = new ArrayList<>();
    private final List<EditBox> terminusBoxes = new ArrayList<>();

    // UI state & scroll offsets
    private int trainListScroll = 0;
    private boolean turnaroundDropdownOpen = false;
    private int turnaroundScroll = 0;
    private int chainScroll = 0;
    private int attrScroll = 0;
    private String statusBanner = "";
    private boolean loaded;
    private String pendingStation = "";
    private String pendingKey = "";
    private String pendingValue = "";
    private String colorDraft = "";

    // Widgets
    private EditBox lineNameBox;
    private EditBox trainModelBox;
    private MineScreenEditBox colorHexBox;
    private Button patternButton;
    private Button circuitButton;
    private Button turnaroundToggleButton;

    private EditBox chainStationBox;
    private EditBox attrKeyBox;
    private EditBox attrValBox;

    private int panelX;
    private int panelY;
    private int contentX;
    private int contentW;

    public TrainConfiguratorScreen(UUID initialTrainId) {
        super(Component.translatable("screen.minescreen.train_configurator.title"));
        this.selectedTrainId = initialTrainId;
    }

    @Override
    protected void init() {
        if (lineNameBox != null) captureCurrentInputs();
        configureResponsiveLayout(PANEL_W + 12, PANEL_H + 12);
        panelX = (layoutWidth() - PANEL_W) / 2;
        panelY = (layoutHeight() - PANEL_H) / 2;
        contentX = panelX + SIDEBAR_W + 10;
        contentW = PANEL_W - SIDEBAR_W - 18;

        ClientTrainProfileState.setOnSyncListener(() -> {
            if (minecraft != null) {
                minecraft.execute(this::onServerSync);
            }
        });

        List<TrainProfileSyncPayload.TrainSummary> trains = ClientTrainProfileState.trains();
        if (selectedTrainId == null && !trains.isEmpty()) {
            selectedTrainId = trains.getFirst().trainId();
            loadProfile(selectedTrainId);
        } else if (selectedTrainId != null && !loaded) {
            loadProfile(selectedTrainId);
        }

        rebuildWidgetsForTab();
    }

    private void onServerSync() {
        List<TrainProfileSyncPayload.TrainSummary> trains = ClientTrainProfileState.trains();
        if (selectedTrainId == null && !trains.isEmpty()) {
            selectedTrainId = trains.getFirst().trainId();
            loadProfile(selectedTrainId);
            rebuildWidgetsForTab();
        }
    }

    @Override
    public void removed() {
        ClientTrainProfileState.setOnSyncListener(null);
        super.removed();
    }

    private void loadProfile(UUID trainId) {
        loadDraft(ClientTrainProfileState.profile(trainId));
    }

    private void loadDraft(TrainServiceProfile profile) {
        loaded = true;
        pendingStation = pendingKey = pendingValue = "";
        colorDraft = profile.lineColor() == 0 ? "" : formatHex(profile.lineColor());
        editLineName = profile.lineName();
        editTrainModel = profile.trainModel();
        editLineColor = profile.lineColor();
        editPattern = profile.stoppingPattern();
        editCircuit = profile.circuitRoute();
        editTurnarounds.clear();
        editTurnarounds.addAll(profile.turnaroundStations());
        editChain.clear();
        editChain.addAll(profile.manualRouteChain());
        editAttributes.clear();
        editAttributes.putAll(profile.customAttributes());
        editTerminusNames.clear();
        editTerminusNames.putAll(profile.terminusLineNames());
        turnaroundDropdownOpen = false;
        turnaroundScroll = 0;
        chainScroll = 0;
        attrScroll = 0;
        statusBanner = "";
    }

    private void captureCurrentInputs() {
        if (lineNameBox != null) editLineName = lineNameBox.getValue().trim();
        if (trainModelBox != null) editTrainModel = trainModelBox.getValue().trim();
        if (colorHexBox != null) {
            int parsed = parseHexColor(colorHexBox.getValue());
            if (parsed != 0 || colorHexBox.getValue().trim().isEmpty()) {
                editLineColor = parsed;
            }
        }
        for (int i = 0; i < Math.min(activeTermini.size(), terminusBoxes.size()); i++) {
            String st = activeTermini.get(i);
            String val = terminusBoxes.get(i).getValue().trim();
            if (val.isBlank()) {
                editTerminusNames.remove(st);
            } else {
                editTerminusNames.put(st, val);
            }
        }
    }

    private void rebuildWidgetsForTab() {
        clearWidgets();

        int tabY = panelY + 26;
        int tabW = (contentW - 8) / 3;
        String[] tabs = {"route", "chain", "attrs"};
        for (int i = 0; i < tabs.length; i++) {
            int tab = i;
            var button = addRenderableWidget(MineScreenButton.create(Component.translatable(UI + "tab." + tabs[i]),
                    b -> {
                        captureCurrentInputs();
                        activeTab = tab;
                        turnaroundDropdownOpen = false;
                        rebuildWidgetsForTab();
                    }, contentX + (tabW + 4) * i, tabY, tabW, 18));
            button.setSelected(activeTab == tab);
            button.active = activeTab != tab && selectedTrainId != null;
        }
        int footerY = panelY + PANEL_H - 24;
        addRenderableWidget(MineScreenButton.create(Component.translatable(UI + "reset"),
                b -> confirm("reset", () -> {
                    ClientTrainProfileState.sendUpdate(selectedTrainId, TrainServiceProfile.EMPTY);
                    loadDraft(TrainServiceProfile.EMPTY);
                    statusBanner = Component.translatable(UI + "status.reset").getString();
                    rebuildWidgetsForTab();
                }), contentX, footerY, 76, 18)).active = selectedTrainId != null;
        addRenderableWidget(MineScreenButton.create(Component.translatable("gui.back"),
                b -> onClose(), contentX + contentW - 172, footerY, 76, 18));
        addRenderableWidget(MineScreenButton.create(Component.translatable(UI + "save"),
                b -> saveProfile(), contentX + contentW - 90, footerY, 90, 18).primary()).active = selectedTrainId != null;

        lineNameBox = null;
        trainModelBox = null;
        colorHexBox = null;
        patternButton = null;
        circuitButton = null;
        turnaroundToggleButton = null;
        chainStationBox = null;
        attrKeyBox = null;
        attrValBox = null;
        activeTermini.clear();
        terminusBoxes.clear();

        if (selectedTrainId == null) return;
        int bodyY = tabY + 26;
        if (activeTab == 0) {
            buildRouteTab(bodyY);
        } else if (activeTab == 1) {
            buildChainTab(bodyY);
        } else {
            buildAttributesTab(bodyY);
        }
    }

    private void buildRouteTab(int y) {
        int halfW = (contentW - 8) / 2;

        // Row 1: Line Name + Train Model
        lineNameBox = new MineScreenEditBox(font, contentX, y + 11, halfW, 16,
                Component.translatable("screen.minescreen.train_configurator.line_name"));
        lineNameBox.setMaxLength(TrainServiceProfile.MAX_LINE_NAME_LENGTH);
        lineNameBox.setValue(editLineName);
        addRenderableWidget(lineNameBox);

        trainModelBox = new MineScreenEditBox(font, contentX + halfW + 8, y + 11, halfW, 16,
                Component.translatable("screen.minescreen.train_configurator.train_model"));
        trainModelBox.setMaxLength(TrainServiceProfile.MAX_MODEL_LENGTH);
        trainModelBox.setValue(editTrainModel);
        addRenderableWidget(trainModelBox);

        // Row 2: Line Color hex + Auto button (+ preset swatches drawn & clicked directly)
        int colorY = y + 34;
        colorHexBox = new MineScreenEditBox(font, contentX, colorY + 11, 74, 16,
                Component.translatable("screen.minescreen.train_configurator.line_color"));
        colorHexBox.setMaxLength(9);
        colorHexBox.setHint(Component.literal("#RRGGBB"));
        colorHexBox.setValue(colorDraft);
        colorHexBox.setResponder(val -> {
            colorDraft = val;
            int parsed = parseHexColor(val);
            if (parsed != 0 || val.trim().isEmpty()) {
                editLineColor = parsed;
            }
        });
        addRenderableWidget(colorHexBox);

        addRenderableWidget(MineScreenButton.create(
                Component.translatable(UI + "color_auto"),
                btn -> {
                    editLineColor = 0;
                    if (colorHexBox != null) colorHexBox.setValue("");
                }, contentX + 78, colorY + 10, 40, 18));

        // Row 3: Stopping Pattern + Circuit / Out-and-Back toggle
        int patY = y + 70;
        patternButton = addRenderableWidget(MineScreenButton.create(patternLabel(), btn -> {
            editPattern = editPattern.next();
            btn.setMessage(patternLabel());
        }, contentX, patY, halfW, 18));

        circuitButton = addRenderableWidget(MineScreenButton.create(circuitLabel(), btn -> {
            captureCurrentInputs();
            editCircuit = !editCircuit;
            turnaroundDropdownOpen = false;
            rebuildWidgetsForTab();
        }, contentX + halfW + 8, patY, halfW, 18));

        // Row 4: Turnaround / Apex dropdown button
        int turnY = y + 95;
        turnaroundToggleButton = addRenderableWidget(MineScreenButton.create(turnaroundButtonLabel(),
                btn -> {
                    turnaroundDropdownOpen = !turnaroundDropdownOpen;
                    turnaroundScroll = 0;
                }, contentX, turnY + 11, contentW, 18));

        // Row 5: Per-Terminus Line Names (Out-and-Back only; Circuit uses single Line Name)
        if (!editCircuit) {
            resolveActiveTermini();
            int termBaseY = y + 144;
            int shown = Math.min(4, activeTermini.size());
            for (int i = 0; i < shown; i++) {
                String station = activeTermini.get(i);
                int col = i % 2;
                int row = i / 2;
                int bx = contentX + col * (halfW + 8);
                int by = termBaseY + row * 32 + 10;
                EditBox box = new MineScreenEditBox(font, bx, by, halfW, 16,
                        Component.literal(station));
                box.setMaxLength(TrainServiceProfile.MAX_LINE_NAME_LENGTH);
                box.setValue(lookupTerminusName(station));
                addRenderableWidget(box);
                terminusBoxes.add(box);
            }
        }
    }

    private void resolveActiveTermini() {
        activeTermini.clear();
        TrainProfileSyncPayload.TrainSummary summary = selectedSummary();
        List<String> stops = summary == null ? List.of() : summary.scheduleStops();
        if (!editTurnarounds.isEmpty()) {
            if (editTurnarounds.size() == 1 && !stops.isEmpty()
                    && !stops.getFirst().equalsIgnoreCase(editTurnarounds.getFirst())) {
                activeTermini.add(stops.getFirst());
            }
            for (String t : editTurnarounds) {
                if (activeTermini.stream().noneMatch(s -> s.equalsIgnoreCase(t))) {
                    activeTermini.add(t);
                }
            }
        } else if (stops.size() >= 2) {
            activeTermini.add(stops.getFirst());
            String opposite = stops.get(stops.size() / 2);
            if (!opposite.equalsIgnoreCase(stops.getFirst())) {
                activeTermini.add(opposite);
            } else if (!stops.getLast().equalsIgnoreCase(stops.getFirst())) {
                activeTermini.add(stops.getLast());
            }
        } else if (stops.size() == 1) {
            activeTermini.add(stops.getFirst());
        }
        for (String existingKey : editTerminusNames.keySet()) {
            if (activeTermini.size() >= 4) break;
            if (activeTermini.stream().noneMatch(s -> s.equalsIgnoreCase(existingKey))) {
                activeTermini.add(existingKey);
            }
        }
    }

    private String lookupTerminusName(String station) {
        for (Map.Entry<String, String> entry : editTerminusNames.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(station)) {
                return entry.getValue();
            }
        }
        return "";
    }

    private void buildChainTab(int y) {
        // Row 1: Station input + Add + Schedule + Clear
        int inputW = contentW - 166;
        chainStationBox = new MineScreenEditBox(font, contentX, y, Math.max(60, inputW), 16,
                Component.translatable("screen.minescreen.train_configurator.station_input"));
        chainStationBox.setMaxLength(TrainServiceProfile.MAX_STATION_LENGTH);
        chainStationBox.setHint(Component.translatable(UI + "station_input"));
        chainStationBox.setValue(pendingStation);
        chainStationBox.setResponder(value -> pendingStation = value);
        addRenderableWidget(chainStationBox);
        int bx = contentX + inputW + 4;
        addRenderableWidget(MineScreenButton.create(Component.translatable(UI + "add"),
                b -> addStation(), bx, y - 1, 44, 18));
        var summary = selectedSummary();
        addRenderableWidget(MineScreenButton.create(Component.translatable(UI + "schedule"), b -> {
            Runnable replace = () -> {
                editChain.clear();
                for (String stop : summary.scheduleStops()) {
                    if (editChain.size() >= TrainServiceProfile.MAX_ROUTE_CHAIN) break;
                    editChain.add(new TrainServiceProfile.RouteStopEntry(stop, false));
                }
                chainScroll = 0;
            };
            if (editChain.isEmpty()) replace.run();
            else confirm("replace", replace);
        }, bx + 48, y - 1, 70, 18)).active = summary != null && !summary.scheduleStops().isEmpty();
        addRenderableWidget(MineScreenButton.create(Component.translatable(UI + "clear"), b -> {
            if (!editChain.isEmpty()) confirm("clear", () -> {
                editChain.clear();
                chainScroll = 0;
            });
        }, bx + 122, y - 1, 40, 18));
    }

    private void addStation() {
        String name = pendingStation.trim();
        if (name.isEmpty() || editChain.size() >= TrainServiceProfile.MAX_ROUTE_CHAIN) return;
        editChain.add(new TrainServiceProfile.RouteStopEntry(name, false));
        chainStationBox.setValue("");
        chainScroll = Math.max(0, editChain.size() - (PANEL_H - 30 - 76) / 18);
    }

    private void buildAttributesTab(int y) {
        int keyW = 96;
        int valW = contentW - keyW - 54;
        attrKeyBox = new MineScreenEditBox(font, contentX, y + 11, keyW, 16,
                Component.translatable("screen.minescreen.train_configurator.attr_key"));
        attrKeyBox.setMaxLength(TrainServiceProfile.MAX_ATTR_KEY_LENGTH);
        attrKeyBox.setValue(pendingKey);
        attrKeyBox.setResponder(value -> pendingKey = value);
        addRenderableWidget(attrKeyBox);

        attrValBox = new MineScreenEditBox(font, contentX + keyW + 4, y + 11, Math.max(60, valW), 16,
                Component.translatable("screen.minescreen.train_configurator.attr_val"));
        attrValBox.setMaxLength(TrainServiceProfile.MAX_ATTR_VALUE_LENGTH);
        attrValBox.setValue(pendingValue);
        attrValBox.setResponder(value -> pendingValue = value);
        addRenderableWidget(attrValBox);
        addRenderableWidget(MineScreenButton.create(Component.translatable(UI + "add"),
                b -> addAttribute(), contentX + contentW - 44, y + 10, 44, 18));
    }

    private void addAttribute() {
        String key = pendingKey.trim();
        if (key.isEmpty() || !editAttributes.containsKey(key)
                && editAttributes.size() >= TrainServiceProfile.MAX_ATTRIBUTES) return;
        editAttributes.put(key, pendingValue.trim());
        attrKeyBox.setValue("");
        attrValBox.setValue("");
    }

    private void confirm(String action, Runnable accept) {
        captureCurrentInputs();
        minecraft.setScreen(new ConfirmScreen(yes -> {
            minecraft.setScreen(this);
            if (yes) accept.run();
        }, title, Component.translatable(UI + "confirm." + action)));
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE && turnaroundDropdownOpen) {
            turnaroundDropdownOpen = false;
            return true;
        }
        if (key == GLFW.GLFW_KEY_S && hasControlDown()) {
            saveProfile();
            return true;
        }
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            if (chainStationBox != null && chainStationBox.isFocused()) {
                addStation();
                return true;
            }
            if (attrKeyBox != null && attrKeyBox.isFocused()) {
                setFocused(attrValBox);
                return true;
            }
            if (attrValBox != null && attrValBox.isFocused()) {
                addAttribute();
                setFocused(attrKeyBox);
                return true;
            }
        }
        return super.keyPressed(key, scan, modifiers);
    }

    private void saveProfile() {
        if (selectedTrainId == null) return;
        captureCurrentInputs();
        if (!colorDraft.isBlank() && parseHexColor(colorDraft) == 0) {
            activeTab = 0;
            rebuildWidgetsForTab();
            setFocused(colorHexBox);
            return;
        }
        TrainServiceProfile profile = new TrainServiceProfile(
                editLineName,
                editLineColor,
                editPattern,
                new ArrayList<>(editTurnarounds),
                editTrainModel,
                new LinkedHashMap<>(editAttributes),
                editCircuit,
                new ArrayList<>(editChain),
                new LinkedHashMap<>(editTerminusNames));
        ClientTrainProfileState.sendUpdate(selectedTrainId, profile);
        statusBanner = Component.translatable(
                "screen.minescreen.train_configurator.status.saved").getString();
    }

    private Component patternLabel() {
        String key = switch (editPattern) {
            case AUTO -> "screen.minescreen.train_configurator.pattern.auto";
            case ALL_STATIONS -> "screen.minescreen.train_configurator.pattern.all_stations";
            case LIMITED_EXPRESS -> "screen.minescreen.train_configurator.pattern.limited_express";
            case EXPRESS -> "screen.minescreen.train_configurator.pattern.express";
            case CUSTOM -> "screen.minescreen.train_configurator.pattern.custom";
        };
        return Component.translatable("screen.minescreen.train_configurator.pattern",
                Component.translatable(key));
    }

    private Component circuitLabel() {
        return Component.translatable(editCircuit
                ? "screen.minescreen.train_configurator.mode.circuit"
                : "screen.minescreen.train_configurator.mode.out_and_back");
    }

    private Component turnaroundButtonLabel() {
        String arrow = turnaroundDropdownOpen ? " ▲" : " ▼";
        if (editTurnarounds.isEmpty()) {
            return Component.literal(Component.translatable(
                    "screen.minescreen.train_configurator.turnarounds_auto").getString() + arrow);
        }
        String joined = String.join(", ", editTurnarounds);
        if (joined.length() > 36) joined = joined.substring(0, 33) + "...";
        return Component.literal(joined + arrow);
    }

    private TrainProfileSyncPayload.TrainSummary selectedSummary() {
        if (selectedTrainId == null) return null;
        for (TrainProfileSyncPayload.TrainSummary summary : ClientTrainProfileState.trains()) {
            if (summary.trainId().equals(selectedTrainId)) return summary;
        }
        return null;
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        // 1.21.1: render background once at the start, then draw panels and children manually
        // so blur is never applied twice over our text.
        renderBackground(guiGraphics, mouseX, mouseY, partialTick);

        renderResponsive(guiGraphics, mouseX, mouseY, partialTick,
                (x, y, tick) -> renderPanel(guiGraphics, x, y, tick));
    }

    private void renderPanel(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        // Main outer frame
        guiGraphics.fill(panelX - 1, panelY - 1, panelX + PANEL_W + 1, panelY + PANEL_H + 1,
                0xFF3A4452);
        guiGraphics.fill(panelX, panelY, panelX + PANEL_W, panelY + PANEL_H, 0xF0141920);

        // Left sidebar background
        guiGraphics.fill(panelX, panelY, panelX + SIDEBAR_W, panelY + PANEL_H, 0xF00E1318);
        guiGraphics.fill(panelX + SIDEBAR_W, panelY, panelX + SIDEBAR_W + 1, panelY + PANEL_H,
                0xFF2B3542);

        // Sidebar title
        guiGraphics.drawString(font, Component.translatable(
                "screen.minescreen.train_configurator.trains"), panelX + 8, panelY + 8,
                0xFFE2E8F0, false);

        renderTrainSidebar(guiGraphics, mouseX, mouseY);

        // Right header
        TrainProfileSyncPayload.TrainSummary sel = selectedSummary();
        String headerName = sel != null && !sel.trainName().isBlank() ? sel.trainName()
                : selectedTrainId != null ? selectedTrainId.toString().substring(0, 8)
                : Component.translatable("screen.minescreen.train_configurator.no_train")
                        .getString();
        boolean invalidColor = !colorDraft.isBlank() && parseHexColor(colorDraft) == 0;
        if (colorHexBox != null) colorHexBox.setInvalid(invalidColor);
        String banner = invalidColor ? Component.translatable(UI + "color_error").getString() : statusBanner;
        guiGraphics.drawString(font, font.plainSubstrByWidth(headerName,
                contentW - font.width(banner) - 6), contentX, panelY + 8, 0xFFFFFFFF, false);
        guiGraphics.drawString(font, banner, contentX + contentW - font.width(banner), panelY + 8,
                invalidColor ? 0xFFFF7878 : 0xFF66BB6A, false);

        // Render active tab static labels & custom lists
        int bodyY = panelY + 52;
        if (selectedTrainId == null) {
            guiGraphics.drawWordWrap(font, Component.translatable(UI + "empty_hint"),
                    contentX, bodyY + 12, contentW, 0xFFB6C9DB);
        } else if (activeTab == 0) {
            renderRouteTabDecorations(guiGraphics, bodyY, mouseX, mouseY);
        } else if (activeTab == 1) {
            renderChainList(guiGraphics, bodyY + 24, mouseX, mouseY);
        } else {
            renderAttributesList(guiGraphics, bodyY, mouseX, mouseY);
        }

        // Render child widgets manually (no super.render!)
        for (Renderable renderable : this.renderables) {
            renderable.render(guiGraphics, mouseX, mouseY, partialTick);
        }

        // Render turnaround dropdown strictly on top of all widgets and button text
        if (activeTab == 0 && turnaroundDropdownOpen) {
            guiGraphics.flush();
            guiGraphics.pose().pushPose();
            guiGraphics.pose().translate(0.0F, 0.0F, 400.0F);
            renderTurnaroundDropdown(guiGraphics, bodyY + 125, mouseX, mouseY);
            guiGraphics.flush();
            guiGraphics.pose().popPose();
        }
    }

    private void renderTrainSidebar(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        List<TrainProfileSyncPayload.TrainSummary> trains = ClientTrainProfileState.trains();
        int listTop = panelY + 22;
        int listH = PANEL_H - 28;
        int rowH = 20;
        int visible = Math.max(1, listH / rowH);
        int maxScroll = Math.max(0, trains.size() - visible);
        trainListScroll = Math.max(0, Math.min(trainListScroll, maxScroll));

        if (trains.isEmpty()) {
            guiGraphics.drawString(font, Component.translatable(
                    "screen.minescreen.train_configurator.empty_list"),
                    panelX + 8, listTop + 6, 0xFF8899AA, false);
            return;
        }
        for (int i = 0; i < visible && (trainListScroll + i) < trains.size(); i++) {
            TrainProfileSyncPayload.TrainSummary t = trains.get(trainListScroll + i);
            int ry = listTop + i * rowH;
            boolean selected = t.trainId().equals(selectedTrainId);
            boolean hovered = mouseX >= panelX + 3 && mouseX < panelX + SIDEBAR_W - 3
                    && mouseY >= ry && mouseY < ry + rowH - 1;
            int bg = selected ? 0xFF23374D : hovered ? 0xFF1A2634 : 0x00000000;
            if (bg != 0) {
                guiGraphics.fill(panelX + 3, ry, panelX + SIDEBAR_W - 3, ry + rowH - 1, bg);
            }
            TrainServiceProfile prof = ClientTrainProfileState.profile(t.trainId());
            int dotColor = prof.hasLineColor() ? prof.lineColor()
                    : prof.isEmpty() ? 0xFF475569 : 0xFF38BDF8;
            guiGraphics.fill(panelX + 7, ry + 6, panelX + 13, ry + 12, dotColor);
            String label = t.trainName().isBlank() ? t.trainId().toString().substring(0, 8)
                    : t.trainName();
            if (font.width(label) > SIDEBAR_W - 22) {
                label = font.plainSubstrByWidth(label, SIDEBAR_W - 28) + "..";
            }
            guiGraphics.drawString(font, label, panelX + 17, ry + 5,
                    selected ? 0xFFFFFFFF : 0xFFCBD5E1, false);
        }
    }

    private void renderRouteTabDecorations(GuiGraphics guiGraphics, int y, int mouseX, int mouseY) {
        int halfW = (contentW - 8) / 2;
        guiGraphics.drawString(font, Component.translatable(
                "screen.minescreen.train_configurator.line_name"), contentX, y, 0xFFAAB8C5, false);
        guiGraphics.drawString(font, Component.translatable(
                "screen.minescreen.train_configurator.train_model"),
                contentX + halfW + 8, y, 0xFFAAB8C5, false);

        int colorY = y + 34;
        guiGraphics.drawString(font, Component.translatable(
                "screen.minescreen.train_configurator.line_color"),
                contentX, colorY, 0xFFAAB8C5, false);

        // Color swatches row next to Auto button
        int swX = contentX + 124;
        int swY = colorY + 12;
        int swSize = 14;
        for (int i = 0; i < COLOR_PRESETS.length; i++) {
            int sx = swX + i * (swSize + 3);
            if (sx + swSize > contentX + contentW) break;
            boolean active = editLineColor == COLOR_PRESETS[i];
            if (active) {
                guiGraphics.fill(sx - 1, swY - 1, sx + swSize + 1, swY + swSize + 1, 0xFFFFFFFF);
            }
            guiGraphics.fill(sx, swY, sx + swSize, swY + swSize, COLOR_PRESETS[i]);
        }

        int turnY = y + 95;
        guiGraphics.drawString(font, Component.translatable(
                "screen.minescreen.train_configurator.turnarounds"),
                contentX, turnY, 0xFFAAB8C5, false);
        if (turnaroundToggleButton != null) {
            turnaroundToggleButton.setMessage(turnaroundButtonLabel());
        }

        if (editCircuit) {
            guiGraphics.drawString(font, Component.translatable(
                    "screen.minescreen.train_configurator.circuit_single_name"),
                    contentX, y + 136, 0xFF7B8FA3, false);
        } else {
            guiGraphics.drawString(font, Component.translatable(
                    "screen.minescreen.train_configurator.terminus_names"),
                    contentX, y + 132, 0xFFAAB8C5, false);
            int termBaseY = y + 144;
            int shown = Math.min(4, activeTermini.size());
            for (int i = 0; i < shown; i++) {
                String station = activeTermini.get(i);
                int col = i % 2;
                int row = i / 2;
                int bx = contentX + col * (halfW + 8);
                int by = termBaseY + row * 32;
                String lbl = Component.translatable(
                        "screen.minescreen.train_configurator.terminus_to", station).getString();
                if (font.width(lbl) > halfW) {
                    lbl = font.plainSubstrByWidth(lbl, halfW - 6) + "..";
                }
                guiGraphics.drawString(font, lbl, bx, by, 0xFFCBD5E1, false);
            }
        }
    }

    private void renderTurnaroundDropdown(GuiGraphics guiGraphics, int dropY,
            int mouseX, int mouseY) {
        TrainProfileSyncPayload.TrainSummary summary = selectedSummary();
        List<String> stops = summary == null ? List.of() : summary.scheduleStops();
        int rowH = 16;
        int maxRows = 5;
        int visible = Math.min(maxRows, Math.max(1, stops.size()));
        int dropH = visible * rowH + 4;
        guiGraphics.fill(contentX - 1, dropY - 1, contentX + contentW + 1, dropY + dropH + 1,
                0xFF475569);
        guiGraphics.fill(contentX, dropY, contentX + contentW, dropY + dropH, 0xFA0F172A);

        if (stops.isEmpty()) {
            guiGraphics.drawString(font, Component.translatable(
                    "screen.minescreen.train_configurator.no_schedule_stops"),
                    contentX + 6, dropY + 5, 0xFF94A3B8, false);
            return;
        }
        int maxScroll = Math.max(0, stops.size() - maxRows);
        turnaroundScroll = Math.max(0, Math.min(turnaroundScroll, maxScroll));
        for (int i = 0; i < visible && (turnaroundScroll + i) < stops.size(); i++) {
            String stop = stops.get(turnaroundScroll + i);
            int ry = dropY + 2 + i * rowH;
            boolean hovered = mouseX >= contentX && mouseX < contentX + contentW
                    && mouseY >= ry && mouseY < ry + rowH;
            if (hovered) {
                guiGraphics.fill(contentX + 2, ry, contentX + contentW - 2, ry + rowH, 0xFF1E293B);
            }
            boolean checked = editTurnarounds.stream().anyMatch(s -> s.equalsIgnoreCase(stop));
            String prefix = checked ? "[✓] " : "[ ] ";
            guiGraphics.drawString(font, prefix + stop, contentX + 6, ry + 4,
                    checked ? 0xFF4ADE80 : 0xFFE2E8F0, false);
        }
    }

    private void renderChainList(GuiGraphics guiGraphics, int listTop, int mouseX, int mouseY) {
        int listH = (panelY + PANEL_H - 30) - listTop;
        guiGraphics.fill(contentX, listTop, contentX + contentW, listTop + listH, 0xCC0D131A);
        if (editChain.isEmpty()) {
            guiGraphics.drawWordWrap(font, Component.translatable(UI + "chain_empty"),
                    contentX + 6, listTop + 8, contentW - 12, 0xFF94A3B8);
            return;
        }
        int rowH = 18;
        int visible = Math.max(1, listH / rowH);
        int maxScroll = Math.max(0, editChain.size() - visible);
        chainScroll = Math.max(0, Math.min(chainScroll, maxScroll));

        for (int i = 0; i < visible && (chainScroll + i) < editChain.size(); i++) {
            int idx = chainScroll + i;
            TrainServiceProfile.RouteStopEntry entry = editChain.get(idx);
            int ry = listTop + i * rowH;
            if (i % 2 == 1) {
                guiGraphics.fill(contentX + 1, ry, contentX + contentW - 1, ry + rowH, 0x331E293B);
            }
            String num = (idx + 1) + ". " + entry.stationName();
            if (font.width(num) > contentW - 108) {
                num = font.plainSubstrByWidth(num, contentW - 114) + "..";
            }
            guiGraphics.drawString(font, num, contentX + 5, ry + 5,
                    entry.skipped() ? 0xFF94A3B8 : 0xFFFFFFFF, false);

            // STOP / SKIP badge button
            int toggleX = contentX + contentW - 96;
            int toggleColor = entry.skipped() ? 0xFF64748B : 0xFF15803D;
            guiGraphics.fill(toggleX, ry + 2, toggleX + 38, ry + rowH - 2, toggleColor);
            String badge = Component.translatable(UI + (entry.skipped() ? "skip" : "stop")).getString();
            guiGraphics.drawString(font, badge, toggleX + (38 - font.width(badge)) / 2,
                    ry + 5, 0xFFFFFFFF, false);

            // ▲, ▼, ✕ mini buttons
            drawMiniButton(guiGraphics, contentX + contentW - 54, ry + 2, 16, rowH - 4, "▲",
                    mouseX, mouseY);
            drawMiniButton(guiGraphics, contentX + contentW - 36, ry + 2, 16, rowH - 4, "▼",
                    mouseX, mouseY);
            drawMiniButton(guiGraphics, contentX + contentW - 18, ry + 2, 16, rowH - 4, "✕",
                    mouseX, mouseY);
        }
    }

    private void renderAttributesList(GuiGraphics guiGraphics, int y, int mouseX, int mouseY) {
        guiGraphics.drawString(font, Component.translatable(
                "screen.minescreen.train_configurator.attr_key"), contentX, y, 0xFFAAB8C5, false);
        guiGraphics.drawString(font, Component.translatable(
                "screen.minescreen.train_configurator.attr_val"),
                contentX + 100, y, 0xFFAAB8C5, false);

        int listTop = y + 34;
        int listH = (panelY + PANEL_H - 30) - listTop;
        guiGraphics.fill(contentX, listTop, contentX + contentW, listTop + listH, 0xCC0D131A);

        List<Map.Entry<String, String>> entries = new ArrayList<>(editAttributes.entrySet());
        if (entries.isEmpty()) {
            guiGraphics.drawString(font, Component.translatable(
                    "screen.minescreen.train_configurator.attr_empty"),
                    contentX + 6, listTop + 8, 0xFF94A3B8, false);
            return;
        }
        int rowH = 18;
        int visible = Math.max(1, listH / rowH);
        int maxScroll = Math.max(0, entries.size() - visible);
        attrScroll = Math.max(0, Math.min(attrScroll, maxScroll));

        for (int i = 0; i < visible && (attrScroll + i) < entries.size(); i++) {
            Map.Entry<String, String> entry = entries.get(attrScroll + i);
            int ry = listTop + i * rowH;
            String text = entry.getKey() + " = " + entry.getValue();
            if (font.width(text) > contentW - 28) {
                text = font.plainSubstrByWidth(text, contentW - 34) + "..";
            }
            guiGraphics.drawString(font, text, contentX + 5, ry + 5, 0xFFE2E8F0, false);
            drawMiniButton(guiGraphics, contentX + contentW - 18, ry + 2, 16, rowH - 4, "✕",
                    mouseX, mouseY);
        }
    }

    private void drawMiniButton(GuiGraphics guiGraphics, int x, int y, int w, int h, String label,
            int mouseX, int mouseY) {
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        guiGraphics.fill(x, y, x + w, y + h, hover ? 0xFF334155 : 0xFF1E293B);
        guiGraphics.drawString(font, label, x + (w - font.width(label)) / 2,
                y + (h - font.lineHeight) / 2 + 1, 0xFFE2E8F0, false);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        double mouseX = logicalMouseX(x);
        double mouseY = logicalMouseY(y);
        if (button == 0) {
            // 1. Turnaround dropdown (highest z-order)
            if (activeTab == 0 && turnaroundDropdownOpen) {
                int dropY = panelY + 52 + 125;
                TrainProfileSyncPayload.TrainSummary summary = selectedSummary();
                List<String> stops = summary == null ? List.of() : summary.scheduleStops();
                int rowH = 16;
                int visible = Math.min(5, Math.max(1, stops.size()));
                int dropH = visible * rowH + 4;
                if (mouseX >= contentX && mouseX < contentX + contentW
                        && mouseY >= dropY && mouseY < dropY + dropH) {
                    int row = (int) ((mouseY - (dropY + 2)) / rowH);
                    int idx = turnaroundScroll + row;
                    if (idx >= 0 && idx < stops.size()) {
                        captureCurrentInputs();
                        String stop = stops.get(idx);
                        boolean removed = editTurnarounds.removeIf(s -> s.equalsIgnoreCase(stop));
                        if (!removed && editTurnarounds.size() < TrainServiceProfile.MAX_TURNAROUNDS) {
                            editTurnarounds.add(stop);
                        }
                        boolean keepOpen = turnaroundDropdownOpen;
                        int keepScroll = turnaroundScroll;
                        rebuildWidgetsForTab();
                        turnaroundDropdownOpen = keepOpen;
                        turnaroundScroll = keepScroll;
                    }
                    return true;
                }
                // Clicking outside closes dropdown (except the toggle button itself)
                if (turnaroundToggleButton == null
                        || !turnaroundToggleButton.isMouseOver(mouseX, mouseY)) {
                    turnaroundDropdownOpen = false;
                }
            }

            // 2. Left train sidebar clicks
            int listTop = panelY + 22;
            int listH = PANEL_H - 28;
            if (mouseX >= panelX + 3 && mouseX < panelX + SIDEBAR_W - 3
                    && mouseY >= listTop && mouseY < listTop + listH) {
                int row = (int) ((mouseY - listTop) / 20);
                int idx = trainListScroll + row;
                List<TrainProfileSyncPayload.TrainSummary> trains =
                        ClientTrainProfileState.trains();
                if (idx >= 0 && idx < trains.size()) {
                    UUID picked = trains.get(idx).trainId();
                    if (!picked.equals(selectedTrainId)) {
                        selectedTrainId = picked;
                        loadProfile(selectedTrainId);
                        rebuildWidgetsForTab();
                    }
                    return true;
                }
            }

            // 3. Tab 1 color swatches
            if (activeTab == 0) {
                int swX = contentX + 124;
                int swY = panelY + 52 + 34 + 12;
                int swSize = 14;
                for (int i = 0; i < COLOR_PRESETS.length; i++) {
                    int sx = swX + i * (swSize + 3);
                    if (sx + swSize > contentX + contentW) break;
                    if (mouseX >= sx && mouseX < sx + swSize
                            && mouseY >= swY && mouseY < swY + swSize) {
                        editLineColor = COLOR_PRESETS[i];
                        if (colorHexBox != null) colorHexBox.setValue(formatHex(editLineColor));
                        return true;
                    }
                }
            }

            // 4. Tab 2 manual route chain row actions
            if (activeTab == 1) {
                int listTop2 = panelY + 52 + 24;
                int listH2 = (panelY + PANEL_H - 30) - listTop2;
                if (mouseX >= contentX && mouseX < contentX + contentW
                        && mouseY >= listTop2 && mouseY < listTop2 + listH2) {
                    int row = (int) ((mouseY - listTop2) / 18);
                    int idx = chainScroll + row;
                    if (idx >= 0 && idx < editChain.size()) {
                        int toggleX = contentX + contentW - 96;
                        int upX = contentX + contentW - 54;
                        int downX = contentX + contentW - 36;
                        int delX = contentX + contentW - 18;
                        if (mouseX >= toggleX && mouseX < toggleX + 38) {
                            var cur = editChain.get(idx);
                            editChain.set(idx, new TrainServiceProfile.RouteStopEntry(
                                    cur.stationName(), !cur.skipped()));
                            return true;
                        }
                        if (mouseX >= upX && mouseX < upX + 16 && idx > 0) {
                            var tmp = editChain.get(idx - 1);
                            editChain.set(idx - 1, editChain.get(idx));
                            editChain.set(idx, tmp);
                            return true;
                        }
                        if (mouseX >= downX && mouseX < downX + 16 && idx + 1 < editChain.size()) {
                            var tmp = editChain.get(idx + 1);
                            editChain.set(idx + 1, editChain.get(idx));
                            editChain.set(idx, tmp);
                            return true;
                        }
                        if (mouseX >= delX && mouseX < delX + 16) {
                            editChain.remove(idx);
                            return true;
                        }
                    }
                }
            }

            // 5. Tab 3 attributes delete action
            if (activeTab == 2) {
                int listTop3 = panelY + 52 + 34;
                int listH3 = (panelY + PANEL_H - 30) - listTop3;
                if (mouseX >= contentX + contentW - 18 && mouseX < contentX + contentW - 2
                        && mouseY >= listTop3 && mouseY < listTop3 + listH3) {
                    int row = (int) ((mouseY - listTop3) / 18);
                    int idx = attrScroll + row;
                    List<String> keys = new ArrayList<>(editAttributes.keySet());
                    if (idx >= 0 && idx < keys.size()) {
                        editAttributes.remove(keys.get(idx));
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        double mouseX = logicalMouseX(x);
        double mouseY = logicalMouseY(y);
        int delta = scrollY > 0 ? -1 : 1;
        if (activeTab == 0 && turnaroundDropdownOpen) {
            int dropY = panelY + 52 + 125;
            if (mouseX >= contentX && mouseX < contentX + contentW && mouseY >= dropY) {
                turnaroundScroll = Math.max(0, turnaroundScroll + delta);
                return true;
            }
        }
        if (mouseX >= panelX && mouseX < panelX + SIDEBAR_W) {
            trainListScroll = Math.max(0, trainListScroll + delta);
            return true;
        }
        if (activeTab == 1) {
            chainScroll = Math.max(0, chainScroll + delta);
            return true;
        }
        if (activeTab == 2) {
            attrScroll = Math.max(0, attrScroll + delta);
            return true;
        }
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static int parseHexColor(String raw) {
        if (raw == null) return 0;
        String clean = raw.trim();
        if (clean.startsWith("#")) clean = clean.substring(1);
        if (clean.startsWith("0x") || clean.startsWith("0X")) clean = clean.substring(2);
        if (clean.length() != 6 || clean.startsWith("-") || clean.startsWith("+")) return 0;
        try {
            return 0xFF000000 | Integer.parseInt(clean, 16);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static String formatHex(int argb) {
        return String.format(Locale.ROOT, "#%06X", argb & 0x00FFFFFF);
    }
}
