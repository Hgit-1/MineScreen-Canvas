package dev.minescreen.client;

import java.net.URI;
import java.nio.file.Path;
import java.util.Locale;

import org.lwjgl.PointerBuffer;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import dev.minescreen.ScreenGroup;
import dev.minescreen.client.content.ClientScreenProfile;
import dev.minescreen.client.content.ScreenContentSession;
import dev.minescreen.client.content.ScreenContentType;
import dev.minescreen.client.content.ScreenResolution;
import dev.minescreen.client.content.ScreenRegionLayout;
import dev.minescreen.client.content.WebSplitLayout;
import dev.minescreen.client.compat.CapabilityResult;
import dev.minescreen.client.compat.CompatibilityManager;
import dev.minescreen.client.vnc.RfbEndpoint;
import dev.minescreen.client.vnc.VncCredentialStore;
import dev.minescreen.client.vnc.VncRefreshRate;
import dev.minescreen.client.video.VideoSource;
import dev.minescreen.client.web.NetworkRequestPolicy;
import dev.minescreen.client.web.BrowserSession;
import dev.minescreen.client.ui.CustomUiArtwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Guided client-local editor opened with Shift + right-click on any tile in a joined group. */
public final class ScreenEditorScreen extends PreviewScreen {
    private static final int[] RESOLUTION_PRESETS = {100, 75, 50, 33, 25};

    private final ScreenGroup parentGroup;
    private final ScreenGroup group;
    private final int regionId;
    private final Screen parent;
    private final ClientScreenProfile profile;
    private final MineScreenButton[] modeButtons = new MineScreenButton[ScreenContentType.values().length];
    private final BrowserTabButton[] webTabButtons = new BrowserTabButton[5];
    private final int[] displayedWebTabs = {-1, -1, -1, -1, -1};
    private EditBox sourceBox;
    private EditBox passwordBox;
    private EditBox mediaIdBox;
    private final WebAddressDraft webAddress = new WebAddressDraft();
    private Drag drag;
    private long seekPosition;
    private float previousVolume = 1.0F;
    private boolean expanded;
    private boolean returnToEditor;
    private PreviewArea preview;
    private Button newTabButton;
    private Button chooseButton;
    private Button playButton;
    private Button loopButton;
    private Button readOnlyButton;
    private Button vncFpsButton;
    private Button vncFpsDownButton;
    private Button vncFpsUpButton;
    private Button volumeButton;
    private Button accessButton;
    private Button resolutionButton;
    private Button webSplitButton;
    private Button bilibiliButton;
    private Button webBackButton;
    private Button webForwardButton;
    private Button webReloadButton;
    private Button webGoButton;
    private Component status = Component.empty();
    private int statusColor = 0xFFB8C7D9;
    private int panelLeft;
    private int panelTop;
    private int panelWidth;
    private int panelHeight;
    private int progressTop;
    private int contentLeft;
    private int contentWidth;

    public ScreenEditorScreen(ScreenGroup group) {
        this(group, null);
    }

    public ScreenEditorScreen(ScreenGroup group, Screen parent) {
        this(group, 0, parent);
    }

