package dev.minescreen.client;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dev.minescreen.client.traffic.TrafficTemplateRepository.SceneElement;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class JrLcdRasterTest {
    @Test
    void allLayersStayOrderedWithinOneLogicalPixel() {
        for (int count : new int[]{1, 66, 67, 165, 256}) {
            float previous = 0;
            for (int i = 0; i < count; i++) {
                float depth = SceneElement.depth(i, count);
                assertTrue(depth > previous + 0.001F && depth < 1);
                previous = depth;
            }
        }
    }

    @Test
    void lateBadgeAndDirectionStripCoverTheHeader() {
        var scene = new ArrayList<SceneElement>();
        for (int i = 0; i < 240; i++) scene.add(rect(0, 0, 1, 0.3, 0xFF161B23));
        scene.add(rect(0.23, 0, 0.05, 0.3, 0xFF91D538));
        scene.add(rect(0.3, 0.1, 0.09, 0.17, 0xFF91D538));
        scene.add(rect(0.31, 0.11, 0.07, 0.15, 0xFFFFFFFF));
        BufferedImage image = JrLcdRaster.paint(scene, Map.of(), 0xFFF5F7FC);
        assertNotNull(image);
        assertEquals(0xFF91D538, image.getRGB(324, 90));
        assertEquals(0xFF91D538, image.getRGB(389, 112));
        assertEquals(0xFFFFFFFF, image.getRGB(428, 112));
        assertEquals(0xFF161B23, image.getRGB(620, 112));
    }

    @Test
    void leftAlignedPlatformStationCannotCoverTheLineBadge() {
        var station = new SceneElement("text", 208.0 / 1280, 56.0 / 720, 0, 0, 0, 0, 620.0 / 1280,
                0xFFFFFFFF, 105F / 36, 0, "大崎", "left", false, true);
        BufferedImage image = JrLcdRaster.paint(List.of(station), Map.of(), 0xFF162039);
        org.junit.jupiter.api.Assumptions.assumeTrue(image != null, "No CJK font on this machine");
        int ink = 0;
        for (int y = 0; y < 196; y++) {
            for (int x = 0; x < 828; x++) {
                if (image.getRGB(x, y) == 0xFF162039) continue;
                assertTrue(x >= 206, "Station text overlaps the badge");
                ink++;
            }
        }
        assertTrue(ink > 500);
    }

    @Test
    void longBoundStationFitsWithoutDrawingOverBadgeOrClock() {
        var title = new SceneElement("text", 0.69, 0.09, 0, 0, 0, 0, 0.56,
                0xFFFFFFFF, 3.45F, 0, "${next}", "center", false, true);
        BufferedImage image = JrLcdRaster.paint(List.of(title),
                Map.of("${next}", "Takanawa Gateway"), 0xFF000000);
        assertNotNull(image);
        int left = image.getWidth(), right = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (image.getRGB(x, y) == 0xFF000000) continue;
                left = Math.min(left, x);
                right = Math.max(right, x);
                assertTrue(y >= 50 && y < 216);
            }
        }
        assertTrue(left >= 522 && right <= 1245 && right - left > 600);
    }

    private static SceneElement rect(double x, double y, double width, double height, int color) {
        return new SceneElement("rect", x, y, 0, 0, width, height, 0, color,
                1, 0, "", "left", false, false);
    }
}
