package dev.minescreen.client;

import java.util.ArrayList;
import java.util.List;

import org.joml.Matrix4f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import dev.minescreen.CeilingDisplayBlockEntity;
import dev.minescreen.CeilingDisplayGroup;
import dev.minescreen.CeilingDisplayGroupResolver;
import dev.minescreen.CeilingDisplayMode;
import dev.minescreen.DoorLcdGroup;
import dev.minescreen.DoorLcdGroupResolver;
import dev.minescreen.MineScreen;
import dev.minescreen.ScreenGeometry;
import dev.minescreen.ScreenGroup;
import dev.minescreen.client.compat.MovingStructureCompat;
import dev.minescreen.client.content.ScreenRenderSource;
import dev.minescreen.client.traffic.JrLcdStyle;
import dev.minescreen.client.traffic.LcdStyle;
import dev.minescreen.client.traffic.TrafficTemplateRepository;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.Level;

/** Two downward-facing display faces on an equilateral-triangular ceiling prism. */
public final class CeilingDisplayRenderer implements BlockEntityRenderer<CeilingDisplayBlockEntity> {
    private static final double CEILING_Y = 1.0D;
    private static final double RIDGE_Y = CEILING_Y - Math.sqrt(3.0D) * 0.5D;
    private static final int HOUSING_LIGHT = 0xFF28303B;
    private static final int HOUSING_MAIN = 0xFF1E232A;
    private static final int HOUSING_DARK = 0xFF141920;
    private final Font font;
    private final java.util.Map<CeilingDisplayBlockEntity, StationAnimation[]> stationAnimations =
            new java.util.WeakHashMap<>();

    public CeilingDisplayRenderer(BlockEntityRendererProvider.Context context) {
        font = context.getFont();
    }

    @Override
    public void render(CeilingDisplayBlockEntity display, float partialTick, PoseStack poseStack,
            MultiBufferSource buffers, int packedLight, int packedOverlay) {
        if (display.isRemoved() || display.getLevel() == null) return;
        if (display.getBlockState().is(MineScreen.CARRIAGE_INFO_DISPLAY_BLOCK.get())) {
            renderCarriageInfoDisplay(display, poseStack, buffers);
            return;
        }
        if (display.getBlockState().is(MineScreen.DOOR_LCD_BLOCK.get())) {
            renderDoorLcd(display, partialTick, poseStack, buffers);
            return;
        }
        CeilingDisplayGroup group = CeilingDisplayGroupResolver.resolve(display.getLevel(),
                display.getBlockPos());
        if (group == null || !group.master().equals(display.getBlockPos())) return;
        ScreenGroup sideA = group.sideGroup(0);
        ScreenGroup sideB = group.sideGroup(1);
        if (display.getLevel() instanceof net.minecraft.client.multiplayer.ClientLevel) {
            ScreenContentManager.registerAuxiliaryGroup(sideA);
            ScreenContentManager.registerAuxiliaryGroup(sideB);
        } else {
            ScreenContentManager.registerMovingGroup(display.getLevel(), sideA, partialTick);
            ScreenContentManager.registerMovingGroup(display.getLevel(), sideB, partialTick);
        }

        Vec3 axis = group.axis() == net.minecraft.core.Direction.Axis.X
                ? new Vec3(1, 0, 0) : new Vec3(0, 0, 1);
        Vec3 cross = group.axis() == net.minecraft.core.Direction.Axis.X
                ? new Vec3(0, 0, 1) : new Vec3(1, 0, 0);
        Vec3 up = new Vec3(0, 1, 0);
        Vec3 ridgeStart = cross.scale(0.5D).add(up.scale(RIDGE_Y));
        Vec3 ridgeEnd = ridgeStart.add(axis.scale(group.length()));
        Vec3 ceilingAStart = up.scale(CEILING_Y);
        Vec3 ceilingAEnd = ceilingAStart.add(axis.scale(group.length()));
        Vec3 ceilingBStart = cross.add(up.scale(CEILING_Y));
        Vec3 ceilingBEnd = ceilingBStart.add(axis.scale(group.length()));

        // Solid closed triangular prism flush to the carriage roof, with sealed end-caps and
        // sleek connected outer bezel frames on both sloping display faces.
        VertexConsumer housing = buffers.getBuffer(RenderType.textBackground());
        Matrix4f pose = poseStack.last().pose();
        doubleSidedQuad(housing, pose, ceilingAStart, ceilingAEnd, ceilingBEnd, ceilingBStart, HOUSING_LIGHT);
        doubleSidedQuad(housing, pose, ceilingAStart, ceilingAEnd, ridgeEnd, ridgeStart, HOUSING_DARK);
        doubleSidedQuad(housing, pose, ridgeStart, ridgeEnd, ceilingBEnd, ceilingBStart, HOUSING_DARK);
        doubleSidedTriangle(housing, pose, ceilingAStart, ceilingBStart, ridgeStart, HOUSING_MAIN);
        doubleSidedTriangle(housing, pose, ceilingAEnd, ceilingBEnd, ridgeEnd, HOUSING_MAIN);
        Vec3 normal0 = cross.scale(-Math.sqrt(3.0D) * 0.5D).add(up.scale(-0.5D)).normalize();
        Vec3 normal1 = cross.scale(Math.sqrt(3.0D) * 0.5D).add(up.scale(-0.5D)).normalize();
        renderBezelFrame(poseStack, buffers, ridgeStart, ceilingAStart, axis, group.length(),
                normal0, 0.045D, 0.038D);
        renderBezelFrame(poseStack, buffers, ridgeEnd, ceilingBEnd, axis.scale(-1), group.length(),
                normal1, 0.045D, 0.038D);
        renderSide(display, group, 0, sideA, ridgeStart, ceilingAStart, axis, cross.scale(-1),
                poseStack, buffers);
        renderSide(display, group, 1, sideB, ridgeEnd, ceilingBEnd, axis.scale(-1), cross,
                poseStack, buffers);
    }

    private void renderDoorLcd(CeilingDisplayBlockEntity display, float partialTick,
            PoseStack poseStack, MultiBufferSource buffers) {
        DoorLcdGroup group = DoorLcdGroupResolver.resolve(display.getLevel(), display.getBlockPos());
        if (group == null || !group.master().equals(display.getBlockPos())) return;
        ScreenGroup screenGroup = group.screenGroup();
        if (display.getLevel() instanceof net.minecraft.client.multiplayer.ClientLevel) {
            ScreenContentManager.registerAuxiliaryGroup(screenGroup);
        } else {
            ScreenContentManager.registerMovingGroup(display.getLevel(), screenGroup, partialTick);
        }
        Vec3 right = ScreenGeometry.right(group.facing()).normalize();
        Vec3 outward = ScreenGeometry.normal(group.facing()).normalize();
        Vec3 up = new Vec3(0, 1, 0);
        Vec3 wallOrigin = ScreenGeometry.origin(group.master(), group.facing())
                .subtract(Vec3.atLowerCornerOf(group.master()))
                .add(outward.scale(-1.002D));
        // Anchor the 45-degree wedge flush into the upper wall-ceiling corner so its solid
        // triangular backboard completely fills the cavity behind the angled display face.
        Vec3 cornerStart = wallOrigin.add(up.scale(1.0D));
        Vec3 topStart = cornerStart.add(outward.scale(0.72D));
        Vec3 bottomStart = wallOrigin.add(up.scale(0.28D));
        Vec3 span = right.scale(group.length());
        Vec3 cornerEnd = cornerStart.add(span);
        Vec3 topEnd = topStart.add(span);
        Vec3 bottomEnd = bottomStart.add(span);
        Vec3 normal = outward.subtract(up).normalize();

        VertexConsumer housing = buffers.getBuffer(RenderType.textBackground());
        Matrix4f pose = poseStack.last().pose();
        doubleSidedQuad(housing, pose, cornerStart, cornerEnd, topEnd, topStart, HOUSING_LIGHT);
        doubleSidedQuad(housing, pose, bottomStart, bottomEnd, cornerEnd, cornerStart, HOUSING_DARK);
        doubleSidedQuad(housing, pose, bottomStart, bottomEnd, topEnd, topStart, HOUSING_DARK);
        doubleSidedTriangle(housing, pose, cornerStart, topStart, bottomStart, HOUSING_MAIN);
        doubleSidedTriangle(housing, pose, cornerEnd, topEnd, bottomEnd, HOUSING_MAIN);
        renderBezelFrame(poseStack, buffers, bottomStart, topStart, right, group.length(),
                normal, 0.045D, 0.042D);

        int settingsSide = 0;
        if (display.mode(settingsSide) == CeilingDisplayMode.TRAFFIC) {
            renderDoorTraffic(display, settingsSide, group.length(), bottomStart, topStart, right,
                    normal, poseStack, buffers);
            return;
        }
        ScreenRenderSource source = ScreenContentManager.sourceForMoving(screenGroup);
        for (ScreenRenderSource.Pane pane : source.panes()) {
            pane.bind();
            VertexConsumer consumer = buffers.getBuffer(pane.renderType());
            Vec3 bottomLeft = doorFacePoint(bottomStart, topStart, right, group.length(),
                    pane.left(), pane.bottom(), normal);
            Vec3 bottomRight = doorFacePoint(bottomStart, topStart, right, group.length(),
                    pane.right(), pane.bottom(), normal);
            Vec3 topRight = doorFacePoint(bottomStart, topStart, right, group.length(),
                    pane.right(), pane.top(), normal);
            Vec3 topLeft = doorFacePoint(bottomStart, topStart, right, group.length(),
                    pane.left(), pane.top(), normal);
            float u0 = pane.flipHorizontal() ? 1.0F : 0.0F;
            float u1 = pane.flipHorizontal() ? 0.0F : 1.0F;
            texturedQuad(consumer, poseStack.last().pose(), bottomLeft, bottomRight, topRight,
                    topLeft, u0, u1, 0.0F, 1.0F);
        }
    }

