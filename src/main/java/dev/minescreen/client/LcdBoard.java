package dev.minescreen.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.minescreen.client.traffic.LcdStyle;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;

/** One layout for the live editor and the block renderers. All coordinates use an 84-unit height. */
final class LcdBoard {
    static String stationName(String value, boolean hide) {
        if (!hide || value == null) return value == null ? "" : value;
        int idx = value.lastIndexOf('_');
        if (idx > 0) {
            String prefix = value.substring(0, idx).trim();
            if (!prefix.isEmpty()) return prefix;
        }
        return value;
    }

    record Data(String line, String destination, String from, String next, String eta,
            String notice, String lead, String transfers) {
        Data(String line, String destination, String from, String next, String eta, String notice, String lead) {
            this(line, destination, from, next, eta, notice, lead, "");
        }

        Data withSuffixHidden(boolean hide) {
            return hide ? new Data(line, stationName(destination, true), stationName(from, true),
                    stationName(next, true), eta, notice, lead, transfers) : this;
        }

        String station() {
            return next.isBlank() ? destination.isBlank() ? from : destination : next;
        }

        String direction() {
            if (destination.isBlank() || destination.equals(station())) return from;
            return from.isBlank() ? destination : from + "  →  " + destination;
        }
    }

    private final Font font;
    private final PoseStack pose;
    private final MultiBufferSource buffers;
    private final GuiGraphics gui;
    private final int w;
    private final int fg;
    private final int ink;
    private final int accent;
    private final float textScale;

    private LcdBoard(Font font, PoseStack pose, MultiBufferSource buffers, GuiGraphics gui,
            int w, LcdStyle style, int fg, float textScale) {
        this.font = font;
        this.pose = pose;
        this.buffers = buffers;
        this.gui = gui;
        this.w = w;
        this.fg = fg;
        this.ink = style == LcdStyle.LINE ? 0xFFFFFFFF : 0xFF101820;
        this.accent = style.accent;
        this.textScale = textScale;
    }

    static void world(Font font, PoseStack pose, MultiBufferSource buffers, int width, int height,
            LcdStyle style, int foreground, float textScale, Data data) {
        paint(font, pose, buffers, null, width, height, style, foreground, textScale, data);
    }

    static void preview(Font font, GuiGraphics gui, int x, int y, int width, int height,
            LcdStyle style, int foreground, int background, float textScale, Data data) {
        gui.fill(x, y, x + width, y + height, background);
        gui.pose().pushPose();
        gui.pose().translate(x, y, 0);
        paint(font, gui.pose(), null, gui, width, height, style, foreground, textScale, data);
        gui.pose().popPose();
    }

    private static void paint(Font font, PoseStack pose, MultiBufferSource buffers, GuiGraphics gui,
            int width, int height, LcdStyle style, int fg, float textScale, Data data) {
        int units = Math.max(84, Math.round(84F * width / height));
        pose.pushPose();
        pose.scale((float) width / units, height / 84F, 1);
        new LcdBoard(font, pose, buffers, gui, units, style, fg, textScale).layout(style, data);
        pose.popPose();
    }

