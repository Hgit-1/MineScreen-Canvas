package dev.minescreen.client;

import dev.minescreen.CeilingDisplayBlockEntity;
import dev.minescreen.CeilingDisplayGroup;
import dev.minescreen.CeilingDisplayMode;
import dev.minescreen.DoorLcdGroup;
import dev.minescreen.ScreenGroup;
import dev.minescreen.TextDisplayBlockEntity;
import dev.minescreen.client.traffic.JrLcdStyle;
import dev.minescreen.client.traffic.TrafficImportResult;
import dev.minescreen.client.traffic.TrafficTemplateRepository;
import dev.minescreen.network.CeilingDisplayUpdatePayload;
import dev.minescreen.network.MovingCeilingDisplayUpdatePayload;
import dev.minescreen.client.compat.MovingStructureCompat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Device settings plus a launcher for the existing VIDEO/WEB/VNC editor on either prism face. */
public final class CeilingDisplayEditorScreen extends LcdEditorScreen {
    private final CeilingDisplayBlockEntity display;
    private final CeilingDisplayGroup group;
    private final DoorLcdGroup doorGroup;
    private final boolean singleSided;
    private final boolean trafficOnly;
    private final int movingEntityId;
    private int side;
    private boolean linked;
    private CeilingDisplayMode mode;
    private MineScreenEditBox line;
    private MineScreenEditBox destination;
    private MineScreenEditBox nextStop;
    private MineScreenEditBox eta;
    private MineScreenEditBox status;
    private MineScreenEditBox notice;
    private MineScreenEditBox turnaround;
    private MineScreenButton sideButton;
    private MineScreenButton linkedButton;
    private MineScreenButton modeButton;
    private MineScreenButton mediaButton;

    public CeilingDisplayEditorScreen(CeilingDisplayBlockEntity display,
            CeilingDisplayGroup group, int side) {
        this(display, group, side, -1);
    }

    public CeilingDisplayEditorScreen(CeilingDisplayBlockEntity display,
            CeilingDisplayGroup group, int side, int movingEntityId) {
        super(Component.translatable("screen.minescreen.ceiling.title"));
        this.display = display;
        this.group = group;
        this.doorGroup = null;
        this.singleSided = false;
        this.trafficOnly = false;
        this.movingEntityId = movingEntityId;
        this.side = side == 1 ? 1 : 0;
        linked = display.linkedSides();
        loadDrafts();
    }

    public CeilingDisplayEditorScreen(CeilingDisplayBlockEntity display, DoorLcdGroup group) {
        this(display, group, -1);
    }

    public CeilingDisplayEditorScreen(CeilingDisplayBlockEntity display, DoorLcdGroup group,
            int movingEntityId) {
        super(Component.translatable(display.getBlockState()
                .is(dev.minescreen.MineScreen.CARRIAGE_INFO_DISPLAY_BLOCK.get())
                        ? "screen.minescreen.carriage_info.title"
                        : "screen.minescreen.ceiling.title"));
        this.display = display;
        this.group = null;
        this.doorGroup = group;
        this.singleSided = true;
        this.trafficOnly = display.getBlockState()
                .is(dev.minescreen.MineScreen.CARRIAGE_INFO_DISPLAY_BLOCK.get());
        this.movingEntityId = movingEntityId;
        this.side = 0;
        linked = true;
        loadDrafts();
    }

    private record Draft(CeilingDisplayMode mode, String line, String destination, String next,
            String eta, String status, String notice, String template, String overlay, String turnaround) {
        JrTransfers info() {
            return JrLcdStyle.find(template) == null ? new JrTransfers(notice, "") : JrTransfers.decode(notice);
        }

        boolean valid() {
            return java.util.stream.Stream.of(line, destination, next, eta, status, notice, template,
                    overlay, turnaround).allMatch(TextDisplayBlockEntity::validTrafficField);
        }
    }

    private final Draft[] drafts = new Draft[2];
    private final Draft[] saved = new Draft[2];

    private void loadDrafts() {
        for (int index = 0; index < 2; index++) {
            int source = linked ? 0 : index;
            String id = display.templateId(source);
            String overlay = display.overlayTemplateId(source);
            boolean legacy = overlay.isBlank() && TrafficTemplateRepository.resolve(id).textSequence().present();
            saved[index] = drafts[index] = new Draft(trafficOnly ? CeilingDisplayMode.TRAFFIC : display.mode(source),
                    editable(display.line(source), "MINS"), editable(display.destination(source), "Destination"),
                    editable(display.nextStop(source), "Next stop"), editable(display.eta(source), "--"),
                    display.status(source), display.notice(source), legacy ? "builtin_transit" : id,
                    legacy ? id : overlay, display.turnaround(source));
        }
        mode = drafts[side].mode();
    }