    private void renderCarriageInfoDisplay(CeilingDisplayBlockEntity display,
            PoseStack poseStack, MultiBufferSource buffers) {
        DoorLcdGroup group = DoorLcdGroupResolver.resolve(display.getLevel(),
                display.getBlockPos());
        if (group == null || !group.master().equals(display.getBlockPos())) return;
        Vec3 right = ScreenGeometry.right(group.facing()).normalize();
        Vec3 outward = ScreenGeometry.normal(group.facing()).normalize();
        Vec3 up = new Vec3(0, 1, 0);
        Vec3 wallOrigin = ScreenGeometry.origin(group.master(), group.facing())
                .subtract(Vec3.atLowerCornerOf(group.master()))
                .add(outward.scale(-1.002D));
        // Ultra-thin (~0.72px) solid backboard flush against the wall, framed by a slim (~0.7px)
        // connected outer bezel (~1.4px total depth).
        renderOrientedBox(poseStack, buffers, wallOrigin.add(up.scale(0.12D)),
                right.scale(group.length()), up.scale(0.76D), outward.scale(0.045D));
        renderBezelFrame(poseStack, buffers,
                wallOrigin.add(up.scale(0.12D)).add(outward.scale(0.045D)),
                wallOrigin.add(up.scale(0.88D)).add(outward.scale(0.045D)),
                right, group.length(), outward, 0.045D, 0.043D);

        Vec3 origin = wallOrigin.add(outward.scale(0.047D));
        var template = TrafficTemplateRepository.resolve(display.templateId(0));
        LcdStyle style = LcdStyle.find(template.id());
        boolean themed = style != null && style != LcdStyle.TRANSIT;
        Vec3 panelBottom = origin.add(up.scale(0.16D));
        Vec3 panelTop = origin.add(up.scale(0.84D));
        float sideInset = 0.042F / group.length();
        solidQuad(buffers.getBuffer(RenderType.textBackground()), poseStack.last().pose(),
                doorFacePoint(panelBottom, panelTop, right, group.length(), sideInset, 0, outward)
                        .add(outward.scale(0.002D)),
                doorFacePoint(panelBottom, panelTop, right, group.length(), 1.0F - sideInset, 0, outward)
                        .add(outward.scale(0.002D)),
                doorFacePoint(panelBottom, panelTop, right, group.length(), 1.0F - sideInset, 1, outward)
                        .add(outward.scale(0.002D)),
                doorFacePoint(panelBottom, panelTop, right, group.length(), sideInset, 1, outward)
                        .add(outward.scale(0.002D)),
                themed ? style.background : 0xFF05080D);

        int logicalWidth = Math.max(144, 144 * group.length());
        Vec3 down = new Vec3(0, -1, 0);
        Vec3 topLeft = origin.add(right.scale(0.055D)).add(up.scale(0.81D))
                .add(outward.scale(0.015D));
        Matrix4f transform = basis(topLeft, right, down, outward,
                (group.length() - 0.11D) / logicalWidth, 0.62D / 64.0D);
        poseStack.pushPose();
        poseStack.mulPose(transform);
        TrafficValues values = trafficValues(display, 0);
        String rawTemplateId = template.id();
        if (rawTemplateId.equals("melbourne_metro") || rawTemplateId.startsWith("melbourne_cabin")) {
            int doorSide = MovingStructureCompat.carriageDoorSide(display.getLevel(), right,
                    values.nextStop());
            renderMelbourneCabinCeiling(display.getLevel(), values, rawTemplateId, 0xFF279FD5,
                    doorSide, logicalWidth, 64, poseStack, buffers);
        } else if (JrLcdRenderer.supports(template)) {
            renderScriptTraffic(display, 0, template, values, logicalWidth, 64, poseStack, buffers);
        } else if (themed) {
            renderBuiltin(values, logicalWidth, 64, style, poseStack, buffers);
        } else {
            renderInfoStrip(values, logicalWidth, display.getLevel(), poseStack, buffers);
        }
        renderOverlay(display, 0, logicalWidth, 64, poseStack, buffers);
        poseStack.popPose();
    }

    private void renderSide(CeilingDisplayBlockEntity display, CeilingDisplayGroup group, int side,
            ScreenGroup screenGroup, Vec3 bottomStart, Vec3 ridgeStart, Vec3 horizontal,
            Vec3 outward, PoseStack poseStack, MultiBufferSource buffers) {
        int settingsSide = display.linkedSides() ? 0 : side;
        if (display.mode(settingsSide) == CeilingDisplayMode.TRAFFIC) {
            renderTraffic(display, settingsSide, group.length(), bottomStart, ridgeStart, horizontal,
                    outward, poseStack, buffers);
            return;
        }
        ScreenRenderSource source;
        if (display.linkedSides() && side == 1) {
            source = ScreenContentManager.sourceForMoving(group.sideGroup(0));
        } else {
            source = ScreenContentManager.sourceForMoving(screenGroup);
        }
        for (ScreenRenderSource.Pane pane : source.panes()) {
            pane.bind();
            VertexConsumer consumer = buffers.getBuffer(pane.renderType());
            Vec3 bottomLeft = facePoint(bottomStart, ridgeStart, horizontal, group.length(),
                    pane.left(), pane.bottom(), outward);
            Vec3 bottomRight = facePoint(bottomStart, ridgeStart, horizontal, group.length(),
                    pane.right(), pane.bottom(), outward);
            Vec3 topRight = facePoint(bottomStart, ridgeStart, horizontal, group.length(),
                    pane.right(), pane.top(), outward);
            Vec3 topLeft = facePoint(bottomStart, ridgeStart, horizontal, group.length(),
                    pane.left(), pane.top(), outward);
            float u0 = pane.flipHorizontal() ? 1.0F : 0.0F;
            float u1 = pane.flipHorizontal() ? 0.0F : 1.0F;
            texturedQuad(consumer, poseStack.last().pose(), bottomLeft, bottomRight, topRight,
                    topLeft, u0, u1, 0.0F, 1.0F);
        }
    }

    private void renderTraffic(CeilingDisplayBlockEntity display, int side, int length,
            Vec3 bottomStart, Vec3 ridgeStart, Vec3 horizontal, Vec3 outward, PoseStack poseStack,
            MultiBufferSource buffers) {
        TrafficTemplateRepository.Template template = TrafficTemplateRepository.resolve(
                display.templateId(side));
        if (display.overlayTemplateId(side).isBlank() && template.textSequence().present()) {
            template = TrafficTemplateRepository.Template.BUILTIN;
        }
        TrafficValues values = trafficValues(display, side);
        String rawTplId = display.templateId(side) == null ? ""
                : display.templateId(side).trim().toLowerCase(java.util.Locale.ROOT);
        int bgColor = (rawTplId.equals("melbourne_metro")
                || rawTplId.startsWith("melbourne_cabin")) ? 0xFF070B10
                : template.backgroundColor();
        if (JrLcdRenderer.supports(template)) bgColor = 0xFF111820;
        VertexConsumer background = buffers.getBuffer(RenderType.textBackground());
        solidQuad(background, poseStack.last().pose(),
                facePoint(bottomStart, ridgeStart, horizontal, length, 0, 1, outward),
                facePoint(bottomStart, ridgeStart, horizontal, length, 1, 1, outward),
                facePoint(bottomStart, ridgeStart, horizontal, length, 1, 0, outward),
                facePoint(bottomStart, ridgeStart, horizontal, length, 0, 0, outward),
                bgColor);
        if (template.texture() != null) {
            VertexConsumer texture = buffers.getBuffer(ScreenRenderType.screen(template.texture()));
            Vec3 textureLift = outward.normalize().scale(0.004D);
            texturedQuad(texture, poseStack.last().pose(),
                    facePoint(bottomStart, ridgeStart, horizontal, length, 0, 1, outward)
                            .add(textureLift),
                    facePoint(bottomStart, ridgeStart, horizontal, length, 1, 1, outward)
                            .add(textureLift),
                    facePoint(bottomStart, ridgeStart, horizontal, length, 1, 0, outward)
                            .add(textureLift),
                    facePoint(bottomStart, ridgeStart, horizontal, length, 0, 0, outward)
                            .add(textureLift),
                    0, 1, 0, 1);
        }
        Vec3 down = bottomStart.subtract(ridgeStart).normalize();
        double slopeLength = bottomStart.distanceTo(ridgeStart);
        // X-axis prisms enumerate both faces from the viewer's right. Rebase the LCD
        // (including its text overlay) at the opposite end without swapping side settings.
        if (JrLcdRenderer.supports(template) && horizontal.cross(down).dot(outward) > 0) {
            ridgeStart = ridgeStart.add(horizontal.scale(length));
            horizontal = horizontal.scale(-1);
        }
        Vec3 topLeft = ridgeStart.add(horizontal.normalize().scale(0.06D))
                .add(down.scale(0.06D)).add(outward.normalize().scale(0.015D));
        int logicalWidth = Math.max(112, 112 * length);
        Matrix4f basis = basis(topLeft, horizontal.normalize(), down, outward.normalize(),
                (length - 0.12D) / logicalWidth, (slopeLength - 0.12D) / 84.0D);
        poseStack.pushPose();
        poseStack.mulPose(basis);
        renderTrafficContent(display, side, template, values, horizontal.normalize(),
                logicalWidth, 84, poseStack, buffers);
        renderOverlay(display, side, logicalWidth, 84, poseStack, buffers);
        poseStack.popPose();
    }