    private void layout(LcdStyle style, Data d) {
        int badge = Math.clamp(w / 4, 27, 88);
        int edge = Math.clamp(w / 30, 4, 12);
        String station = d.station();
        if (station.isBlank() && d.line().isBlank() && d.notice().isBlank()) {
            center(Component.translatable("screen.minescreen.lcd.empty").getString(),
                    edge, w - edge, 42, 13, fg);
            return;
        }
        String direction = d.direction();
        String lead = d.lead().isBlank()
                ? Component.translatable(d.next().isBlank() ? "screen.minescreen.lcd.destination"
                        : "screen.minescreen.lcd.next").getString() : d.lead();
        String notice = d.notice();
        String eta = d.eta();
        int time = eta.isBlank() ? 0 : Math.clamp(w / 4, 32, 100);
        switch (style) {
            case TRANSIT -> {
                rect(0, 0, badge, 18, accent);
                rect(badge, 17, w, 18, accent);
                center(d.line(), 2, badge - 2, 9, 11, ink);
                text(direction, badge + edge, w - edge, 9, 10, fg);
                text(lead, edge, w - edge, 29, 9, accent);
                text(station, edge, w - edge, 48, 22, fg);
                rect(0, 63, w, 64, accent);
                text(notice, edge, w - time - edge, 74, 10, fg);
                center(eta, w - time, w - 2, 74, 13, accent);
            }
            case EXPRESS -> {
                int end = w - time;
                if (time > 0) rect(end, 0, w, 63, accent);
                text(d.line(), edge, end - 3, 10, 12, accent);
                text(lead, edge, end - 3, 26, 9, fg);
                text(station, edge, end - 3, 46, 23, fg);
                center(eta, end + 2, w - 2, 32, 18, ink);
                rect(0, 63, end, 65, accent);
                text(join(direction, notice), edge, w - edge, 75, 10, fg);
            }
            case LINE -> {
                rect(0, 0, badge, 17, accent);
                center(d.line(), 2, badge - 2, 9, 10, ink);
                text(lead, badge + 4, w - time - 2, 9, 9, accent);
                center(eta, w - time, w - 2, 9, 11, accent);
                center(station, edge, w - edge, 31, 20, fg);
                int mid = w / 2;
                rect(edge, 48, mid - 5, 51, accent);
                rect(mid + 5, 48, w - edge, 51, accent);
                rect(mid - 5, 44, mid + 5, 55, accent);
                rect(edge - 2, 46, edge + 2, 48, fg);
                rect(w - edge - 2, 46, w - edge + 2, 48, fg);
                text(d.from(), edge, mid - 2, 62, 9, fg);
                right(d.destination(), mid + 2, w - edge, 62, 9, fg);
                center(notice, edge, w - edge, 76, 9, accent);
            }
            case METRO -> {
                rect(0, 0, 4, 84, accent);
                text(d.line(), 10, w - time - 3, 10, 11, fg);
                center(eta, w - time, w - 2, 10, 11, accent);
                int x = Math.min(43, w / 5);
                for (int i = 0; i < 5; i++) {
                    rect(8 + i * 2, 31 + i * 2, 10 + i * 2, 35 + i * 2, accent);
                    rect(8 + i * 2, 51 - i * 2, 10 + i * 2, 55 - i * 2, accent);
                }
                text(lead, x + 6, w - edge, 26, 9, accent);
                text(station, x + 6, w - edge, 47, 25, fg);
                text(join(direction, notice), 10, w - edge, 73, 10, fg);
            }
            case NIGHT -> {
                text(d.line(), edge, w - time - 3, 11, 12, accent);
                center(eta, w - time, w - 2, 11, 14, fg);
                rect(edge, 20, w - edge, 21, accent);
                text(lead, edge, w - edge, 30, 9, fg);
                center(station, edge, w - edge, 48, 20, accent);
                for (int x = edge; x < w - edge; x += 6) rect(x, 62, x + 2, 63, accent);
                center(join(direction, notice), edge, w - edge, 74, 10, fg);
            }
            case AIRPORT -> {
                rect(0, 0, w, 18, accent);
                text(d.line(), edge, w - time - 3, 9, 11, ink);
                center(eta, w - time, w - 2, 9, 11, ink);
                center(lead, edge, w - edge, 29, 9, accent);
                center(station, edge, w - edge, 49, 23, fg);
                center(join(direction, notice), edge, w - edge, 74, 10, accent);
            }
        }
    }

    static String join(String a, String b) {
        if (a.isBlank()) return b;
        return b.isBlank() ? a : a + "  ·  " + b;
    }

    private void rect(int x1, int y1, int x2, int y2, int color) {
        if (gui != null) {
            gui.fill(x1, y1, x2, y2, color);
            return;
        }
        VertexConsumer vertices = buffers.getBuffer(RenderType.textBackground());
        vertex(vertices, x1, y2, color);
        vertex(vertices, x2, y2, color);
        vertex(vertices, x2, y1, color);
        vertex(vertices, x1, y1, color);
    }

    private void vertex(VertexConsumer vertices, int x, int y, int color) {
        vertices.addVertex(pose.last().pose(), x, y, 0.001F).setColor(color)
                .setLight(LightTexture.FULL_BRIGHT);
    }

    private void text(String text, int left, int right, int y, int size, int color) {
        label(text, left, right, y, size, color, 0);
    }

    private void center(String text, int left, int right, int y, int size, int color) {
        label(text, left, right, y, size, color, 0.5F);
    }

    private void right(String text, int left, int right, int y, int size, int color) {
        label(text, left, right, y, size, color, 1);
    }

    private void label(String text, int left, int right, int y, int size, int color, float align) {
        if (text.isBlank() || right <= left) return;
        int width = right - left;
        // On a wide board, small CJK glyphs lose entire strokes at normal viewing distance.
        // Spend the spare line height on secondary labels before shrinking to fit long names.
        int target = w >= 280 && size <= 11 ? 12 : size;
        float desired = target * Math.clamp(textScale, 0.5F, 1.12F) / font.lineHeight;
        float scale = Math.max(Math.min(desired, 0.78F),
                Math.min(desired, (float) width / Math.max(1, font.width(text))));
        String value = text;
        if (font.width(value) * scale > width) {
            int limit = (int) (width / scale);
            if (limit < font.width("…")) return;
            value = font.plainSubstrByWidth(value, limit - font.width("…")) + "…";
        }
        pose.pushPose();
        pose.translate(left + (width - font.width(value) * scale) * align,
                y - scale * font.lineHeight * 0.5F, gui == null ? 0.025F : 1F);
        pose.scale(scale, scale, 1);
        if (gui != null) {
            gui.drawString(font, value, 0, 0, color, false);
        } else {
            font.drawInBatch(Component.literal(value).getVisualOrderText(), 0, 0, color, false,
                    pose.last().pose(), buffers, Font.DisplayMode.POLYGON_OFFSET, 0,
                    LightTexture.FULL_BRIGHT);
        }
        pose.popPose();
    }
}
