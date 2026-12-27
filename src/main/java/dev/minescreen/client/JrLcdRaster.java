package dev.minescreen.client;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;

import dev.minescreen.client.traffic.TrafficTemplateRepository.SceneElement;

/** Paint the E235 and wide platform scenes before projecting them onto a block surface. */
final class JrLcdRaster {
    static final int WIDTH = 1280;
    static final int HEIGHT = 720;
    static final int TICKER_HEIGHT = 76, TICKER_PADDING = 7;
    private static final Font SANS = new Font(Font.SANS_SERIF, Font.PLAIN, 1);
    private static final Font JAPANESE = japaneseFont();

    private JrLcdRaster() {}

    private static Font japaneseFont() {
        for (String family : List.of("Noto Sans CJK JP", "Yu Gothic", "Hiragino Sans", "Meiryo")) {
            Font font = new Font(family, Font.PLAIN, 1);
            if (!font.getFamily().equals(Font.DIALOG) && font.canDisplay('駅')) return font;
        }
        return SANS;
    }

    /** Null requests the Minecraft glyph fallback, e.g. on a machine without CJK fonts. */
    static BufferedImage paint(List<SceneElement> scene, Map<String, String> bindings, int background) {
        return paint(scene, bindings, background, false);
    }

    static BufferedImage paint(List<SceneElement> scene, Map<String, String> bindings, int background,
            boolean platform) {
        int height = platform ? JrPlatformBoard.HEIGHT : HEIGHT;
        boolean ticker = platform && !scene.isEmpty() && scene.getLast().align().equals("marquee");
        // Store a single off-screen text strip; the renderer moves the UV window without re-rasterizing.
        int width = ticker ? Math.max(WIDTH, tickerSpan(scene.getLast())) : WIDTH;
        BufferedImage image = new BufferedImage(width, height + (ticker ? TICKER_HEIGHT : 0), BufferedImage.TYPE_INT_BGR);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(background));
            g.fillRect(0, 0, image.getWidth(), image.getHeight());
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            for (SceneElement e : scene) {
                double x = e.x() * WIDTH, y = e.y() * height;
                g.setColor(new Color(e.color(), true));
                switch (e.type()) {
                    case "rect" -> g.fill(new Rectangle2D.Double(x, y, e.width() * WIDTH, e.height() * height));
                    case "ellipse" -> g.fill(new Ellipse2D.Double(x, y, e.width() * WIDTH, e.height() * height));
                    case "line" -> {
                        g.setStroke(new BasicStroke(e.size() * 4, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
                        g.draw(new Line2D.Double(x, y, e.x2() * WIDTH, e.y2() * height));
                    }
                    case "text" -> {
                        String value = bindings.getOrDefault(e.text(), e.text());
                        if (ticker && e == scene.getLast()) {
                            if (!text(g, e, value, 3, height + TICKER_PADDING, tickerSpan(e) - 90)) return null;
                        } else if (!value.isBlank() && !text(g, e, value, x, y,
                                e.maxWidth() > 0 ? e.maxWidth() * WIDTH : WIDTH)) return null;
                    }
                }
            }
        } finally {
            g.dispose();
        }
        return image;
    }

    static int tickerSpan(SceneElement ticker) {
        // Loop within the visible window for short messages rather than scrolling empty texture padding.
        int pixels = ticker.text().codePoints().map(c -> c >= 0x3000 ? 59 : 36).sum();
        return Math.clamp(pixels + 90, (int) Math.round(ticker.maxWidth() * WIDTH), 4096);
    }

    private static boolean text(Graphics2D g, SceneElement e, String value, double x, double y, double limit) {
        Font base = value.chars().anyMatch(c -> c >= 0x3000) ? JAPANESE : SANS;
        if (base.canDisplayUpTo(value) >= 0) base = SANS;
        if (base.canDisplayUpTo(value) >= 0) return false;
        float size = e.size() * 36;
        Font font = base.deriveFont(e.bold() ? Font.BOLD : Font.PLAIN, size);
        AffineTransform original = g.getTransform();
        g.translate(x, y);
        g.rotate(Math.toRadians(e.rotation()));
        if (e.vertical()) {
            int row = 0;
            for (int offset = 0; offset < value.length();) {
                int end = value.offsetByCodePoints(offset, 1);
                double top = row++ * size * 1.12;
                if (value.charAt(offset) == 'ー') {
                    // Horizontal font glyphs do not acquire vertical Japanese forms automatically.
                    g.fill(new Rectangle2D.Double(-size * 0.055, top + size * 0.1, size * 0.11, size * 0.84));
                } else draw(g, font, value.substring(offset, end), limit, e.align(), 0, top);
                offset = end;
            }
        } else if (size > 100 && e.align().equals("center") && limit >= 3 * size
                && value.length() == 2 && value.chars().allMatch(c -> c >= '一' && c <= '龯')) {
            // A short two-kanji heading uses the same wide tracking as the browser preview.
            draw(g, font, value.substring(0, 1), limit, "center", -size * 0.96, 0);
            draw(g, font, value.substring(1), limit, "center", size * 0.96, 0);
        } else {
            draw(g, font, value, limit, e.align(), 0, 0);
        }
        g.setTransform(original);
        return true;
    }

    private static void draw(Graphics2D g, Font font, String value, double limit, String align,
            double x, double y) {
        if (value.isBlank()) return;
        TextLayout layout = new TextLayout(value, font, g.getFontRenderContext());
        Rectangle2D ink = layout.getBounds();
        double anchor = switch (align) {
            case "center" -> ink.getCenterX();
            case "right" -> ink.getMaxX();
            default -> ink.getMinX();
        };
        AffineTransform original = g.getTransform();
        g.translate(x, y + font.getSize2D() * 0.52);
        g.scale(Math.min(1, limit / Math.max(1, ink.getWidth())), 1);
        layout.draw(g, (float) -anchor, (float) -ink.getCenterY());
        g.setTransform(original);
    }
}