    private void renderDoorTraffic(CeilingDisplayBlockEntity display, int side, int length,
            Vec3 bottomStart, Vec3 topStart, Vec3 horizontal, Vec3 outward, PoseStack poseStack,
            MultiBufferSource buffers) {
        TrafficTemplateRepository.Template template = TrafficTemplateRepository.resolve(
                display.templateId(side));
        if (display.overlayTemplateId(side).isBlank() && template.textSequence().present()) {
            template = TrafficTemplateRepository.Template.BUILTIN;
        }
        String rawTplId = display.templateId(side) == null ? ""
                : display.templateId(side).trim().toLowerCase(java.util.Locale.ROOT);
        int bgColor = (rawTplId.equals("melbourne_metro")
                || rawTplId.startsWith("melbourne_cabin")) ? 0xFF070B10
                : template.backgroundColor();
        if (JrLcdRenderer.supports(template)) bgColor = 0xFF111820;
        solidQuad(buffers.getBuffer(RenderType.textBackground()), poseStack.last().pose(),
                doorFacePoint(bottomStart, topStart, horizontal, length, 0, 0, outward),
                doorFacePoint(bottomStart, topStart, horizontal, length, 1, 0, outward),
                doorFacePoint(bottomStart, topStart, horizontal, length, 1, 1, outward),
                doorFacePoint(bottomStart, topStart, horizontal, length, 0, 1, outward),
                bgColor);
        if (template.texture() != null) {
            Vec3 textureLift = outward.normalize().scale(0.004D);
            texturedQuad(buffers.getBuffer(ScreenRenderType.screen(template.texture())),
                    poseStack.last().pose(),
                    doorFacePoint(bottomStart, topStart, horizontal, length, 0, 0, outward)
                            .add(textureLift),
                    doorFacePoint(bottomStart, topStart, horizontal, length, 1, 0, outward)
                            .add(textureLift),
                    doorFacePoint(bottomStart, topStart, horizontal, length, 1, 1, outward)
                            .add(textureLift),
                    doorFacePoint(bottomStart, topStart, horizontal, length, 0, 1, outward)
                            .add(textureLift),
                    0, 1, 0, 1);
        }
        Vec3 down = bottomStart.subtract(topStart).normalize();
        double slopeLength = bottomStart.distanceTo(topStart);
        Vec3 topLeft = topStart.add(horizontal.normalize().scale(0.06D))
                .add(down.scale(0.06D)).add(outward.normalize().scale(0.015D));
        int logicalWidth = Math.max(112, 112 * length);
        Matrix4f transform = basis(topLeft, horizontal.normalize(), down, outward,
                (length - 0.12D) / logicalWidth, (slopeLength - 0.12D) / 84.0D);
        poseStack.pushPose();
        poseStack.mulPose(transform);
        renderTrafficContent(display, side, template, trafficValues(display, side),
                horizontal.normalize(), logicalWidth, 84, poseStack, buffers);
        renderOverlay(display, side, logicalWidth, 84, poseStack, buffers);
        poseStack.popPose();
    }

    private void renderTrafficContent(CeilingDisplayBlockEntity display, int side,
            TrafficTemplateRepository.Template template, TrafficValues values, Vec3 screenRight,
            int logicalWidth, int logicalHeight, PoseStack poseStack, MultiBufferSource buffers) {
        String rawId = display.templateId(side) == null ? ""
                : display.templateId(side).trim().toLowerCase(java.util.Locale.ROOT);
        if (rawId.equals("melbourne_metro") || rawId.startsWith("melbourne_cabin")) {
            int doorSide = MovingStructureCompat.carriageDoorSide(display.getLevel(), screenRight,
                    values.nextStop());
            renderMelbourneCabinCeiling(display.getLevel(), values, rawId, 0xFF279FD5,
                    doorSide, logicalWidth, logicalHeight, poseStack, buffers);
        } else if (template.layout().equals("rmp_native_v1") && template.rmpDiagram() != null) {
            renderRmpTraffic(display, side, template, values, logicalWidth, logicalHeight,
                    poseStack, buffers);
        } else if (JrLcdRenderer.supports(template)
                || template.layout().equals("script_scene_v1") && !template.scene().isEmpty()) {
            renderScriptTraffic(display, side, template, values, logicalWidth, logicalHeight,
                    poseStack, buffers);
        } else if (LcdStyle.find(template.id()) != null) {
            renderBuiltin(values, logicalWidth, logicalHeight, LcdStyle.find(template.id()),
                    poseStack, buffers);
        } else {
            renderPassengerTraffic(values, logicalWidth, logicalHeight, template.textColor(),
                    template.accentColor(), poseStack, buffers);
        }
    }

    private void renderMelbourneCabinCeiling(Level level, TrafficValues values,
            String selectedTemplate, int accentColor, int doorSide, int width, int height,
            PoseStack poseStack, MultiBufferSource buffers) {
        MovingStructureCompat.CarriageTrainStatus liveTrain =
                MovingStructureCompat.carriageTrainStatus(level);
        dev.minescreen.TrainServiceProfile profile = liveTrain == null
                ? dev.minescreen.TrainServiceProfile.EMPTY
                : ClientTrainProfileState.profile(liveTrain.trainId());
        if (profile.hasLineColor()) {
            accentColor = profile.lineColor();
        }
        long etaTicks = liveTrain == null ? -1L : liveTrain.etaTicks();
        double distance = liveTrain == null ? Double.NaN : liveTrain.distance();
        boolean showArrivalBanner = TextDisplayRenderer.shouldShowMelbourneCabinArrivalBanner(
                selectedTemplate, values.phase(), etaTicks, distance, level);
        final int white = 0xFFF4F6F8;
        final int passedColor = 0xFF8E9FAD;
        final int darkText = 0xFF0A121A;
        final int ruleColor = 0xFF5A6774;

        if (showArrivalBanner) {
            float margin = Math.max(4.0F, width * 0.035F);
            float dividerX = width * 0.68F;
            String stationText = (values.nextStop() == null || values.nextStop().isBlank())
                    ? (values.destination() == null || values.destination().isBlank()
                            ? "Awaiting Route" : values.destination())
                    : values.nextStop();
            String callout = switch (values.phase()) {
                case ARRIVED -> "Now at";
                case APPROACHING -> "Now arriving at";
                case WAITING_SIGNAL -> "Held at signal";
                case EN_ROUTE, NO_ROUTE -> "Next station";
            };
            float leftCenter = dividerX * 0.50F;
            float calloutScale = 0.64F;
            float calloutTextW = font.width(callout) * calloutScale;
            float bubbleW = Math.min(dividerX - margin * 2.0F, calloutTextW + 10.0F);
            float bubbleH = Math.max(9.0F, font.lineHeight * calloutScale + 4.0F);
            float bubbleX = Math.max(margin, leftCenter - bubbleW * 0.5F);
            float bubbleY = Math.max(4.0F, height * 0.14F);

            float pillScale = 1.15F;
            float maxPillW = Math.max(24.0F, dividerX - margin * 2.0F - 4.0F);
            float pillW = Math.min(maxPillW,
                    Math.max(bubbleW + 12.0F, font.width(stationText) * pillScale + 12.0F));
            float pillH = Math.max(15.0F, Math.min(height * 0.44F,
                    font.lineHeight * pillScale + 7.0F));
            float pillX = Math.max(margin, leftCenter - pillW * 0.5F);
            float pillY = bubbleY + bubbleH + 3.0F;

            VertexConsumer geom = buffers.getBuffer(RenderType.textBackground());
            Matrix4f pose = poseStack.last().pose();
            logicalQuad(geom, pose, bubbleX, bubbleY, bubbleX + bubbleW, bubbleY + bubbleH, white);
            logicalQuad(geom, pose, leftCenter - 2.2F, bubbleY + bubbleH,
                    leftCenter + 2.2F, bubbleY + bubbleH + 1.2F, white);
            logicalQuad(geom, pose, leftCenter - 1.0F, bubbleY + bubbleH + 1.2F,
                    leftCenter + 1.0F, bubbleY + bubbleH + 2.2F, white);
            logicalQuad(geom, pose, pillX, pillY, pillX + pillW, pillY + pillH, accentColor);
            logicalQuad(geom, pose, dividerX - 0.5F, height * 0.14F, dividerX + 0.5F,
                    height * 0.86F, ruleColor);

            float rightX = dividerX + Math.max(4.0F, width * 0.025F);
            float rightW = Math.max(12.0F, width - rightX - margin);
            float doorH = Math.max(8.5F, Math.min(16.0F, pillH * 0.52F));
            float leafW = Math.max(3.6F, doorH * 0.42F);
            float iconY = pillY + pillH - doorH;
            float arrowSpan = Math.min(doorH * 0.85F, Math.max(4.5F, rightW - leafW * 2.0F - 6.5F));
            float arrowMidY = iconY + doorH * 0.5F;
            boolean opensLeft = doorSide < 0;
            float doorX;
            if (opensLeft) {
                float arrowX0 = rightX + 1.0F;
                float arrowX1 = arrowX0 + arrowSpan;
                doorX = arrowX1 + 4.5F;
                if (arrowX1 > arrowX0 + 2.5F) {
                    logicalQuad(geom, pose, arrowX0, arrowMidY - 0.8F, arrowX1, arrowMidY + 0.8F,
                            white);
                    logicalLine(geom, pose, arrowX0, arrowMidY, arrowX0 + 3.2F, arrowMidY - 3.0F,
                            1.4D, white);
                    logicalLine(geom, pose, arrowX0, arrowMidY, arrowX0 + 3.2F, arrowMidY + 3.0F,
                            1.4D, white);
                }
            } else {
                doorX = rightX + 1.0F;
                float arrowX0 = doorX + leafW * 2.0F + 4.5F;
                float arrowX1 = Math.min(width - margin, arrowX0 + arrowSpan);
                if (arrowX1 > arrowX0 + 2.5F) {
                    logicalQuad(geom, pose, arrowX0, arrowMidY - 0.8F, arrowX1, arrowMidY + 0.8F,
                            white);
                    logicalLine(geom, pose, arrowX1 - 3.2F, arrowMidY - 3.0F, arrowX1, arrowMidY,
                            1.4D, white);
                    logicalLine(geom, pose, arrowX1 - 3.2F, arrowMidY + 3.0F, arrowX1, arrowMidY,
                            1.4D, white);
                }
            }
            logicalQuad(geom, pose, doorX, iconY, doorX + leafW, iconY + doorH, white);
            logicalQuad(geom, pose, doorX + leafW + 1.2F, iconY,
                    doorX + leafW * 2.0F + 1.2F, iconY + doorH, white);

            drawFitted(callout,
                    bubbleX + (bubbleW - Math.min(bubbleW - 4.0F, calloutTextW)) * 0.5F,
                    bubbleY + (bubbleH - font.lineHeight * calloutScale) * 0.5F,
                    bubbleW - 4.0F, darkText, calloutScale, poseStack, buffers);
            float fitPillScale = Math.min(pillScale,
                    (pillW - 8.0F) / Math.max(1.0F, font.width(stationText)));
            drawFitted(stationText,
                    pillX + (pillW - Math.min(pillW - 6.0F, font.width(stationText) * fitPillScale))
                            * 0.5F,
                    pillY + (pillH - font.lineHeight * fitPillScale) * 0.5F,
                    pillW - 6.0F, darkText, fitPillScale, poseStack, buffers);
            drawFitted("Doors opening", rightX, bubbleY + 0.5F, rightW, white, 0.48F,
                    poseStack, buffers);
            drawFitted("this side", rightX, bubbleY + 0.5F + font.lineHeight * 0.48F + 1.2F,
                    rightW, white, 0.48F, poseStack, buffers);
            return;
        }

        // Linear Route Strip (Image 2)
        float margin = Math.max(5.0F, width * 0.04F);
        float lineY = height * 0.55F;
        float footerRuleY = height * 0.72F;
        List<String> stops = new ArrayList<>();
        for (String s : values.upcomingStops()) {
            if (!TextDisplayRenderer.isSkippedStopEntry(s)) {
                String clean = TextDisplayRenderer.stripSkippedPrefix(s);
                if (!clean.isBlank()) stops.add(clean);
            }
        }
        if (stops.isEmpty()) {
            if (!values.nextStop().isBlank()) stops.add(values.nextStop());
            if (!values.destination().isBlank()
                    && (stops.isEmpty() || !stops.getLast().equalsIgnoreCase(values.destination()))) {
                stops.add(values.destination());
            }
        }
        if (stops.isEmpty()) {
            stops.add("Station 1");
            stops.add("Station 2");
        }
        int activeIdx = 0;
        for (int i = 0; i < stops.size(); i++) {
            if (stops.get(i).equalsIgnoreCase(values.nextStop())) {
                activeIdx = i;
                break;
            }
        }
        int maxVisible = width >= 260 ? 9 : width >= 170 ? 6 : 4;
        if (stops.size() > maxVisible) {
            int start = Math.max(0, Math.min(activeIdx - 1, stops.size() - maxVisible));
            stops = new ArrayList<>(stops.subList(start, start + maxVisible));
            activeIdx = Math.max(0, activeIdx - start);
        }

        float lineStartX = margin + 4.0F;
        float lineEndX = width - margin - 10.0F;
        VertexConsumer geom = buffers.getBuffer(RenderType.textBackground());
        Matrix4f pose = poseStack.last().pose();
        logicalQuad(geom, pose, lineStartX, lineY - 1.4F, lineEndX, lineY + 1.4F, accentColor);
        logicalQuad(geom, pose, margin, footerRuleY - 0.5F, width - margin, footerRuleY + 0.3F,
                ruleColor);

        int n = stops.size();
        float spanX = Math.max(10.0F, lineEndX - lineStartX - 8.0F);
        float stepX = n <= 1 ? 0.0F : spanX / (n - 1);
        for (int i = 0; i < n; i++) {
            float nodeX = n == 1 ? (lineStartX + lineEndX) * 0.5F : (lineStartX + 4.0F + i * stepX);
            if (i == activeIdx) {
                logicalQuad(geom, pose, nodeX - 2.0F, lineY - 2.0F, nodeX + 2.0F, lineY + 2.0F,
                        white);
            } else {
                logicalQuad(geom, pose, nodeX - 0.8F, lineY - 2.2F, nodeX + 0.8F, lineY + 2.2F,
                        i < activeIdx ? passedColor : white);
            }
        }

        float labelScale = 0.52F;
        float maxLabelLen = Math.max(24.0F, lineY * 1.45F);
        for (int i = 0; i < n; i++) {
            float nodeX = n == 1 ? (lineStartX + lineEndX) * 0.5F : (lineStartX + 4.0F + i * stepX);
            String name = stops.get(i);
            float scale = Math.min(labelScale, maxLabelLen / Math.max(1.0F, font.width(name)));
            float textW = font.width(name) * scale;
            float textH = font.lineHeight * scale;
            poseStack.pushPose();
            poseStack.translate(nodeX, lineY - 4.0F, 0.015D);
            poseStack.mulPose(Axis.ZP.rotationDegrees(-28.0F));
            if (i == activeIdx) {
                logicalQuad(buffers.getBuffer(RenderType.textBackground()), poseStack.last().pose(),
                        -1.5F, -textH - 1.0F, textW + 3.0F, 1.2F, accentColor);
                poseStack.pushPose();
                poseStack.translate(0.5D, -textH, 0.01D);
                poseStack.scale(scale, scale, 1.0F);
                font.drawInBatch(Component.literal(name).getVisualOrderText(), 0.0F, 0.0F,
                        darkText, false, poseStack.last().pose(), buffers,
                        Font.DisplayMode.POLYGON_OFFSET, 0, LightTexture.FULL_BRIGHT);
                poseStack.popPose();
            } else {
                poseStack.translate(0.0D, -textH, 0.01D);
                poseStack.scale(scale, scale, 1.0F);
                font.drawInBatch(Component.literal(name).getVisualOrderText(), 0.0F, 0.0F,
                        i < activeIdx ? passedColor : white, false, poseStack.last().pose(),
                        buffers, Font.DisplayMode.POLYGON_OFFSET, 0, LightTexture.FULL_BRIGHT);
            }
            poseStack.popPose();
        }

        String term = values.destination().isBlank() ? stops.getLast() : values.destination();
        String patternLabel = TextDisplayRenderer.melbourneStoppingPatternLabel(profile,
                values.upcomingStops(), values.serviceType(), values.line(), false, false);
        if (patternLabel.equalsIgnoreCase("Stops all stations")) {
            patternLabel = "Stopping all stations";
        }
        String footer = "To " + term + "     " + patternLabel;
        float footerScale = 0.64F;
        float footerY = footerRuleY + (height - footerRuleY - font.lineHeight * footerScale) * 0.5F;
        drawFitted(footer, margin, footerY, width - margin * 2.0F, white, footerScale,
                poseStack, buffers);
    }