    private static String editable(String value, String placeholder) {
        return value == null || value.equalsIgnoreCase(placeholder) ? "" : value;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override
    protected void init() {
        initPanel();
        sideButton = button(sideLabel(), 235, 6, 80, this::cycleSide);
        linkedButton = button(linkedLabel(), 319, 6, 112, this::toggleLinked);
        modeButton = button(modeLabel(), 435, 6, 155, this::toggleMode);
        Draft draft = drafts[side];
        line = field(line, 14, 78, 146, TRAFFIC + "line", draft.line());
        destination = field(destination, 164, 78, 146, TRAFFIC + "destination", draft.destination());
        nextStop = field(nextStop, 14, 113, 146, TRAFFIC + "next", draft.next());
        eta = field(eta, 164, 113, 146, TRAFFIC + "eta", draft.eta());
        status = field(status, 14, 148, 146, TRAFFIC + "status", draft.status());
        turnaround = field(turnaround, 164, 148, 146, LCD + "turnaround", draft.turnaround());
        var info = draft.info();
        notice = field(notice, 14, 183, 296, LCD + "notice", info.notice());
        initTransfers(164, 183, 146, info.routes());
        for (var field : java.util.List.of(line, destination, nextStop, eta, status, turnaround)) {
            field.setHint(Component.translatable(LCD + "automatic"));
        }
        notice.setHint(Component.translatable("screen.minescreen.ceiling.hint_notice"));
        mediaButton = button(Component.translatable("screen.minescreen.ceiling.edit_media"),
                154, 129, 296, this::editMedia);
        initPicker(draft.template(), draft.overlay(), 219);
        updateControls();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        renderResponsive(graphics, mouseX, mouseY, partialTick,
                (x, y, tick) -> renderLayer(graphics, x, y, tick));
    }

    private void renderLayer(GuiGraphics g, int mouseX, int mouseY, float tick) {
        panel(g, singleSided && !trafficOnly ? Component.translatable("block.minescreen.door_lcd") : title);
        if (mode == CeilingDisplayMode.TRAFFIC) {
            var train = MovingStructureCompat.carriageTrainStatus(display.getLevel(),
                    TrafficTemplateRepository.resolvedCreateStationName(template.getValue(), turnaround.getValue()));
            boolean connected = train != null && !train.trainName().isBlank();
            Component source = connected
                    ? Component.translatable("screen.minescreen.ceiling.onboard_source_connected", train.trainName())
                    : Component.translatable(LCD + "fallback");
            g.fill(left + 14, top + 40, left + 310, top + 60, 0xFF163532);
            g.drawString(font, font.plainSubstrByWidth(source.getString(), 282),
                    left + 21, top + 46, 0xFF88E6C3, false);
            label(g, TRAFFIC + "line", 14, 66);
            label(g, LCD + "terminal", 164, 66);
            label(g, TRAFFIC + "next", 14, 101);
            label(g, TRAFFIC + "eta", 164, 101);
            label(g, TRAFFIC + "status", 14, 136);
            label(g, LCD + "turnaround", 164, 136);
            label(g, LCD + "notice", 14, 171);
            if (transfers.visible) label(g, LCD + "jr.transfer", 164, 171);
            label(g, LCD + "overlay", 14, 207);
            boolean sample = line.getValue().isBlank() && nextStop.getValue().isBlank()
                    && destination.getValue().isBlank();
            LcdBoard.Data example = sampleData();
            preview(g, new LcdBoard.Data(sample ? example.line() : line.getValue(),
                    sample ? example.destination() : destination.getValue(), "",
                    sample ? example.next() : nextStop.getValue(),
                    sample && eta.getValue().isBlank() ? example.eta() : eta.getValue(),
                    LcdBoard.join(status.getValue(), notice.getValue()), "", jrSelected() ? transfers.getValue() : ""),
                    sample || (connected || trafficOnly) && !jrSelected() ? Preview.SAMPLE : Preview.CONTENT,
                    0xFFFFFFFF, 0xFF101820, 1);
        }
        controls(g, mouseX, mouseY, tick, Component.translatable(LCD + (mode == CeilingDisplayMode.MEDIA
                ? "media_hint" : trafficOnly ? "strip_hint" : "ceiling_hint")));
        g.flush();
    }

    private void remember() {
        drafts[side] = new Draft(mode, line.getValue(), destination.getValue(), nextStop.getValue(),
                eta.getValue(), status.getValue(), jrSelected()
                        ? new JrTransfers(notice.getValue(), transfers.getValue()).encode() : notice.getValue(),
                template.getValue().isBlank() ? "builtin_transit" : template.getValue(),
                overlayTemplate.getValue(), turnaround.getValue());
    }

    private void cycleSide() {
        if (!validTransfers(notice.getValue())) return;
        remember();
        side = 1 - side;
        Draft draft = drafts[side];
        mode = draft.mode();
        line.setValue(draft.line());
        destination.setValue(draft.destination());
        nextStop.setValue(draft.next());
        eta.setValue(draft.eta());
        status.setValue(draft.status());
        var info = draft.info();
        notice.setValue(info.notice());
        transfers.setValue(info.routes());
        template.setValue(draft.template());
        overlayTemplate.setValue(draft.overlay());
        turnaround.setValue(draft.turnaround());
        updateControls();
    }

    private void toggleLinked() {
        linked = !linked;
        updateControls();
        error = Component.translatable(LCD + (linked ? "linked" : "independent"));
        messageColor = 0xFFFFD166;
    }

    private void toggleMode() {
        if (trafficOnly || !validTransfers(notice.getValue())) return;
        mode = mode == CeilingDisplayMode.MEDIA ? CeilingDisplayMode.TRAFFIC : CeilingDisplayMode.MEDIA;
        updateControls();
    }

    @Override
    protected void templateChanged() {
        transfers.visible = mode == CeilingDisplayMode.TRAFFIC && jrSelected();
        notice.setWidth(transfers.visible ? 146 : 296);
    }

    private void updateControls() {
        templateChanged();
        boolean traffic = mode == CeilingDisplayMode.TRAFFIC;
        line.visible = nextStop.visible = eta.visible = status.visible = traffic;
        destination.visible = notice.visible = turnaround.visible = traffic;
        mediaButton.visible = !traffic;
        updatePicker(traffic, traffic);
        sideButton.setMessage(sideLabel());
        linkedButton.setMessage(linkedLabel());
        modeButton.setMessage(modeLabel());
        modeButton.visible = !trafficOnly;
        sideButton.visible = linkedButton.visible = !singleSided;
        sideButton.active = !linked;
        setFocused(null);
    }

    private void editMedia() {
        if (!save(true)) return;
        ScreenGroup selectedGroup = singleSided ? doorGroup.screenGroup()
                : group.sideGroup(linked ? 0 : side);
        minecraft.setScreen(new ScreenEditorScreen(selectedGroup, this));
    }

    @Override
    protected void imported(TrafficImportResult result) {
        var defaults = result.defaults();
        if (!defaults.present()) return;
        line.setValue(defaults.line());
        destination.setValue(defaults.destination());
        nextStop.setValue(defaults.nextStop());
        eta.setValue(defaults.eta());
        status.setValue(defaults.status());
    }

    @Override
    protected void openStationAliases() {
        minecraft.setScreen(new StationAliasEditorScreen(template.getValue(),
                display.getLevel(), display.getBlockPos(), this));
    }

    @Override
    protected void submit(boolean close) {
        if (save(!close) && !close) {
            error = Component.translatable(LCD + "applied");
            messageColor = 0xFF62E6A7;
        }
    }

    private boolean save(boolean stayOpen) {
        if (!validTransfers(notice.getValue())) return false;
        remember();
        int other = 1 - side;
        boolean saveBoth = !linked && !drafts[other].equals(saved[other]);
        if (!drafts[side].valid() || saveBoth && !drafts[other].valid()) {
            error = Component.translatable(TRAFFIC + "error_field");
            messageColor = 0xFFFF6B6B;
            return false;
        }
        if (minecraft.level == null) return false;
        send(side, drafts[side]);
        saved[side] = drafts[side];
        if (linked) {
            saved[other] = drafts[other] = drafts[side];
        } else if (saveBoth) {
            send(other, drafts[other]);
            saved[other] = drafts[other];
        }
        if (!stayOpen) onClose();
        return true;
    }

    private void send(int index, Draft d) {
        if (movingEntityId >= 0) {
            PacketDistributor.sendToServer(new MovingCeilingDisplayUpdatePayload(movingEntityId,
                    display.getBlockPos(), index, linked, d.mode(), d.line(), d.destination(),
                    d.next(), d.eta(), d.status(), d.notice(), d.template(), d.overlay(), d.turnaround()));
        } else {
            PacketDistributor.sendToServer(new CeilingDisplayUpdatePayload(
                    minecraft.level.dimension().location(), display.getBlockPos(), index, linked, d.mode(),
                    d.line(), d.destination(), d.next(), d.eta(), d.status(), d.notice(), d.template(),
                    d.overlay(), d.turnaround()));
        }
    }

    private Component sideLabel() { return Component.translatable("screen.minescreen.ceiling.side",
            side == 0 ? "A" : "B"); }
    private Component linkedLabel() { return Component.translatable(linked
            ? "screen.minescreen.ceiling.linked" : "screen.minescreen.ceiling.independent"); }
    private Component modeLabel() { return Component.translatable("screen.minescreen.ceiling.mode",
            Component.translatable("screen.minescreen.ceiling.mode."
                    + mode.name().toLowerCase(java.util.Locale.ROOT))); }
}