    public ScreenEditorScreen(ScreenGroup parentGroup, int regionId, Screen parent) {
        super(Component.translatable("screen.minescreen.editor"));
        this.parentGroup = parentGroup;
        this.regionId = Math.max(0, Math.min(ScreenRegionLayout.MAX_REGIONS - 1, regionId));
        ScreenRegionLayout.Canvas canvas = ScreenRegionLayout.canvas(parentGroup,
                ScreenContentManager.profile(parentGroup.groupId()), this.regionId);
        this.group = canvas == null ? parentGroup : canvas.group();
        this.parent = parent;
        this.profile = ScreenContentManager.profile(parentGroup.groupId(), this.regionId).copy();
        if (profile.contentType == null) {
            profile.contentType = ScreenContentType.IDLE;
        }
        profile.normalizeSources();
        webAddress.sync(profile.webSource);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    static ScreenEditorScreen open(ScreenGroup group, int region, boolean quick) {
        ScreenHostNetworkManager.HostNetwork network = MovingScreenSpatialState.isMoving(group)
                ? null : ScreenHostNetworkManager.networkFor(group);
        ScreenEditorScreen screen = network != null && network.panoramic()
                ? new ScreenEditorScreen(network.rootGroup())
                : new ScreenEditorScreen(group, region, null);
        ClientScreenProfile live = screen.liveProfile();
        if (quick && live.contentType != ScreenContentType.IDLE) {
            screen.expanded();
        }
        return screen;
    }

    ScreenEditorScreen expanded() {
        expanded = true;
        return this;
    }

    private void toggleExpanded() {
        expanded = !expanded;
        returnToEditor = expanded;
        rebuildWidgets();
    }

    @Override
    protected void init() {
        releasePreviewKeyboard();
        drag = null;
        String source = sourceBox == null ? profile.sourceFor(profile.contentType) : sourceBox.getValue();
        String password = passwordBox == null ? VncCredentialStore.get(group.groupId()).password()
                : passwordBox.getValue();
        String mediaId = mediaIdBox == null ? profile.mediaId : mediaIdBox.getValue();
        configureResponsiveLayout(expanded ? 360 : 632, expanded ? 220 : 336);
        panelWidth = expanded ? layoutWidth() : 620;
        panelHeight = expanded ? layoutHeight() : 324;
        panelLeft = (layoutWidth() - panelWidth) / 2;
        panelTop = (layoutHeight() - panelHeight) / 2;
        contentLeft = panelLeft + 14;
        contentWidth = 338;
        preview = null;
        if (expanded) {
            addRenderableWidget(MineScreenButton.create(Component.translatable(
                    returnToEditor ? "screen.minescreen.back_editor" : "screen.minescreen.restore"),
                    b -> toggleExpanded(), panelWidth - 134, 5, 94, 20));
            addRenderableWidget(MineScreenButton.create(Component.literal("×"),
                    b -> onClose(), panelWidth - 34, 5, 26, 20));
            return;
        }

        int left = contentLeft;
        int top = panelTop;
        int right = left + contentWidth;
        for (ScreenContentType mode : ScreenContentType.values()) {
            int i = mode.ordinal();
            modeButtons[i] = addRenderableWidget(MineScreenButton.create(modeLabel(mode),
                    b -> setMode(mode), left + i * 86, top + 40, 80, 23));
        }
        sourceBox = new MineScreenEditBox(font, left, top + 84, contentWidth, 22,
                Component.translatable("screen.minescreen.source"));
        // Signed CDN/video URLs can contain large query strings. This value is client-local and
        // is not serialized through the 2 KiB multiplayer screen-state payload.
        sourceBox.setMaxLength(VideoSource.MAX_INPUT_LENGTH);
        sourceBox.setValue(source);
        sourceBox.setResponder(value -> clearTransientError());
        addRenderableWidget(sourceBox);

        int actions = top + 112;
        chooseButton = addRenderableWidget(MineScreenButton.create(
                Component.translatable("screen.minescreen.choose_file"), b -> chooseVideo(),
                left, actions, 108, 21));
        playButton = addRenderableWidget(MineScreenButton.create(playLabel(),
                b -> togglePaused(), left + 114, actions, 72, 21));
        loopButton = addRenderableWidget(MineScreenButton.create(loopLabel(),
                b -> toggleLoop(), left + 192, actions, 86, 21));
        volumeButton = addRenderableWidget(MineScreenButton.create(muteLabel(),
                b -> toggleMute(), left + 284, actions, 54, 21));
        progressTop = top + 145;
        mediaIdBox = new MineScreenEditBox(font, left, top + 207, contentWidth, 20,
                Component.translatable("screen.minescreen.media_id"));
        mediaIdBox.setMaxLength(128);
        mediaIdBox.setValue(mediaId == null ? "" : mediaId);
        addRenderableWidget(mediaIdBox);

        webBackButton = addRenderableWidget(MineScreenButton.create(
                Component.translatable("screen.minescreen.web.back"),
                b -> browserAction(BrowserAction.BACK), left, actions, 50, 21));
        webForwardButton = addRenderableWidget(MineScreenButton.create(
                Component.translatable("screen.minescreen.web.forward"),
                b -> browserAction(BrowserAction.FORWARD), left + 54, actions, 58, 21));
        webReloadButton = addRenderableWidget(MineScreenButton.create(
                Component.translatable("screen.minescreen.web.reload"),
                b -> browserAction(BrowserAction.RELOAD), left + 116, actions, 54, 21));
        newTabButton = addRenderableWidget(MineScreenButton.create(
                Component.translatable("screen.minescreen.new_tab"),
                b -> loadWebAddress(true), left + 174, actions, 80, 21));
        webGoButton = addRenderableWidget(MineScreenButton.create(
                Component.translatable("screen.minescreen.web.go"), b -> loadWebAddress(hasShiftDown()),
                right - 80, actions, 80, 21).primary());
        for (int i = 0; i < webTabButtons.length; i++) {
            final int slot = i;
            webTabButtons[i] = addRenderableWidget(new BrowserTabButton(left + i * 68,
                    top + 141, 66, 20, () -> selectOrCloseWebTab(slot), () -> closeWebTab(slot)));
        }
        webSplitButton = addRenderableWidget(MineScreenButton.create(splitLayoutLabel(),
                b -> cycleSplitLayout(), left, top + 169, contentWidth - 112, 21));
        bilibiliButton = addRenderableWidget(MineScreenButton.create(
                Component.translatable("screen.minescreen.bili.title"),
                b -> minecraft.setScreen(new BilibiliLiveScreen(this, sourceBox.getValue(), url -> {
                    sourceBox.setValue(url);
                    loadWebAddress(hasShiftDown());
                })), right - 106, top + 169, 106, 21));

        passwordBox = new MineScreenEditBox(font, left, top + 129, 210, 21,
                Component.translatable("screen.minescreen.vnc_password")).maskPassword();
        passwordBox.setValue(password);
        addRenderableWidget(passwordBox);
        readOnlyButton = addRenderableWidget(MineScreenButton.create(readOnlyLabel(),
                b -> toggleReadOnly(), left + 216, top + 129, 122, 21));
        vncFpsDownButton = addRenderableWidget(MineScreenButton.create(Component.literal("−"),
                b -> adjustVncFps(-1), left, top + 158, 32, 21));
        vncFpsButton = addRenderableWidget(MineScreenButton.create(vncFpsLabel(),
                b -> resetVncFps(), left + 38, top + 158, contentWidth - 76, 21));
        vncFpsUpButton = addRenderableWidget(MineScreenButton.create(Component.literal("+"),
                b -> adjustVncFps(1), right - 32, top + 158, 32, 21));

        resolutionButton = addRenderableWidget(MineScreenButton.create(resolutionLabel(),
                b -> cycleResolution(), panelLeft + 422, top + 7, 184, 20));
        accessButton = addRenderableWidget(MineScreenButton.create(accessLabel(),
                b -> cycleAccess(), panelLeft + 368, top + 207, 238, 20));
        addRenderableWidget(MineScreenButton.create(Component.translatable("screen.minescreen.expand"),
                b -> toggleExpanded(), panelLeft + 510, top + 40, 96, 20));

        int bottom = top + panelHeight - 30;
        addRenderableWidget(MineScreenButton.create(
                Component.translatable("screen.minescreen.compatibility.open"),
                b -> minecraft.setScreen(new CompatibilityScreen(this)), left, bottom, 146, 21));
        addRenderableWidget(MineScreenButton.create(Component.translatable("gui.cancel"),
                b -> onClose(), panelLeft + 330, bottom, 76, 21));
        addRenderableWidget(MineScreenButton.create(Component.translatable("screen.minescreen.apply"),
                b -> apply(false), panelLeft + 412, bottom, 82, 21));
        addRenderableWidget(MineScreenButton.create(Component.translatable("screen.minescreen.save_close"),
                b -> apply(true), panelLeft + 500, bottom, 106, 21).primary());
        updateModeControls();
    }

    @Override
    public void tick() {
        super.tick();
        if (minecraft.level == null || (!auxiliary()
                && (!parentGroup.dimension().equals(minecraft.level.dimension()) || !available()))) {
            minecraft.setScreen(null);
            return;
        }
        if (!expanded) {
            updateBrowserControls();
        }
    }

    private boolean auxiliary() {
        return parent instanceof CeilingDisplayEditorScreen || MovingScreenSpatialState.isMoving(parentGroup);
    }

    private boolean available() {
        return auxiliary() || ScreenGroupManager.group(parentGroup.groupId()) != null
                && ScreenPowerManager.isPowered(parentGroup);
    }

    private ClientScreenProfile liveProfile() {
        ClientScreenProfile saved = ScreenContentManager.profile(parentGroup.groupId(), regionId);
        return regionId == 0 ? dev.minescreen.client.network.ClientNetworkState.effectiveProfile(
                parentGroup.groupId(), saved) : saved;
    }

    private void updateBrowserControls() {
        BrowserSession browser = browserSession();
        webBackButton.active = browser != null && browser.canGoBack();
        webForwardButton.active = browser != null && browser.canGoForward();
        webReloadButton.active = browser != null;
        newTabButton.active = browser != null;
        updateWebTabs(browser);
        syncWebAddress(browser, false);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        renderResponsive(graphics, mouseX, mouseY, partialTick,
                (logicalX, logicalY, tick) ->
                        renderMineScreenLayer(graphics, logicalX, logicalY, tick));
    }

    private void renderMineScreenLayer(GuiGraphics graphics, int mouseX, int mouseY,
            float partialTick) {
        // Panel, static text, EditBox text and widgets intentionally share the default GUI Z=0.
        // Ordering is controlled solely by call order so no translated pose can split a text box
        // background from its text/caret or place labels on a different depth plane.
        graphics.fill(panelLeft, panelTop, panelLeft + panelWidth, panelTop + panelHeight, 0xFF111923);
        if (expanded) {
            drawPreview(graphics, 4, 31, panelWidth - 8, panelHeight - 35);
            drawLine(graphics, previewHint(), 10, 11, panelWidth - 150, 0xFFF4F7FB);
            renderWidgetsDirect(graphics, mouseX, mouseY, partialTick);
            return;
        }
        int top = panelTop;
        int left = contentLeft;
        graphics.fill(panelLeft, top, panelLeft + panelWidth, top + 33, 0xFF1D2B3A);
        graphics.fill(panelLeft, top, panelLeft + 4, top + 33, 0xFFFFD43B);
        graphics.drawString(font, title, left, top + 13, 0xFFF4F7FB, false);
        Component details = regionId > 0
                ? Component.translatable("screen.minescreen.region.editing", regionId)
                : Component.translatable("screen.minescreen.group_summary",
                        group.columns(), group.rows(), shortId());
        drawLine(graphics, details, left + 136, top + 13, 264, 0xFFABC1D7);
        graphics.fill(panelLeft + 359, top + 41, panelLeft + 360, top + 228, 0xFF314153);
        graphics.drawString(font, Component.translatable("screen.minescreen.live"),
                panelLeft + 368, top + 46, 0xFFD8E2EE, false);
        drawPreview(graphics, panelLeft + 368, top + 66, 238, 122);
        drawLine(graphics, previewHint(), panelLeft + 368, top + 193, 238, 0xFFAEC7DB);
        if (sourceBox.visible) {
            drawLine(graphics, sourceLabel(), left, top + 71, contentWidth - 50, 0xFFD8E2EE);
            graphics.drawString(font, "Ctrl+L", left + contentWidth - 37, top + 71, 0xFF98AFC6, false);
        } else {
            graphics.drawString(font, Component.translatable("screen.minescreen.quick_start"),
                    left, top + 86, 0xFFFFD43B, false);
            for (int i = 0; i < 3; i++) {
                int y = top + 106 + i * 36;
                boolean hover = mouseX >= left && mouseX < left + contentWidth && mouseY >= y && mouseY < y + 30;
                graphics.fill(left, y, left + contentWidth, y + 30, hover ? 0xFF31475C : 0xFF1C2938);
                graphics.drawString(font, modeLabel(ScreenContentType.values()[i + 1]),
                        left + 9, y + 11, 0xFF70DFCF, false);
                drawLine(graphics, Component.translatable("screen.minescreen.start." + i),
                        left + 64, y + 11, contentWidth - 72, 0xFFE1E9F2);
            }
        }
        if (passwordBox.visible) {
            graphics.drawString(font, Component.translatable("screen.minescreen.vnc_password"),
                    left, top + 116, 0xFFB8C7D9, false);
        }
        if (mediaIdBox.visible) {
            graphics.drawString(font, Component.translatable("screen.minescreen.media_id"),
                    left, top + 194, 0xFFB8C7D9, false);
            renderVideoControls(graphics);
        }
        if (profile.contentType == ScreenContentType.WEB && browserSession() == null) {
            drawLine(graphics, Component.translatable("screen.minescreen.guide.web"),
                    left, top + 147, contentWidth, 0xFF9FB1C5);
        }
        graphics.fill(panelLeft, top + 234, panelLeft + panelWidth, top + 235, 0xFF314153);
        CustomUiArtwork.drawPanel(graphics, panelLeft + 400, top + 234, 220, 54);
        int y = top + 241;
        for (FormattedCharSequence line : font.split(guideText(), panelWidth - 86)) {
            graphics.drawString(font, line, left, y, 0xFFAFC3D8, false);
            y += font.lineHeight + 1;
            if (y > top + 262) {
                break;
            }
        }
        ScreenContentSession session = currentSession();
        String error = session == null ? null : session.errorMessage();
        if (!status.getString().isBlank() && (error == null || statusColor == 0xFFFF7777)) {
            drawLine(graphics, status, left, top + 276, panelWidth - 30, statusColor);
        } else if (error != null) {
            drawLine(graphics, Component.translatable("screen.minescreen.backend_error", error),
                    left, top + 276, panelWidth - 30, 0xFFFF7777);
        } else if (session != null && session.loadingStatusTranslationKey() != null) {
            drawLine(graphics, Component.translatable(session.loadingStatusTranslationKey()),
                    left, top + 276, panelWidth - 30, 0xFFFFD43B);
        }
        graphics.drawString(font, Component.translatable("screen.minescreen.shortcuts"),
                panelLeft + 177, top + 301, 0xFF9FB1C5, false);
        renderWidgetsDirect(graphics, mouseX, mouseY, partialTick);
    }

    private void drawLine(GuiGraphics graphics, Component text, int x, int y, int width, int color) {
        String label = text.getString();
        if (font.width(label) > width) {
            label = font.plainSubstrByWidth(label, width - font.width("…")) + "…";
        }
        graphics.drawString(font, label, x, y, color, false);
    }

    private ScreenContentSession currentSession() {
        return ScreenContentManager.session(parentGroup.groupId(), regionId);
    }

    private void drawPreview(GuiGraphics graphics, int x, int y, int width, int height) {
        if (parent instanceof CeilingDisplayEditorScreen) {
            ScreenContentManager.registerAuxiliaryGroup(parentGroup);
        }
        ScreenContentManager.requestHostKeepAlive(group.groupId());
        var source = auxiliary()
                ? ScreenContentManager.sourceForMoving(parentGroup, regionId)
                : ScreenContentManager.sourceFor(parentGroup, regionId);
        ScreenContentSession session = currentSession();
        int w = group.canvasWidth();
        int h = group.canvasHeight();
        if (session instanceof ScreenInputTarget target && target.inputWidth() > 0
                && target.inputHeight() > 0) {
            w = target.inputWidth();
            h = target.inputHeight();
        }
        preview = PreviewArea.fit(x, y, width, height, w, h);
        graphics.fill(x - 1, y - 1, x + width + 1, y + height + 1,
                previewFocused() ? 0xFFFFD43B : 0xFF45596E);
        graphics.fill(x, y, x + width, y + height, 0xFF080C12);
        ScreenPreviewRenderer.drawSource(graphics, source, preview.left(), preview.top(),
                preview.width(), preview.height());
    }

    private Component previewHint() {
        ScreenContentSession session = currentSession();
        if (previewFocused()) {
            return Component.translatable("screen.minescreen.focused");
        }
        if (session != null && session.type() == ScreenContentType.VNC && readOnly()) {
            return Component.translatable("screen.minescreen.vnc.read_only");
        }
        if (session != null && session.errorMessage() != null) {
            return Component.literal(session.errorMessage());
        }
        if (interactive(session)) {
            return Component.translatable("screen.minescreen.click_focus");
        }
        if (canControlVideo()) {
            return Component.translatable("screen.minescreen.volume_help");
        }
        return Component.translatable("screen.minescreen.now_playing",
                modeLabel(session == null ? ScreenContentType.IDLE : session.type()));
    }

    private boolean readOnly() {
        return profile.vncReadOnly || ScreenContentManager.profile(parentGroup.groupId(), regionId).vncReadOnly;
    }

    private boolean interactive(ScreenContentSession session) {
        return session instanceof ScreenInputTarget
                && (!(session instanceof AsyncContentSession async)
                        || async.loadedDelegate() instanceof ScreenInputTarget)
                && (session.type() == ScreenContentType.WEB
                        || session.type() == ScreenContentType.VNC && !readOnly()
                                && session.errorMessage() == null);
    }

    @Override
    protected boolean previewAvailable(PreviewInput.Pointer pointer) {
        return available() && interactive(currentSession());
    }

    @Override
    protected PreviewInput.Pointer previewPointer(double x, double y) {
        if (preview == null || !preview.contains(x, y) || !available()) {
            return null;
        }
        ScreenContentSession session = currentSession();
        if (!interactive(session) || !(session instanceof ScreenInputTarget target)) {
            return null;
        }
        return new PreviewInput.Pointer(parentGroup.groupId(), regionId, target,
                PreviewArea.pixel(x, preview.left(), preview.width(), target.inputWidth()),
                PreviewArea.pixel(y, preview.top(), preview.height(), target.inputHeight()));
    }

    /**
     * Do not call Screen.render here. ModernUI may split or reorder that method's child pass.
     * Iterating the actual children inside MineScreen's off-screen target guarantees that panel,
     * preview, widget frames and widget glyphs are flattened before the one final composite.
     */
    private void renderWidgetsDirect(GuiGraphics graphics, int mouseX, int mouseY,
            float partialTick) {
        for (net.minecraft.client.gui.components.events.GuiEventListener child : children()) {
            if (child instanceof net.minecraft.client.gui.components.Renderable renderable) {
                renderable.render(graphics, mouseX, mouseY, partialTick);
            }
        }
        graphics.flush();
    }

    private void renderVideoControls(GuiGraphics graphics) {
        ScreenContentSession session = currentSession();
        long duration = session == null ? 0 : session.durationMs();
        long position = drag == Drag.SEEK ? seekPosition : session == null ? 0 : session.positionMs();
        drawTrack(graphics, progressTop, duration > 0 ? position / (double) duration : 0, duration > 0);
        graphics.drawString(font, duration > 0 ? formatTime(position) + " / " + formatTime(duration)
                : "--:-- / --:--", contentLeft, progressTop + 10, 0xFFBFCADB, false);
        Component volume = volumeLabel();
        graphics.drawString(font, volume, contentLeft + contentWidth - font.width(volume),
                progressTop + 10, 0xFFBFCADB, false);
        drawTrack(graphics, progressTop + 31, profile.volume, true);
    }

    private void drawTrack(GuiGraphics graphics, int top, double value, boolean enabled) {
        int end = contentLeft + (int) Math.round(contentWidth * Math.clamp(value, 0.0, 1.0));
        graphics.fill(contentLeft, top, contentLeft + contentWidth, top + 4, 0xFF405268);
        if (enabled) {
            graphics.fill(contentLeft, top, end, top + 4, 0xFFFFD43B);
            graphics.fill(end - 2, top - 3, end + 2, top + 7, 0xFFFFE892);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double x = logicalMouseX(mouseX);
        double y = logicalMouseY(mouseY);
        if (!expanded && button == 0 && profile.contentType == ScreenContentType.IDLE
                && x >= contentLeft && x < contentLeft + contentWidth) {
            int offset = (int) (y - panelTop - 106);
            if (offset >= 0 && offset < 108 && offset % 36 < 30) {
                releasePreviewKeyboard();
                setMode(ScreenContentType.values()[1 + offset / 36]);
                return true;
            }
        }
        if (!expanded && profile.contentType == ScreenContentType.VIDEO && button == 0
                && x >= contentLeft - 2 && x <= contentLeft + contentWidth + 2) {
            if (Math.abs(y - progressTop - 2) <= 7 && currentSession() != null
                    && currentSession().durationMs() > 0) {
                drag = Drag.SEEK;
            } else if (Math.abs(y - progressTop - 33) <= 7) {
                drag = Drag.VOLUME;
            }
            if (drag != null) {
                releasePreviewKeyboard();
                setFocused(null);
                updateDrag(x, false);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (drag != null && button == 0) {
            updateDrag(logicalMouseX(x), false);
            return true;
        }
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (drag != null && button == 0) {
            updateDrag(logicalMouseX(x), true);
            drag = null;
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    private void updateDrag(double x, boolean commit) {
        double amount = PreviewArea.fraction(x, contentLeft, contentWidth);
        ScreenContentSession session = currentSession();
        if (drag == Drag.VOLUME) {
            setVolume(Math.round(amount * 100) / 100.0F, commit);
        } else if (session != null && session.durationMs() > 0) {
            seekPosition = Math.round(amount * session.durationMs());
            if (commit) {
                profile.positionMs = seekPosition;
                session.seek(seekPosition);
            }
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (previewFocused()) {
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (expanded && returnToEditor && keyCode == GLFW.GLFW_KEY_ESCAPE) {
            toggleExpanded();
            return true;
        }
        if (canControlVideo() && !(getFocused() instanceof EditBox) && modifiers == 0) {
            if (keyCode == GLFW.GLFW_KEY_SPACE && (getFocused() == null
                    || minecraft.getLastInputType().isMouse())) {
                togglePaused();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_M) {
                toggleMute();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_RIGHT) {
                ScreenContentSession video = currentSession();
                if (video.durationMs() > 0) {
                    profile.positionMs = Math.clamp(video.positionMs()
                            + (keyCode == GLFW.GLFW_KEY_LEFT ? -5000L : 5000L), 0L, video.durationMs());
                    video.seek(profile.positionMs);
                    return true;
                }
            }
        }
        if (expanded) {
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (hasControlDown() && keyCode == GLFW.GLFW_KEY_L && sourceBox.visible) {
            selectField(sourceBox);
            return true;
        }
        if (hasControlDown() && keyCode == GLFW.GLFW_KEY_S) {
            apply(false);
            return true;
        }
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)
                && getFocused() instanceof EditBox) {
            if (profile.contentType == ScreenContentType.WEB && sourceBox.isFocused()) {
                loadWebAddress(hasShiftDown());
            } else {
                apply(false);
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onFilesDrop(java.util.List<Path> paths) {
        if (expanded || paths.isEmpty() || previewFocused()) {
            return;
        }
        if (paths.size() != 1) {
            error("screen.minescreen.drop_invalid");
            return;
        }
        String path = paths.getFirst().toAbsolutePath().normalize().toString();
        if (!validateVideo(path)) {
            return;
        }
        if (profile.contentType != ScreenContentType.VIDEO) {
            setMode(ScreenContentType.VIDEO);
        }
        sourceBox.setValue(path);
        success("screen.minescreen.status.file_selected");
    }

    private void setMode(ScreenContentType mode) {
        profile.switchContentType(mode, sourceBox.getValue());
        sourceBox.setValue(profile.sourceFor(mode));
        status = Component.translatable("screen.minescreen.status.mode_changed");
        statusColor = 0xFF9FD4FF;
        updateModeControls();
        if (mode != ScreenContentType.IDLE) {
            selectField(sourceBox);
        }
    }

    private void cycleResolution() {
        int current = ScreenResolution.percent(group, profile);
        int next = RESOLUTION_PRESETS[0];
        for (int i = 0; i < RESOLUTION_PRESETS.length; i++) {
            if (RESOLUTION_PRESETS[i] == current) {
                next = RESOLUTION_PRESETS[(i + 1) % RESOLUTION_PRESETS.length];
                break;
            }
        }
        profile.resolutionPercent = next;
        resolutionButton.setMessage(resolutionLabel());
        status = Component.translatable("screen.minescreen.status.resolution_restart");
        statusColor = 0xFFFFD86B;
    }

    private void chooseVideo() {
        if (!ClientSecurityPolicy.localFilesAllowed()) {
            error("screen.minescreen.error.local_files_blocked");
            return;
        }
        String selected;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer filters = stack.mallocPointer(1);
            filters.put(stack.UTF8("*.mp4")).flip();
            selected = TinyFileDialogs.tinyfd_openFileDialog(
                    Component.translatable("screen.minescreen.choose_file").getString(),
                    sourceBox.getValue(), filters, "MP4 video", false);
        }
        if (selected != null && !selected.isBlank()) {
            sourceBox.setValue(Path.of(selected).toAbsolutePath().normalize().toString());
            success("screen.minescreen.status.file_selected");
        }
    }

    private boolean canControlVideo() {
        ScreenContentSession current = currentSession();
        return current != null && current.type() == ScreenContentType.VIDEO
                && profile.contentType == ScreenContentType.VIDEO;
    }

    private void togglePaused() {
        profile.paused = !profile.paused;
        ScreenContentManager.pauseVideo(parentGroup.groupId(), regionId, profile.paused);
        if (playButton != null) {
            playButton.setMessage(playLabel());
        }
    }

    private void toggleLoop() {
        profile.loop = !profile.loop;
        loopButton.setMessage(loopLabel());
    }

    private void toggleMute() {
        if (profile.volume > 0) {
            previousVolume = profile.volume;
            setVolume(0, true);
        } else {
            setVolume(previousVolume, true);
        }
    }

    private Component muteLabel() {
        return Component.translatable(profile.volume > 0
                ? "screen.minescreen.mute" : "screen.minescreen.unmute");
    }

    private void setVolume(float value, boolean commit) {
        profile.volume = value;
        if (commit && canControlVideo()) {
            ScreenContentManager.updateVolume(parentGroup.groupId(), regionId, value);
        } else if (currentSession() != null && currentSession().type() == ScreenContentType.VIDEO) {
            currentSession().setVolume(value);
        }
        if (volumeButton != null) {
            volumeButton.setMessage(muteLabel());
        }
    }

    private void cycleSplitLayout() {
        profile.webSplitLayout = (profile.webSplitLayout == null
                ? WebSplitLayout.SINGLE : profile.webSplitLayout).next();
        if (browserSession() != null) {
            ScreenContentManager.updateWebSplitLayout(parentGroup.groupId(), regionId,
                    profile.webSplitLayout);
        }
        webSplitButton.setMessage(splitLayoutLabel());
        success("screen.minescreen.status.split_changed");
    }

    private void toggleReadOnly() {
        profile.vncReadOnly = !profile.vncReadOnly;
        readOnlyButton.setMessage(readOnlyLabel());
    }

    private void adjustVncFps(int direction) {
        profile.vncFps = direction < 0 ? VncRefreshRate.previous(profile.vncFps)
                : VncRefreshRate.next(profile.vncFps);
        vncFpsButton.setMessage(vncFpsLabel());
    }

    private void resetVncFps() {
        profile.vncFps = 0;
        vncFpsButton.setMessage(vncFpsLabel());
    }

    private void cycleAccess() {
        profile.access = switch (profile.access) {
            case OWNER_ONLY -> dev.minescreen.network.ScreenAccess.ANYONE;
            case ANYONE -> dev.minescreen.network.ScreenAccess.OPERATORS;
            case OPERATORS -> dev.minescreen.network.ScreenAccess.OWNER_ONLY;
        };
        accessButton.setMessage(accessLabel());
    }

    private void browserAction(BrowserAction action) {
        BrowserSession browser = browserSession();
        if (browser == null) {
            error("screen.minescreen.error.browser_not_running");
            return;
        }
        webAddress.sync(sourceBox.getValue());
        switch (action) {
            case BACK -> browser.goBack();
            case FORWARD -> browser.goForward();
            case RELOAD -> browser.reload();
        }
    }

    private void loadWebAddress(boolean newTab) {
        if (profile.isVideoSource(sourceBox.getValue())) {
            error("screen.minescreen.error.web_uses_video_source");
            sourceBox.setValue(profile.sourceFor(ScreenContentType.WEB));
            return;
        }
        String url = WebAddressDraft.normalize(sourceBox.getValue());
        sourceBox.setValue(url);
        if (!validWebUrl(url)) {
            return;
        }
        setFocused(null);
        BrowserSession existing = browserSession();
        if (newTab && existing != null) {
            if (existing.openTab(url, true)) {
                captureBrowserProfile(existing, url, true, null);
                ScreenContentManager.saveLocalProfile(parentGroup.groupId(), regionId, profile);
                webAddress.navigating(url, System.nanoTime());
                success("screen.minescreen.status.web_tab_opened");
            } else {
                error("screen.minescreen.open_failed");
            }
            return;
        }
        String previousActive = existing == null ? null : existing.restorableActiveUrl();
        if (existing != null && existing.navigate(url)) {
            captureBrowserProfile(existing, url, false, previousActive);
            ScreenContentManager.saveLocalProfile(parentGroup.groupId(), regionId, profile);
            webAddress.navigating(url, System.nanoTime());
            success("screen.minescreen.status.web_loaded");
            return;
        }
        // The asynchronous wrapper may exist before Chromium is finalized. Recreate only in that
        // loading case; a live browser always navigates in place so its other tabs survive.
        webAddress.sync(url);
        profile.setSourceFor(ScreenContentType.WEB, url);
        ScreenContentManager.updateProfile(parentGroup.groupId(), regionId, profile);
        if (auxiliary()) {
            ScreenContentManager.sourceForMoving(parentGroup, regionId);
        } else {
            ScreenContentManager.sourceFor(parentGroup, regionId);
        }
        success("screen.minescreen.status.web_loaded");
    }

    private void apply(boolean close) {
        String source = sourceBox.getValue().trim();
        if (profile.contentType == ScreenContentType.IDLE) {
            source = "";
        } else if (profile.contentType == ScreenContentType.VIDEO) {
            if (!validateVideo(source)) {
                return;
            }
            String mediaId = mediaIdBox.getValue().trim();
            if (!mediaId.isEmpty() && !mediaId.matches("[A-Za-z0-9._-]{1,128}")) {
                error("screen.minescreen.error.media_id");
                return;
            }
            profile.mediaId = mediaId;
        } else if (profile.contentType == ScreenContentType.WEB) {
            if (profile.isVideoSource(source)) {
                error("screen.minescreen.error.web_uses_video_source");
                sourceBox.setValue(profile.sourceFor(ScreenContentType.WEB));
                return;
            }
            source = WebAddressDraft.normalize(source);
            sourceBox.setValue(source);
            if (!validWebUrl(source)) {
                return;
            }
        } else if (profile.contentType == ScreenContentType.VNC) {
            try {
                RfbEndpoint endpoint = RfbEndpoint.parse(source);
                if (!NetworkRequestPolicy.isAllowed(endpoint.policyUrl())) {
                    error("screen.minescreen.error.vnc_blocked");
                    return;
                }
            } catch (RuntimeException invalidEndpoint) {
                error("screen.minescreen.error.vnc_format");
                return;
            }
            VncCredentialStore.put(group.groupId(),
                    new VncCredentialStore.Credential("", passwordBox.getValue()));
        }
        if (profile.contentType == ScreenContentType.WEB) {
            webAddress.sync(source);
            BrowserSession browser = browserSession();
            if (browser != null) {
                captureBrowserProfile(browser, source, false, browser.restorableActiveUrl());
                ClientScreenProfile saved = ScreenContentManager.profile(parentGroup.groupId(), regionId);
                if (ClientSecurityPolicy.unrestrictedSingleplayer() && source.equals(browser.currentUrl())
                        && profile.access == saved.access
                        && profile.resolutionPercent == saved.resolutionPercent
                        && browser.errorMessage() == null) {
                    ScreenContentManager.saveLocalProfile(parentGroup.groupId(), regionId, profile);
                    applied(close);
                    return;
                }
            }
        }
        profile.setSourceFor(profile.contentType, source);
        ScreenContentSession current = ScreenContentManager.session(parentGroup.groupId(), regionId);
        if (profile.contentType == ScreenContentType.VIDEO) {
            ClientScreenProfile saved = ScreenContentManager.profile(parentGroup.groupId(), regionId);
            if (!source.equals(saved.videoSource)) {
                profile.positionMs = 0;
            } else if (current != null && current.type() == ScreenContentType.VIDEO) {
                profile.positionMs = current.positionMs();
            }
        }
        ScreenContentManager.updateProfile(parentGroup.groupId(), regionId, profile);
        applied(close);
    }

    private void applied(boolean close) {
        if (close) {
            onClose();
        } else {
            success("screen.minescreen.applied");
            setFocused(null);
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    private boolean validateVideo(String source) {
        try {
            VideoSource.resolve(source);
            return true;
        } catch (VideoSource.ValidationException invalidSource) {
            error(videoErrorKey(invalidSource.problem()));
            return false;
        }
    }

    private static String videoErrorKey(VideoSource.Problem problem) {
        return switch (problem) {
            case BLOCKED_FILE -> "screen.minescreen.error.local_files_blocked";
            case INVALID_FILE -> "screen.minescreen.error.video_file";
            case EMPTY -> "screen.minescreen.error.video_source";
            case TOO_LONG -> "screen.minescreen.error.video_source_too_long";
            case INVALID_URL -> "screen.minescreen.error.video_url";
            case BLOCKED_URL -> "screen.minescreen.error.video_blocked";
            case UNSUPPORTED_SCHEME -> "screen.minescreen.error.video_scheme";
        };
    }

    private boolean validWebUrl(String source) {
        try {
            URI uri = URI.create(source);
            if (!source.equals("about:blank") && (uri.getScheme() == null || uri.getHost() == null)) {
                error("screen.minescreen.error.web_format");
                return false;
            }
        } catch (RuntimeException invalidUri) {
            error("screen.minescreen.error.web_format");
            return false;
        }
        if (!NetworkRequestPolicy.isWebAllowed(source)) {
            error("screen.minescreen.error.web_blocked");
            return false;
        }
        return true;
    }

    private void updateModeControls() {
        boolean idle = profile.contentType == ScreenContentType.IDLE;
        boolean video = profile.contentType == ScreenContentType.VIDEO;
        boolean web = profile.contentType == ScreenContentType.WEB;
        boolean vnc = profile.contentType == ScreenContentType.VNC;
        sourceBox.visible = !idle;
        // Mode previews must not destructively shorten an existing video path or signed URL.
        sourceBox.setMaxLength(VideoSource.MAX_INPUT_LENGTH);
        sourceBox.setEditable(!idle);
        chooseButton.visible = chooseButton.active = video;
        playButton.visible = playButton.active = video;
        loopButton.visible = loopButton.active = video;
        volumeButton.visible = volumeButton.active = video;
        webBackButton.visible = web;
        webForwardButton.visible = web;
        webReloadButton.visible = web;
        webSplitButton.visible = webSplitButton.active = web;
        bilibiliButton.visible = bilibiliButton.active = web;
        newTabButton.visible = web;
        sourceBox.setHint(idle ? null : Component.translatable("screen.minescreen.hint."
                + profile.contentType.name().toLowerCase(Locale.ROOT)));
        webGoButton.visible = webGoButton.active = web;
        for (BrowserTabButton tabButton : webTabButtons) {
            tabButton.visible = web;
        }
        passwordBox.visible = vnc;
        passwordBox.setEditable(vnc);
        readOnlyButton.visible = readOnlyButton.active = vnc;
        vncFpsButton.visible = vncFpsButton.active = vnc;
        vncFpsDownButton.visible = vncFpsDownButton.active = vnc;
        vncFpsUpButton.visible = vncFpsUpButton.active = vnc;
        mediaIdBox.visible = video;
        mediaIdBox.setEditable(video);
        accessButton.visible = accessButton.active = !idle && regionId == 0;
        resolutionButton.visible = resolutionButton.active = (video || web);
        for (int i = 0; i < modeButtons.length; i++) {
            ScreenContentType type = ScreenContentType.values()[i];
            modeButtons[i].setSelected(type == profile.contentType);
            modeButtons[i].active = type != profile.contentType;
            CapabilityResult capability = switch (type) {
                case WEB -> CompatibilityManager.selectedBrowser();
                case VIDEO -> CompatibilityManager.selectedVideo();
                case VNC -> CompatibilityManager.probe(
                        dev.minescreen.client.compat.Capability.VNC_LOSSLESS);
                case IDLE -> CompatibilityManager.probe(
                        dev.minescreen.client.compat.Capability.CORE_DISPLAY);
            };
            modeButtons[i].setTooltip(Tooltip.create(Component.translatable(
                    "screen.minescreen.compatibility.mode_tooltip",
                    Component.translatable("screen.minescreen.compatibility.availability."
                            + capability.availability().name().toLowerCase(Locale.ROOT)),
                    Component.translatable("screen.minescreen.compatibility.backend."
                            + capability.backend().name().toLowerCase(Locale.ROOT)),
                    capability.reason())));
        }
        updateBrowserControls();
    }

    private Component guideText() {
        String mode = profile.contentType.name().toLowerCase(Locale.ROOT);
        if (profile.contentType == ScreenContentType.WEB) {
            return Component.translatable(ClientSecurityPolicy.unrestrictedSingleplayer()
                    ? "screen.minescreen.guide.web_singleplayer"
                    : "screen.minescreen.guide.web_protected");
        }
        return Component.translatable("screen.minescreen.help." + mode);
    }

    private BrowserSession browserSession() {
        ScreenContentSession session = ScreenContentManager.session(parentGroup.groupId(), regionId);
        return session instanceof BrowserSession browser && session.type() == ScreenContentType.WEB
                ? browser : null;
    }

    private void updateWebTabs(BrowserSession browser) {
        java.util.Arrays.fill(displayedWebTabs, -1);
        if (profile.contentType != ScreenContentType.WEB || browser == null) {
            for (BrowserTabButton button : webTabButtons) {
                button.visible = false;
            }
            return;
        }
        java.util.List<BrowserSession.TabInfo> tabs = browser.tabs();
        int start = WebAddressDraft.firstVisible(browser.activeTabIndex(), tabs.size(), webTabButtons.length);
        int slots = Math.clamp(tabs.size(), 2, webTabButtons.length);
        int stride = (contentWidth + 2) / slots;
        for (int slot = 0; slot < webTabButtons.length; slot++) {
            int index = start + slot;
            BrowserTabButton button = webTabButtons[slot];
            if (index >= tabs.size()) {
                button.visible = false;
                continue;
            }
            BrowserSession.TabInfo tab = tabs.get(index);
            button.setX(contentLeft + slot * stride);
            button.setWidth(stride - 2);
            displayedWebTabs[slot] = index;
            button.visible = true;
            button.active = true;
            button.setSelected(tab.active());
            button.setMessage(Component.literal(elide(tab.title(), 18)));
        }
    }

    private void selectOrCloseWebTab(int slot) {
        BrowserSession browser = browserSession();
        int index = displayedWebTabs[slot];
        if (browser == null || index < 0) {
            return;
        }
        if (Screen.hasShiftDown()) {
            browser.closeTab(index);
        } else {
            browser.activateTab(index);
        }
        syncWebAddress(browser, true);
        captureBrowserProfile(browser, browser.currentUrl(), true, null);
        ScreenContentManager.saveBrowserState(parentGroup.groupId(), regionId, browser);
        updateWebTabs(browser);
    }

    private void closeWebTab(int slot) {
        BrowserSession browser = browserSession();
        int index = displayedWebTabs[slot];
        if (browser == null || index < 0) {
            return;
        }
        browser.closeTab(index);
        syncWebAddress(browser, true);
        captureBrowserProfile(browser, browser.currentUrl(), true, null);
        ScreenContentManager.saveBrowserState(parentGroup.groupId(), regionId, browser);
        updateWebTabs(browser);
    }

    private void syncWebAddress(BrowserSession browser, boolean force) {
        if (profile.contentType != ScreenContentType.WEB || browser == null || sourceBox == null) {
            webAddress.detach();
            return;
        }
        int active = browser.activeTabIndex();
        boolean tabChanged = active != webAddress.tab();
        String url = browser.currentUrl();
        if (!webAddress.accept(sourceBox.getValue(), sourceBox.isFocused(), force,
                url, active, System.nanoTime())) {
            return;
        }
        if (!url.equals(sourceBox.getValue())) {
            sourceBox.setValue(url);
        }
        profile.setSourceFor(ScreenContentType.WEB, url);
        if (tabChanged) {
            ScreenContentManager.saveBrowserState(parentGroup.groupId(), regionId, browser);
        }
    }

    private void captureBrowserProfile(BrowserSession browser, String requestedActiveUrl,
            boolean keepPreviousActive, String replacedActiveUrl) {
        String active = requestedActiveUrl == null || requestedActiveUrl.isBlank()
                ? browser.restorableActiveUrl() : requestedActiveUrl;
        String previousActive = replacedActiveUrl == null
                ? browser.restorableActiveUrl() : replacedActiveUrl;
        profile.setSourceFor(ScreenContentType.WEB, active);
        java.util.LinkedHashSet<String> background = new java.util.LinkedHashSet<>();
        for (String url : browser.restorableUrls()) {
            if (url != null && !url.isBlank() && !url.equalsIgnoreCase("about:blank")
                    && !url.equals(active)) {
                if (!keepPreviousActive && url.equals(previousActive)) {
                    continue;
                }
                background.add(url);
            }
        }
        profile.webTabs = new java.util.ArrayList<>(background);
    }

    private Component sourceLabel() {
        return Component.translatable(switch (profile.contentType) {
            case VIDEO -> "screen.minescreen.label.video_source";
            case WEB -> "screen.minescreen.label.web_source";
            case VNC -> "screen.minescreen.label.vnc_source";
            case IDLE -> "screen.minescreen.source";
        });
    }

    private Component modeLabel(ScreenContentType type) {
        return Component.translatable("screen.minescreen.mode." + type.name().toLowerCase(Locale.ROOT));
    }

    private Component resolutionLabel() {
        int[] dimensions = ScreenResolution.dimensions(group, profile);
        return Component.translatable("screen.minescreen.resolution", ScreenResolution.percent(group, profile),
                dimensions[0], dimensions[1]);
    }

    private Component playLabel() {
        return Component.translatable(profile.paused
                ? "screen.minescreen.video.play" : "screen.minescreen.video.pause");
    }

    private Component loopLabel() {
        return Component.translatable("screen.minescreen.video.loop", onOff(profile.loop));
    }

    private Component readOnlyLabel() {
        return Component.translatable(profile.vncReadOnly
                ? "screen.minescreen.vnc.read_only" : "screen.minescreen.vnc.control");
    }

    private Component vncFpsLabel() {
        int fps = VncRefreshRate.resolve(profile);
        return Component.translatable(profile.vncFps <= 0
                ? "screen.minescreen.vnc.fps_default" : "screen.minescreen.vnc.fps", fps);
    }

    private Component volumeLabel() {
        return Component.translatable("screen.minescreen.video.volume", Math.round(profile.volume * 100.0F));
    }

    private Component splitLayoutLabel() {
        WebSplitLayout layout = profile.webSplitLayout == null
                ? WebSplitLayout.SINGLE : profile.webSplitLayout;
        return Component.translatable("screen.minescreen.web.split",
                Component.translatable("screen.minescreen.web.split."
                        + layout.name().toLowerCase(Locale.ROOT)));
    }

    private Component accessLabel() {
        return Component.translatable("screen.minescreen.access", Component.translatable(
                "screen.minescreen.access." + profile.access.name().toLowerCase(Locale.ROOT)));
    }

    private Component onOff(boolean value) {
        return Component.translatable(value ? "options.on" : "options.off");
    }

    private void success(String key) {
        status = Component.translatable(key);
        statusColor = 0xFF7EE29A;
    }

    private void error(String key) {
        status = Component.translatable(key);
        statusColor = 0xFFFF7777;
    }

    private void clearTransientError() {
        if (statusColor == 0xFFFF7777) {
            status = Component.empty();
        }
    }

    private String shortId() {
        return group.groupId().toString().substring(0, 8);
    }

    private static String formatTime(long millis) {
        long seconds = Math.max(0L, millis) / 1000L;
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60L, seconds % 60L);
    }

    private static String elide(String value, int max) {
        return value.length() <= max ? value : value.substring(0, Math.max(1, max - 1)) + "…";
    }

    private enum Drag {
        SEEK,
        VOLUME
    }

    private enum BrowserAction {
        BACK,
        FORWARD,
        RELOAD
    }

}