    private void renderOverlay(CeilingDisplayBlockEntity display, int side, int width, int height,
            PoseStack poseStack, MultiBufferSource buffers) {
        String overlayId = display.overlayTemplateId(side);
        TrafficTemplateRepository.Template overlay;
        if (overlayId.isBlank()) {
            overlay = TrafficTemplateRepository.resolve(display.templateId(side));
            if (!overlay.textSequence().present()) return;
        } else {
            overlay = TrafficTemplateRepository.resolve(overlayId);
        }
        if (!overlay.textSequence().present()) return;
        renderTextSequence(display.getLevel(), overlay, width, height, poseStack, buffers);
    }

    /**
     * Dynamic TXT documents use the synchronized world game time as their clock. The imported
     * template contains only bounded UTF-8 text and timing metadata; local file paths are never
     * consulted by the renderer or sent to the server.
     */
    private void renderTextSequence(Level level, TrafficTemplateRepository.Template overlay,
            int width, int height, PoseStack poseStack, MultiBufferSource buffers) {
        TrafficTemplateRepository.TextSequence sequence = overlay.textSequence();
        long totalTicks = sequence.frames().stream()
                .mapToLong(TrafficTemplateRepository.TextFrame::durationTicks).sum();
        if (totalTicks <= 0L) return;
        long elapsed = Math.max(0L, level.getGameTime());
        long cursor = sequence.loop() ? Math.floorMod(elapsed, totalTicks)
                : Math.min(elapsed, totalTicks - 1L);
        TrafficTemplateRepository.TextFrame selected = sequence.frames().getLast();
        int selectedIndex = sequence.frames().size() - 1;
        long frameStart = 0L;
        for (int index = 0; index < sequence.frames().size(); index++) {
            TrafficTemplateRepository.TextFrame candidate = sequence.frames().get(index);
            long end = frameStart + candidate.durationTicks();
            if (cursor < end) {
                selected = candidate;
                selectedIndex = index;
                break;
            }
            frameStart = end;
        }
        long localTicks = Math.max(0L, cursor - frameStart);
        double progress = Math.min(1.0D,
                localTicks / (double) Math.max(1, selected.durationTicks()));
        boolean holdLast = !sequence.loop() && selectedIndex == sequence.frames().size() - 1;
        String text = selected.text();
        int alpha = 255;
        float slide = 0.0F;
        switch (selected.transition()) {
            case "fade" -> {
                double opacity = Math.min(1.0D, progress / 0.16D);
                if (!holdLast) {
                    opacity = Math.min(opacity, Math.max(0.0D, (1.0D - progress) / 0.16D));
                }
                alpha = Math.max(4, (int) Math.round(255.0D * opacity));
            }
            case "slide_left" -> {
                if (progress < 0.18D) {
                    slide = (float) (width * (1.0D - progress / 0.18D));
                } else if (!holdLast && progress > 0.82D) {
                    slide = (float) (-width * ((progress - 0.82D) / 0.18D));
                }
            }
            case "typewriter" -> {
                int[] points = text.codePoints().toArray();
                int visible = Math.max(1, Math.min(points.length,
                        (int) Math.ceil(points.length * Math.min(1.0D, progress / 0.72D))));
                text = new String(points, 0, visible);
            }
            case "blink" -> alpha = (localTicks / 6L & 1L) == 0L ? 255 : 72;
            default -> {
            }
        }
        int animatedColor = (overlay.textColor() & 0x00FFFFFF) | (alpha << 24);
        int maximumWidth = Math.max(1, width - 12);
        List<FormattedCharSequence> lines = new ArrayList<>();
        for (String paragraph : text.split("\n", -1)) {
            if (paragraph.isEmpty()) {
                lines.add(Component.empty().getVisualOrderText());
            } else {
                lines.addAll(font.split(Component.literal(paragraph), maximumWidth));
            }
        }
        int maximumLines = Math.min(3,
                Math.max(1, (height - 8) / Math.max(1, font.lineHeight)));
        if (lines.size() > maximumLines) lines = lines.subList(0, maximumLines);
        int bandHeight = Math.min(height, lines.size() * font.lineHeight + 8);
        int bandTop = switch (sequence.position()) {
            case "top" -> 0;
            case "center" -> Math.max(0, (height - bandHeight) / 2);
            default -> Math.max(0, height - bandHeight);
        };
        poseStack.pushPose();
        poseStack.translate(0.0D, 0.0D, 0.08D);
        logicalQuad(buffers.getBuffer(RenderType.textBackground()), poseStack.last().pose(),
                0, bandTop, width, bandTop + bandHeight, overlay.backgroundColor());
        float y = bandTop
                + Math.max(3.0F, (bandHeight - lines.size() * font.lineHeight) * 0.5F);
        for (FormattedCharSequence line : lines) {
            float x = switch (selected.align()) {
                case "left" -> 6.0F;
                case "right" -> width - 6.0F - font.width(line);
                default -> (width - font.width(line)) * 0.5F;
            };
            font.drawInBatch(line, x + slide, y, animatedColor, false, poseStack.last().pose(),
                    buffers, Font.DisplayMode.POLYGON_OFFSET, 0, LightTexture.FULL_BRIGHT);
            y += font.lineHeight;
        }
        poseStack.popPose();
    }

    private void renderRmpTraffic(CeilingDisplayBlockEntity display, int side,
            TrafficTemplateRepository.Template template, TrafficValues values, int width,
            int height, PoseStack poseStack, MultiBufferSource buffers) {
        TrafficTemplateRepository.RmpDiagram diagram = template.rmpDiagram();
        double spanX = Math.max(1.0D, diagram.maxX() - diagram.minX());
        double spanY = Math.max(1.0D, diagram.maxY() - diagram.minY());
        double margin = 5.0D;
        double header = 13.0D;
        double scale = Math.min(Math.max(1.0D, width - margin * 2.0D) / spanX,
                Math.max(1.0D, height - margin * 2.0D - header) / spanY);
        double mapWidth = spanX * scale;
        double mapHeight = spanY * scale;
        double offsetX = (width - mapWidth) * 0.5D - diagram.minX() * scale;
        double offsetY = header + (height - header - mapHeight) * 0.5D - diagram.minY() * scale;
        VertexConsumer geometry = buffers.getBuffer(RenderType.textBackground());
        Matrix4f pose = poseStack.last().pose();
        for (TrafficTemplateRepository.RmpEdge edge : diagram.edges()) {
            TrafficTemplateRepository.RmpNode from = diagram.nodes().get(edge.from());
            TrafficTemplateRepository.RmpNode to = diagram.nodes().get(edge.to());
            logicalLine(geometry, pose, from.x() * scale + offsetX,
                    from.y() * scale + offsetY, to.x() * scale + offsetX,
                    to.y() * scale + offsetY, Math.max(1.0D, Math.min(2.5D, scale * 0.07D)),
                    edge.color());
        }
        int labelStride = Math.max(1, (diagram.nodes().size() + 31) / 32);
        for (int index = 0; index < diagram.nodes().size(); index++) {
            TrafficTemplateRepository.RmpNode node = diagram.nodes().get(index);
            double x = node.x() * scale + offsetX;
            double y = node.y() * scale + offsetY;
            double radius = Math.max(1.1D, Math.min(2.6D, scale * 0.09D));
            logicalQuad(buffers.getBuffer(RenderType.textBackground()), pose,
                    x - radius, y - radius, x + radius, y + radius,
                    template.accentColor());
            if (index % labelStride == 0 && !node.name().isBlank()) {
                String name = font.plainSubstrByWidth(node.name(), Math.max(18, width / 6));
                font.drawInBatch(Component.literal(name).getVisualOrderText(), (float) (x + radius + 1),
                        (float) (y - font.lineHeight * 0.5F), template.textColor(), false, pose,
                        buffers, Font.DisplayMode.POLYGON_OFFSET, 0, LightTexture.FULL_BRIGHT);
            }
        }
        drawLine(values.line() + "  " + values.destination(), width, 1,
                template.textColor(), poseStack, buffers);
    }

    private void renderScriptTraffic(CeilingDisplayBlockEntity display, int side,
            TrafficTemplateRepository.Template source, TrafficValues values, int width,
            int height, PoseStack poseStack, MultiBufferSource buffers) {
        JrLcdStyle jr = JrLcdStyle.find(source.id());
        TrafficTemplateRepository.Template template = source;
        if (jr != null) {
            var info = JrTransfers.decode(values.notice());
            // JR renders the journey phase in its own header. The generic status is not a stop or notice.
            String notice = values.dynamic() ? info.notice() : LcdBoard.join(values.status(), info.notice());
            var data = new LcdBoard.Data(values.line(), values.destination(), "", values.nextStop(),
                    values.eta(), notice, "", info.routes());
            long ticks = display.getLevel().getGameTime();
            template = values.dynamic() ? JrLcdPages.live(jr, data, values.upcomingStops(), values.train(), ticks)
                    : JrLcdPages.resolve(jr, data, java.util.List.of(), 0, 0, false, ticks);
        }
        boolean lcd = JrLcdRenderer.supports(template);
        if (lcd) {
            if (JrLcdRenderer.draw(template, text -> expand(text, display, side, source, values),
                    width, height, poseStack, buffers)) return;
            poseStack.pushPose();
            height = JrLcdRenderer.scaleFallback(template, width, height, poseStack);
            width = 320;
        }
        int order = 0;
        for (TrafficTemplateRepository.SceneElement element : template.scene()) {
            poseStack.pushPose();
            poseStack.translate(0, 0, TrafficTemplateRepository.SceneElement.depth(order++, template.scene().size()));
            Matrix4f pose = poseStack.last().pose();
            double x = element.x() * width;
            double y = element.y() * height;
            switch (element.type()) {
                case "rect" -> logicalQuad(buffers.getBuffer(RenderType.textBackground()), pose, x, y,
                        x + element.width() * width, y + element.height() * height, element.color());
                case "ellipse" -> logicalEllipse(buffers.getBuffer(RenderType.textBackground()), pose,
                        x + element.width() * width * 0.5D,
                        y + element.height() * height * 0.5D,
                        element.width() * width * 0.5D,
                        element.height() * height * 0.5D, element.color());
                case "line" -> logicalLine(buffers.getBuffer(RenderType.textBackground()), pose, x, y, element.x2() * width,
                        element.y2() * height, Math.max(0.75D, element.size()), element.color());
                case "text" -> {
                    String value = jr == null ? expand(element.text(), display, side, template, values)
                            : element.text();
                    if ((element.text().contains("${next}")
                            || element.text().contains("${status}"))
                            && values.transition() < 1.0F) {
                        x += (1.0F - values.transition()) * width * 0.08D;
                    }
                    double available = element.maxWidth() > 0.0D ? element.maxWidth()
                            : element.align().equals("right") ? element.x()
                            : element.align().equals("center")
                                    ? Math.min(element.x(), 1.0D - element.x()) * 2.0D
                                    : 1.0D - element.x();
                    float maximumPixels = Math.max(1.0F, (float) (available * width));
                    var component = Component.literal(value);
                    if (element.bold()) component.withStyle(ChatFormatting.BOLD);
                    FormattedCharSequence line = component.getVisualOrderText();
                    float textScale = element.vertical() ? element.size()
                            : Math.min(element.size(),
                                    maximumPixels / Math.max(1.0F, font.width(line)));
                    float minimumScale = Math.min(element.size(), 0.34F);
                    if (!element.vertical() && textScale < minimumScale) {
                        int localWidth = Math.max(1,
                                (int) Math.floor(maximumPixels / minimumScale));
                        component = Component.literal(font.plainSubstrByWidth(value, localWidth));
                        if (element.bold()) component.withStyle(ChatFormatting.BOLD);
                        line = component.getVisualOrderText();
                        textScale = minimumScale;
                    }
                    float localX = 0.0F;
                    if (element.align().equals("center")) localX = -font.width(line) * 0.5F;
                    else if (element.align().equals("right")) localX = -font.width(line);
                    poseStack.pushPose();
                    poseStack.translate(x, y, 0.001D);
                    if (element.rotation() != 0.0F) {
                        poseStack.mulPose(Axis.ZP.rotationDegrees(element.rotation()));
                    }
                    poseStack.scale(textScale, textScale, 1.0F);
                    if (element.vertical()) {
                        drawVertical(value, element.align(), element.color(), element.bold(),
                                poseStack, buffers);
                    } else {
                        font.drawInBatch(line, localX, 0, element.color(), false,
                                poseStack.last().pose(), buffers, Font.DisplayMode.POLYGON_OFFSET, 0,
                                LightTexture.FULL_BRIGHT);
                    }
                    poseStack.popPose();
                }
                default -> {
                }
            }
            poseStack.popPose();
        }
        if (lcd) poseStack.popPose();
    }

    private TrafficValues trafficValues(CeilingDisplayBlockEntity display, int side) {
        MovingStructureCompat.CarriageTrainStatus train = MovingStructureCompat
                .carriageTrainStatus(display.getLevel(),
                        TrafficTemplateRepository.resolvedCreateStationName(
                                display.templateId(side), display.turnaround(side)));
        String templateId = display.templateId(side);
        if (train == null) {
            return new TrafficValues(display.line(side), "", display.destination(side),
                    display.nextStop(side), display.eta(side), display.status(side),
                    display.notice(side), 0, 0, java.util.List.of(),
                    -1L, -1L, MovingStructureCompat.ArrivalPhase.NO_ROUTE, null, 1.0F);
        }
        dev.minescreen.TrainServiceProfile profile = ClientTrainProfileState.profile(
                train.trainId());
        String directionalLine = profile.lineNameForDestination(train.terminalStation());
        String defaultLine = !directionalLine.isBlank() ? directionalLine
                : train.trainName().isBlank() ? display.line(side) : train.trainName();
        if (train.stationName().isBlank()
                || train.phase() == MovingStructureCompat.ArrivalPhase.NO_ROUTE) {
            String line = defaultLine;
            String status = Component.translatable(train.schedulePresent()
                    ? "screen.minescreen.ceiling.awaiting_route"
                    : "screen.minescreen.ceiling.no_running_schedule").getString();
            String terminal = terminal(display, side,
                    TrafficTemplateRepository.mappedStationName(templateId,
                            train.terminalStation()));
            return new TrafficValues(line, train.serviceType(), terminal, status,
                    "",
                    status, display.notice(side), train.carriageCount(),
                    train.carriageNumber(),
                    mappedStops(templateId, train.upcomingStops()),
                    train.etaTicks(), train.dwellTicks(),
                    MovingStructureCompat.ArrivalPhase.NO_ROUTE, train,
                    stationTransition(display, side, status));
        }
        String line = defaultLine;
        String eta = formatEta(train);
        String status = switch (train.phase()) {
            case APPROACHING -> Component.translatable(
                    "screen.minescreen.ceiling.prepare_to_alight").getString();
            case ARRIVED -> train.dwellKnown()
                    ? Component.translatable("screen.minescreen.ceiling.dwell_remaining",
                            formatClock(train.dwellTicks(), false)).getString()
                    : Component.translatable(
                            "screen.minescreen.ceiling.arrived_doors").getString();
            case EN_ROUTE -> Component.translatable(
                    "screen.minescreen.ceiling.next_station").getString();
            case WAITING_SIGNAL -> Component.translatable(
                    "screen.minescreen.ceiling.waiting_signal").getString();
            case NO_ROUTE -> display.status(side);
        };
        String terminal = terminal(display, side,
                TrafficTemplateRepository.mappedStationName(templateId,
                        train.terminalStation()));
        String stationName = TrafficTemplateRepository.mappedStationName(templateId,
                train.stationName());
        return new TrafficValues(line, train.serviceType(), terminal, stationName, eta,
                status, display.notice(side), train.carriageCount(),
                train.carriageNumber(),
                mappedStops(templateId, train.upcomingStops()),
                train.etaTicks(), train.dwellTicks(), train.phase(), train,
                stationTransition(display, side, stationName));
    }

    private float stationTransition(CeilingDisplayBlockEntity display, int side,
            String stationName) {
        long now = display.getLevel() == null ? 0L : display.getLevel().getGameTime();
        StationAnimation[] states = stationAnimations.computeIfAbsent(display,
                ignored -> new StationAnimation[] {new StationAnimation(), new StationAnimation()});
        StationAnimation state = states[side == 1 ? 1 : 0];
        String value = stationName == null ? "" : stationName;
        if (!state.station.equals(value)) {
            state.station = value;
            state.changedAt = now;
        }
        return Math.min(1.0F, Math.max(0.0F, (now - state.changedAt) / 12.0F));
    }

    private static java.util.List<String> mappedStops(String templateId,
            java.util.List<String> stops) {
        if (stops == null || stops.isEmpty()) return java.util.List.of();
        return stops.stream().map(stop -> {
            boolean skipped = TextDisplayRenderer.isSkippedStopEntry(stop);
            String mapped = TrafficTemplateRepository.mappedStationName(
                    templateId, TextDisplayRenderer.stripSkippedPrefix(stop));
            return skipped && !mapped.isBlank() ? "~" + mapped : mapped;
        }).toList();
    }

    /** A value entered in the editor is an explicit override; the Create schedule is the fallback. */
    private static String terminal(CeilingDisplayBlockEntity display, int side,
            String automaticTerminal) {
        String manual = display.destination(side) == null ? "" : display.destination(side).trim();
        if (!manual.isBlank() && !manual.equalsIgnoreCase("Destination")) return manual;
        if ("@minescreen:loop".equals(automaticTerminal)) {
            return Component.translatable("screen.minescreen.station.loop").getString();
        }
        return automaticTerminal == null ? "" : automaticTerminal;
    }

    private static String formatEta(MovingStructureCompat.CarriageTrainStatus train) {
        if (train.phase() == MovingStructureCompat.ArrivalPhase.ARRIVED) {
            return train.dwellKnown() ? formatClock(train.dwellTicks(), false)
                    : Component.translatable("screen.minescreen.ceiling.arrived").getString();
        }
        // The countdown is a real 90-second arrival window. Do not clamp a five-minute ETA to
        // 01:30, otherwise the board appears to start counting from the previous station.
        if (!train.etaKnown() || train.etaTicks() > 90L * 20L) return "";
        return formatClock(train.etaTicks(), false);
    }

    private static String formatClock(long ticks, boolean clampArrivalEstimate) {
        long seconds = Math.max(0L, (ticks + 19L) / 20L);
        if (clampArrivalEstimate) seconds = Math.min(90L, seconds);
        return String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 60L,
                seconds % 60L);
    }

    private void renderBuiltin(TrafficValues v, int width, int height, LcdStyle style,
            PoseStack poseStack, MultiBufferSource buffers) {
        String lead = !v.dynamic() ? "" : switch (v.phase()) {
            case ARRIVED -> Component.translatable("screen.minescreen.carriage_info.now_at").getString();
            case APPROACHING -> Component.translatable("screen.minescreen.carriage_info.arriving").getString();
            case WAITING_SIGNAL -> Component.translatable("screen.minescreen.ceiling.waiting_signal").getString();
            case NO_ROUTE -> Component.translatable("screen.minescreen.carriage_info.no_route").getString();
            default -> "";
        };
        String detail = v.notice();
        if (v.phase() == MovingStructureCompat.ArrivalPhase.ARRIVED || !v.dynamic()) {
            detail = LcdBoard.join(v.status(), detail);
        } else if (detail.isBlank() && !v.upcomingStops().isEmpty()) {
            detail = String.join(" · ", v.upcomingStops());
        }
        String car = v.carriageNumber() <= 0 ? "" : Component.translatable(
                "screen.minescreen.carriage_info.car_number", v.carriageNumber()).getString();
        String consist = v.carriageCount() <= 0 ? "" : Component.translatable(
                "screen.minescreen.carriage_info.consist", v.carriageCount()).getString();
        String service = v.serviceType();
        String name = (service + " " + trainIdentifier(v.line(), service)).trim();
        LcdBoard.world(font, poseStack, buffers, width, height, style, style.foreground, 1F,
                new LcdBoard.Data(name, v.destination(), LcdBoard.join(car, consist), v.nextStop(),
                        v.eta(), detail, lead));
    }

    private void renderPassengerTraffic(TrafficValues values, int width, int height, int color,
            int accentColor, PoseStack poseStack, MultiBufferSource buffers) {
        if (values.dynamic() && (values.phase() == MovingStructureCompat.ArrivalPhase.APPROACHING
                || values.phase() == MovingStructureCompat.ArrivalPhase.ARRIVED)) {
            drawTrainHeading(values, width, 5, color, poseStack, buffers);
            float slide = (1.0F - values.transition()) * Math.min(24.0F, width * 0.16F);
            poseStack.pushPose();
            poseStack.translate(slide, 0, 0.02F);
            drawLine((values.phase() == MovingStructureCompat.ArrivalPhase.APPROACHING
                    ? Component.translatable("screen.minescreen.ceiling.arriving_at",
                            values.nextStop())
                    : Component.translatable("screen.minescreen.ceiling.arrived_at",
                            values.nextStop())).getString(), width, 29, accentColor,
                    poseStack, buffers);
            poseStack.popPose();
            String footer = values.phase() == MovingStructureCompat.ArrivalPhase.APPROACHING
                    ? values.eta() + "  " + values.status() : values.status();
            if (!values.notice().isBlank()) footer = footer + "  ·  " + values.notice();
            int footerColor = values.phase() == MovingStructureCompat.ArrivalPhase.ARRIVED
                    && values.dwellTicks() >= 0L
                    ? values.dwellTicks() <= 10L * 20L ? 0xFFFF5C5C : 0xFFFFD43B
                    : color;
            drawLine(footer, width, 58, footerColor, poseStack, buffers);
            return;
        }
        drawTrainHeading(values, width, 8, color, poseStack, buffers);
        String next = values.dynamic()
                ? Component.translatable("screen.minescreen.ceiling.next_station_value",
                        values.nextStop()).getString()
                : values.nextStop();
        float slide = (1.0F - values.transition()) * Math.min(24.0F, width * 0.16F);
        poseStack.pushPose();
        poseStack.translate(slide, 0, 0.02F);
        drawLine(next, width, 35, color, poseStack, buffers);
        poseStack.popPose();
        String footer = values.notice().isBlank()
                ? values.eta().isBlank() ? values.status() : values.eta()
                : values.eta() + "  ·  " + values.notice();
        drawLine(footer, width, 61, color, poseStack, buffers);
    }

    private void renderInfoStrip(TrafficValues values, int width, Level level, PoseStack poseStack,
            MultiBufferSource buffers) {
        VertexConsumer background = buffers.getBuffer(RenderType.textBackground());
        logicalQuad(background, poseStack.last().pose(), 0, 17, width, 19, 0xFF4D8DFF);

        String consist = values.carriageCount() > 0
                ? Component.translatable("screen.minescreen.carriage_info.consist",
                        values.carriageCount()).getString() : "--";
        String carriage = values.carriageNumber() > 0
                ? Component.translatable("screen.minescreen.carriage_info.car_number",
                        values.carriageNumber()).getString() : "";
        String service = values.serviceType();
        String destination = values.destination().isBlank() ? ""
                : Component.translatable("screen.minescreen.carriage_info.to",
                        values.destination()).getString();
        String arrivalClock = values.etaTicks() >= 0L
                && values.etaTicks() < Long.MAX_VALUE / 8L
                ? worldClock(level, values.etaTicks()) : "--:--";
        String clocks = values.phase() == MovingStructureCompat.ArrivalPhase.ARRIVED
                ? worldClock(level, 0L)
                : worldClock(level, 0L) + " → " + arrivalClock;
        int clockWidth = Math.min(width / 3, font.width(clocks));
        int serviceWidth = service.isBlank() ? 0 : Math.min(width / 4, font.width(service) + 6);
        if (!service.isBlank()) {
            drawFitted(service, 4, 4, serviceWidth, serviceColor(service, 0xFFF2F6FF), 0.82F,
                    poseStack, buffers);
        }
        String topLine = String.join("  |  ", java.util.stream.Stream
                .of(carriage, consist, values.line(), destination)
                .filter(value -> value != null && !value.isBlank()).toList());
        int topX = service.isBlank() ? 4 : 4 + serviceWidth;
        drawFitted(topLine, topX, 4, width - topX - clockWidth - 8, 0xFFF2F6FF, 0.82F,
                poseStack, buffers);
        drawFitted(clocks, width - clockWidth - 4, 4, clockWidth, 0xFFFFD166, 0.82F,
                poseStack, buffers);

        String lead = switch (values.phase()) {
            case APPROACHING -> Component.translatable(
                    "screen.minescreen.carriage_info.arriving").getString();
            case ARRIVED -> Component.translatable(
                    "screen.minescreen.carriage_info.now_at").getString();
            case WAITING_SIGNAL -> Component.translatable(
                    "screen.minescreen.ceiling.waiting_signal").getString();
            case EN_ROUTE -> Component.translatable(
                    "screen.minescreen.carriage_info.next").getString();
            case NO_ROUTE -> Component.translatable(
                    "screen.minescreen.carriage_info.no_route").getString();
        };
        drawFitted(lead, 5, 24, Math.min(68, width * 0.28F), 0xFFE7EEF8, 0.78F,
                poseStack, buffers);
        String station = values.nextStop().isBlank() ? values.status() : values.nextStop();
        float stationX = Math.min(72, width * 0.30F)
                + (1.0F - values.transition()) * Math.min(24.0F, width * 0.12F);
        drawFitted(station, stationX, 23,
                width - stationX - 5, 0xFFFF665E, 1.55F,
                poseStack, buffers);

        String footer;
        int footerColor = 0xFFC7D3E2;
        if (values.phase() == MovingStructureCompat.ArrivalPhase.ARRIVED) {
            footer = values.notice().isBlank() ? values.status()
                    : values.status() + "  ·  " + values.notice();
            if (values.dwellTicks() >= 0L) {
                footerColor = values.dwellTicks() <= 10L * 20L
                        ? 0xFFFF5C5C : 0xFFFFD43B;
            }
        } else if (!values.notice().isBlank()) {
            // A manually configured passenger notice is safety/service information and therefore
            // takes priority over the optional stopping-pattern footer instead of disappearing
            // for half of every animation cycle.
            footer = values.notice();
            footerColor = 0xFFFFD166;
        } else if (!values.upcomingStops().isEmpty()) {
            java.util.List<String> stoppingOnly = values.upcomingStops().stream()
                    .filter(s -> !TextDisplayRenderer.isSkippedStopEntry(s))
                    .map(TextDisplayRenderer::stripSkippedPrefix)
                    .filter(s -> !s.isBlank()).toList();
            footer = Component.translatable("screen.minescreen.carriage_info.stops_at",
                    String.join(" · ", stoppingOnly)).getString();
        } else {
            footer = values.eta().isBlank() ? values.status()
                    : values.eta() + "  " + values.status();
        }
        drawFitted(footer, 5, 51, width - 10, footerColor, 0.70F, poseStack, buffers);
    }

    private record TrafficValues(String line, String serviceType, String destination,
            String nextStop, String eta, String status, String notice, int carriageCount,
            int carriageNumber, java.util.List<String> upcomingStops, long etaTicks,
            long dwellTicks,
            MovingStructureCompat.ArrivalPhase phase, MovingStructureCompat.CarriageTrainStatus train, float transition) {
        boolean dynamic() {
            return train != null;
        }
    }

    private static final class StationAnimation {
        private String station = "";
        private long changedAt;
    }

    private static String expand(String text, CeilingDisplayBlockEntity display, int side,
            TrafficTemplateRepository.Template template, TrafficValues values) {
        MovingStructureCompat.CarriageTrainStatus liveTrain =
                MovingStructureCompat.carriageTrainStatus(display.getLevel());
        dev.minescreen.TrainServiceProfile profile = liveTrain == null
                ? dev.minescreen.TrainServiceProfile.EMPTY
                : ClientTrainProfileState.profile(liveTrain.trainId());
        String stoppingPattern = TextDisplayRenderer.melbourneStoppingPatternLabel(profile,
                values.upcomingStops(), values.serviceType(), values.line(), false, false);
        String resolvedLineName = profile.lineNameForDestination(
                liveTrain != null ? liveTrain.terminalStation() : values.destination());
        String expanded = text.replace("${line}", values.line())
                .replace("${line_name}", resolvedLineName.isBlank() ? values.line()
                        : resolvedLineName)
                .replace("${train_model}", profile.trainModel())
                .replace("${stopping_pattern}", stoppingPattern)
                .replace("${destination}", values.destination())
                .replace("${current}", template.metadata().placeholderDefaults().getOrDefault("current", ""))
                .replace("${next}", values.nextStop())
                .replace("${eta}", values.eta())
                .replace("${status}", values.status())
                .replace("${notice}", values.notice())
                .replace("${train_name}", values.line())
                .replace("${service_type}", values.serviceType())
                .replace("${carriage_count}", Integer.toString(values.carriageCount()))
                .replace("${carriage_number}", Integer.toString(values.carriageNumber()))
                .replace("${upcoming_stops}", String.join(" · ",
                        values.upcomingStops().stream()
                                .filter(s -> !TextDisplayRenderer.isSkippedStopEntry(s))
                                .map(TextDisplayRenderer::stripSkippedPrefix)
                                .filter(s -> !s.isBlank()).toList()))
                .replace("${direction}", directionLabel(values))
                .replace("${arrival_time}", expectedArrivalTime(display.getLevel(), values));
        if (expanded.contains("${create_station}") || expanded.contains("${station_binding}")) {
            var match = TrafficTemplateRepository.stationMatch(template.id(), display.getLevel());
            expanded = expanded.replace("${create_station}",
                    match == null ? "" : match.createStationName())
                    .replace("${station_binding}", match == null ? "" : match.logicalStationId());
        }
        if (expanded.contains("${game_time}")) {
            expanded = expanded.replace("${game_time}", gameTime(display.getLevel()));
        }
        if (expanded.contains("${attr.")) {
            for (java.util.Map.Entry<String, String> entry
                    : profile.customAttributes().entrySet()) {
                expanded = expanded.replace("${attr." + entry.getKey() + "}", entry.getValue());
            }
            expanded = expanded.replaceAll("\\$\\{attr\\.[^}]+\\}", "");
        }
        return TrafficTemplateRepository.completePlaceholders(template, expanded);
    }

    private static String gameTime(Level level) {
        return worldClock(level, 0L);
    }

    private static String expectedArrivalTime(Level level, TrafficValues values) {
        if (values.phase() == MovingStructureCompat.ArrivalPhase.ARRIVED) {
            return "";
        }
        return values.etaTicks() >= 0L && values.etaTicks() < Long.MAX_VALUE / 8L
                ? worldClock(level, values.etaTicks()) : "--:--";
    }

    private static String directionLabel(TrafficValues values) {
        String loop = Component.translatable("screen.minescreen.station.loop").getString();
        String target = values.destination() == null ? "" : values.destination().trim();
        if (target.isBlank() || target.equalsIgnoreCase("@minescreen:loop")
                || target.equalsIgnoreCase(loop)) {
            target = values.nextStop() == null ? "" : values.nextStop().trim();
        }
        return target.isBlank() ? ""
                : Component.translatable("screen.minescreen.traffic.direction_value", target)
                        .getString();
    }

    private static String worldClock(Level level, long offsetTicks) {
        if (level == null) return "--:--";
        long shiftedTicks = Math.floorMod(level.getDayTime() + Math.max(0L, offsetTicks)
                + 6_000L, 24_000L);
        int totalMinutes = (int) (shiftedTicks * 1_440L / 24_000L);
        int hours = totalMinutes / 60;
        int minutes = totalMinutes % 60;
        return twoDigits(hours) + ":" + twoDigits(minutes);
    }

    private static String twoDigits(int value) {
        return value < 10 ? "0" + value : Integer.toString(value);
    }

    private static int serviceColor(String serviceType, int fallback) {
        String value = serviceType == null ? "" : serviceType.toLowerCase(java.util.Locale.ROOT);
        if (value.contains("特快") || value.contains("特急")
                || value.contains("limited express")) return 0xFFFF5C5C;
        if (value.contains("快速") || value.contains("急行") || value.contains("rapid")
                || value.contains("express")) return 0xFFFFD43B;
        if (value.contains("普通") || value.contains("各停") || value.contains("local")) {
            return 0xFF55D66B;
        }
        return fallback;
    }

    private void drawTrainHeading(TrafficValues values, int width, float y, int fallbackColor,
            PoseStack poseStack, MultiBufferSource buffers) {
        String service = values.serviceType();
        if (service.isBlank()) {
            drawLine(values.line(), width, y, fallbackColor, poseStack, buffers);
            return;
        }
        String identifier = trainIdentifier(values.line(), service);
        String consist = values.carriageCount() > 0
                ? Component.translatable("screen.minescreen.carriage_info.consist",
                        values.carriageCount()).getString() : "";
        String carriage = values.carriageNumber() > 0
                ? Component.translatable("screen.minescreen.carriage_info.car_number",
                        values.carriageNumber()).getString() : "";
        String destination = values.destination().isBlank() ? ""
                : Component.translatable("screen.minescreen.carriage_info.to",
                        values.destination()).getString();
        String complete = String.join("  ·  ", java.util.stream.Stream
                .of(identifier.isBlank() ? service : service + "  " + identifier,
                        carriage, consist, destination)
                .filter(value -> value != null && !value.isBlank()).toList());
        String clipped = font.plainSubstrByWidth(complete, Math.max(1, width - 8));
        int serviceLength = Math.min(service.length(), clipped.length());
        String shownService = clipped.substring(0, serviceLength);
        String shownIdentifier = clipped.substring(serviceLength);
        float totalWidth = font.width(clipped);
        float x = (width - totalWidth) * 0.5F;
        font.drawInBatch(Component.literal(shownService).getVisualOrderText(), x, y,
                serviceColor(service, fallbackColor), false, poseStack.last().pose(), buffers,
                Font.DisplayMode.POLYGON_OFFSET, 0, LightTexture.FULL_BRIGHT);
        if (!shownIdentifier.isEmpty()) {
            font.drawInBatch(Component.literal(shownIdentifier).getVisualOrderText(),
                    x + font.width(shownService), y, fallbackColor, false,
                    poseStack.last().pose(), buffers, Font.DisplayMode.POLYGON_OFFSET, 0,
                    LightTexture.FULL_BRIGHT);
        }
    }

    private static String trainIdentifier(String trainName, String serviceType) {
        String name = trainName == null ? "" : trainName.trim();
        String service = serviceType == null ? "" : serviceType.trim();
        if (!service.isBlank() && name.length() >= service.length()
                && name.regionMatches(true, 0, service, 0, service.length())) {
            return name.substring(service.length()).trim();
        }
        return name;
    }

    private static void logicalLine(VertexConsumer consumer, Matrix4f pose, double x1, double y1,
            double x2, double y2, double width, int color) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double length = Math.hypot(dx, dy);
        if (length < 1.0E-5D) return;
        double px = -dy / length * width * 0.5D;
        double py = dx / length * width * 0.5D;
        logicalVertex(consumer, pose, x2 + px, y2 + py, color);
        logicalVertex(consumer, pose, x2 - px, y2 - py, color);
        logicalVertex(consumer, pose, x1 - px, y1 - py, color);
        logicalVertex(consumer, pose, x1 + px, y1 + py, color);
    }

    private static void logicalQuad(VertexConsumer consumer, Matrix4f pose, double x1, double y1,
            double x2, double y2, int color) {
        logicalVertex(consumer, pose, x1, y2, color);
        logicalVertex(consumer, pose, x2, y2, color);
        logicalVertex(consumer, pose, x2, y1, color);
        logicalVertex(consumer, pose, x1, y1, color);
    }

    private static void logicalEllipse(VertexConsumer consumer, Matrix4f pose, double centerX,
            double centerY, double radiusX, double radiusY, int color) {
        if (radiusX <= 0.0D || radiusY <= 0.0D) return;
        int segments = 24;
        for (int index = 0; index < segments; index++) {
            double angle1 = Math.PI * 2.0D * index / segments;
            double angle2 = Math.PI * 2.0D * (index + 1) / segments;
            logicalVertex(consumer, pose, centerX, centerY, color);
            logicalVertex(consumer, pose, centerX + Math.cos(angle2) * radiusX,
                    centerY + Math.sin(angle2) * radiusY, color);
            logicalVertex(consumer, pose, centerX + Math.cos(angle1) * radiusX,
                    centerY + Math.sin(angle1) * radiusY, color);
            logicalVertex(consumer, pose, centerX, centerY, color);
        }
    }

    private static void logicalVertex(VertexConsumer consumer, Matrix4f pose, double x, double y,
            int color) {
        consumer.addVertex(pose, (float) x, (float) y, 0.001F).setColor(color)
                .setLight(LightTexture.FULL_BRIGHT);
    }

    private void drawLine(String text, int width, float y, int color, PoseStack poseStack,
            MultiBufferSource buffers) {
        String clipped = font.plainSubstrByWidth(text == null ? "" : text, width - 8);
        FormattedCharSequence line = Component.literal(clipped).getVisualOrderText();
        float x = (width - font.width(line)) * 0.5F;
        font.drawInBatch(line, x, y, color, false, poseStack.last().pose(), buffers,
                Font.DisplayMode.POLYGON_OFFSET, 0, LightTexture.FULL_BRIGHT);
    }

    private void drawFitted(String text, float x, float y, float maximumWidth, int color,
            float scale, PoseStack poseStack, MultiBufferSource buffers) {
        if (text == null || text.isBlank() || maximumWidth <= 1.0F || scale <= 0.0F) return;
        scale = Math.min(scale, Math.max(0.65F, maximumWidth / Math.max(1, font.width(text))));
        int limit = (int) (maximumWidth / scale);
        String clipped = font.width(text) <= limit ? text
                : limit < font.width("…") ? "" : font.plainSubstrByWidth(text, limit - font.width("…")) + "…";
        poseStack.pushPose();
        poseStack.translate(x, y, 0.02F);
        poseStack.scale(scale, scale, 1.0F);
        font.drawInBatch(Component.literal(clipped).getVisualOrderText(), 0, 0, color, false,
                poseStack.last().pose(), buffers, Font.DisplayMode.POLYGON_OFFSET, 0,
                LightTexture.FULL_BRIGHT);
        poseStack.popPose();
    }

    private void drawVertical(String value, String align, int color, boolean bold,
            PoseStack poseStack, MultiBufferSource buffers) {
        int[] codePoints = value.codePoints().limit(32).toArray();
        for (int index = 0; index < codePoints.length; index++) {
            var component = Component.literal(new String(Character.toChars(codePoints[index])));
            if (bold) component.withStyle(ChatFormatting.BOLD);
            FormattedCharSequence glyph = component.getVisualOrderText();
            float x = align.equals("center") ? -font.width(glyph) * 0.5F
                    : align.equals("right") ? -font.width(glyph) : 0.0F;
            font.drawInBatch(glyph, x, index * font.lineHeight, color, false,
                    poseStack.last().pose(), buffers, Font.DisplayMode.POLYGON_OFFSET, 0,
                    LightTexture.FULL_BRIGHT);
        }
    }

    private static Vec3 facePoint(Vec3 bottom, Vec3 ridge, Vec3 horizontal, int length,
            float u, float v, Vec3 outward) {
        return bottom.add(horizontal.normalize().scale(u * length))
                .add(ridge.subtract(bottom).scale(1.0F - v))
                .add(outward.normalize().scale(0.005D));
    }

    private static Vec3 doorFacePoint(Vec3 bottom, Vec3 top, Vec3 horizontal, int length,
            float u, float v, Vec3 outward) {
        return bottom.add(horizontal.normalize().scale(u * length))
                .add(top.subtract(bottom).scale(v))
                .add(outward.normalize().scale(0.005D));
    }

    private static Matrix4f basis(Vec3 origin, Vec3 x, Vec3 y, Vec3 z, double sx, double sy) {
        return new Matrix4f().zero()
                .m00((float) (x.x * sx)).m01((float) (x.y * sx)).m02((float) (x.z * sx))
                .m10((float) (y.x * sy)).m11((float) (y.y * sy)).m12((float) (y.z * sy))
                .m20((float) (z.x * sx)).m21((float) (z.y * sx)).m22((float) (z.z * sx))
                .m30((float) origin.x).m31((float) origin.y).m32((float) origin.z).m33(1);
    }

    private static void renderBezelFrame(PoseStack poseStack, MultiBufferSource buffers,
            Vec3 bottomStart, Vec3 topStart, Vec3 horizontalUnit, double length,
            Vec3 outwardUnit, double barWidth, double barDepth) {
        Vec3 hUnit = horizontalUnit.normalize();
        Vec3 vVec = topStart.subtract(bottomStart);
        double vLen = vVec.length();
        if (vLen <= barWidth * 2.0D || length <= barWidth * 2.0D) return;
        Vec3 vUnit = vVec.normalize();
        Vec3 zVec = outwardUnit.normalize().scale(barDepth);
        // Bottom & top full-width bezel bars
        renderOrientedBox(poseStack, buffers, bottomStart, hUnit.scale(length),
                vUnit.scale(barWidth), zVec);
        renderOrientedBox(poseStack, buffers, topStart.subtract(vUnit.scale(barWidth)),
                hUnit.scale(length), vUnit.scale(barWidth), zVec);
        // Outer left & right bezel bars (trimmed between top & bottom to avoid corner overlap)
        double sideHeight = vLen - barWidth * 2.0D;
        Vec3 sideBase = bottomStart.add(vUnit.scale(barWidth));
        renderOrientedBox(poseStack, buffers, sideBase, hUnit.scale(barWidth),
                vUnit.scale(sideHeight), zVec);
        renderOrientedBox(poseStack, buffers, sideBase.add(hUnit.scale(length - barWidth)),
                hUnit.scale(barWidth), vUnit.scale(sideHeight), zVec);
    }

    private static void renderOrientedBox(PoseStack poseStack, MultiBufferSource buffers,
            Vec3 origin, Vec3 xVec, Vec3 yVec, Vec3 zVec) {
        VertexConsumer consumer = buffers.getBuffer(RenderType.textBackground());
        Matrix4f pose = poseStack.last().pose();
        Vec3 p000 = origin;
        Vec3 p100 = origin.add(xVec);
        Vec3 p010 = origin.add(yVec);
        Vec3 p110 = p100.add(yVec);
        Vec3 p001 = p000.add(zVec);
        Vec3 p101 = p100.add(zVec);
        Vec3 p011 = p010.add(zVec);
        Vec3 p111 = p110.add(zVec);
        doubleSidedQuad(consumer, pose, p001, p101, p111, p011, HOUSING_LIGHT);
        doubleSidedQuad(consumer, pose, p000, p010, p110, p100, HOUSING_DARK);
        doubleSidedQuad(consumer, pose, p010, p011, p111, p110, HOUSING_LIGHT);
        doubleSidedQuad(consumer, pose, p000, p100, p101, p001, HOUSING_DARK);
        doubleSidedQuad(consumer, pose, p000, p001, p011, p010, HOUSING_MAIN);
        doubleSidedQuad(consumer, pose, p100, p110, p111, p101, HOUSING_MAIN);
    }

    private static void doubleSidedTriangle(VertexConsumer consumer, Matrix4f pose,
            Vec3 a, Vec3 b, Vec3 c, int color) {
        solidQuad(consumer, pose, a, b, c, c, color);
        solidQuad(consumer, pose, c, b, a, a, color);
    }

    private static void doubleSidedQuad(VertexConsumer consumer, Matrix4f pose,
            Vec3 a, Vec3 b, Vec3 c, Vec3 d, int color) {
        solidQuad(consumer, pose, a, b, c, d, color);
        solidQuad(consumer, pose, d, c, b, a, color);
    }

    private static void solidQuad(VertexConsumer consumer, Matrix4f pose, Vec3 a, Vec3 b, Vec3 c,
            Vec3 d, int color) {
        for (Vec3 point : new Vec3[]{a, b, c, d}) {
            consumer.addVertex(pose, (float) point.x, (float) point.y, (float) point.z)
                    .setColor(color).setLight(LightTexture.FULL_BRIGHT);
        }
    }

    private static void texturedQuad(VertexConsumer consumer, Matrix4f pose, Vec3 bottomLeft,
            Vec3 bottomRight, Vec3 topRight, Vec3 topLeft, float u0, float u1, float vTop,
            float vBottom) {
        textureVertex(consumer, pose, bottomLeft, u0, vBottom);
        textureVertex(consumer, pose, bottomRight, u1, vBottom);
        textureVertex(consumer, pose, topRight, u1, vTop);
        textureVertex(consumer, pose, topLeft, u0, vTop);
    }

    private static void textureVertex(VertexConsumer consumer, Matrix4f pose, Vec3 point,
            float u, float v) {
        consumer.addVertex(pose, (float) point.x, (float) point.y, (float) point.z)
                .setColor(255, 255, 255, 255).setUv(u, v);
    }

    @Override
    public AABB getRenderBoundingBox(CeilingDisplayBlockEntity display) {
        CeilingDisplayGroup group = display.getLevel() == null ? null
                : CeilingDisplayGroupResolver.resolve(display.getLevel(), display.getBlockPos());
        if (group != null) return group.bounds().inflate(0.1D);
        DoorLcdGroup doorGroup = display.getLevel() == null ? null
                : DoorLcdGroupResolver.resolve(display.getLevel(), display.getBlockPos());
        return doorGroup == null ? BlockEntityRenderer.super.getRenderBoundingBox(display)
                : doorGroup.bounds().inflate(0.1D);
    }
}
