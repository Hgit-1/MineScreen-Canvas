package dev.minescreen.client;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import dev.minescreen.MineScreen;
import dev.minescreen.client.traffic.TrafficTemplateRepository.Template;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/** Render-thread cache shared by stationary, carriage, door and ceiling panels. */
@EventBusSubscriber(modid = MineScreen.MOD_ID, value = Dist.CLIENT)
public final class JrLcdRenderer {
    private static final int MAX_PAGES = 12;
    private static final List<Page> PAGES = new ArrayList<>();
    private static long frame;
    private static boolean fontErrorLogged;

    private JrLcdRenderer() {}

    static boolean supports(Template template) {
        return template != null && (template.layout().equals("builtin_jr_east")
                || template.layout().equals(JrPlatformBoard.LAYOUT)
                || template.metadata().jrLcd() && !template.scene().isEmpty());
    }

    private record Insets(float x, float y) {}

    private static Insets insets(Template template, int width, int height, PoseStack stack) {
        var pose = stack.last().pose();
        // Logical pixel density can differ between axes on a door or sloped ceiling.
        double ratio = width * Math.sqrt(pose.m00() * pose.m00() + pose.m01() * pose.m01() + pose.m02() * pose.m02())
                / (height * Math.sqrt(pose.m10() * pose.m10() + pose.m11() * pose.m11() + pose.m12() * pose.m12()));
        boolean platform = template.layout().equals(JrPlatformBoard.LAYOUT);
        boolean onboard = template.layout().equals("builtin_jr_east");
        double aspect = (double) JrLcdRaster.WIDTH / JrLcdRaster.HEIGHT;
        double widest = onboard ? aspect : platform ? 4.6 : 2.4;
        double narrowest = onboard ? aspect : platform ? 3.25 : 1.1;
        return new Insets((float) (width * 0.5 * Math.max(0, 1 - widest / ratio)),
                (float) (height * 0.5 * Math.max(0, 1 - ratio / narrowest)));
    }

    // A cache miss with all textures in use must not change the panel's aspect ratio.
    static int scaleFallback(Template template, int width, int height, PoseStack stack) {
        var margin = insets(template, width, height, stack);
        int canvasHeight = template.layout().equals(JrPlatformBoard.LAYOUT) ? 80 : 180;
        stack.translate(margin.x(), margin.y(), 0);
        stack.scale((width - 2 * margin.x()) / 320F, (height - 2 * margin.y()) / canvasHeight, 1);
        return canvasHeight;
    }

    static boolean draw(Template template, UnaryOperator<String> expand, int width, int height,
            PoseStack stack, MultiBufferSource buffers) {
        Map<String, String> bindings = new HashMap<>();
        // Built-in scenes contain final literal station names, not template expressions.
        if (template.metadata().jrLcd()) for (var element : template.scene()) {
            if (element.type().equals("text") && element.text().contains("${")) {
                bindings.computeIfAbsent(element.text(), token -> {
                    String value = expand.apply(token);
                    return value.length() > 256 ? value.substring(0, 256) : value;
                });
            }
        }
        DynamicTexture texture = texture(template, bindings);
        if (texture == null) return false;
        var pose = stack.last().pose();
        boolean platform = template.layout().equals(JrPlatformBoard.LAYOUT);
        var margin = insets(template, width, height, stack);
        float x = margin.x(), y = margin.y();
        var quad = buffers.getBuffer(ScreenRenderType.screen(texture.getId()));
        var pixels = texture.getPixels();
        float u = platform ? (float) JrPlatformBoard.WIDTH / pixels.getWidth() : 1;
        float v = platform ? (float) JrPlatformBoard.HEIGHT / pixels.getHeight() : 1;
        quad.addVertex(pose, x, height - y, 0).setColor(-1).setUv(0, v);
        quad.addVertex(pose, width - x, height - y, 0).setColor(-1).setUv(u, v);
        quad.addVertex(pose, width - x, y, 0).setColor(-1).setUv(u, 0);
        quad.addVertex(pose, x, y, 0).setColor(-1).setUv(0, 0);
        if (v < 1) {
            var ticker = template.scene().getLast();
            int span = JrLcdRaster.tickerSpan(ticker);
            var level = Minecraft.getInstance().level;
            int offset = level == null ? 0 : Math.floorMod(level.getGameTime() * 5, span);
            float sx = (width - 2 * x) / JrPlatformBoard.WIDTH;
            float sy = (height - 2 * y) / JrPlatformBoard.HEIGHT;
            float top = y + (float) ticker.y() * (height - 2 * y) - JrLcdRaster.TICKER_PADDING * sy;
            float bottom = top + JrLcdRaster.TICKER_HEIGHT * sy;
            float left = x + (float) ticker.x() * (width - 2 * x);
            int window = (int) Math.round(ticker.maxWidth() * JrPlatformBoard.WIDTH);
            while (window > 0) {
                int length = Math.min(window, span - offset);
                float right = left + length * sx;
                float u0 = (float) offset / pixels.getWidth(), u1 = (float) (offset + length) / pixels.getWidth();
                quad.addVertex(pose, left, bottom, 0).setColor(-1).setUv(u0, 1);
                quad.addVertex(pose, right, bottom, 0).setColor(-1).setUv(u1, 1);
                quad.addVertex(pose, right, top, 0).setColor(-1).setUv(u1, v);
                quad.addVertex(pose, left, top, 0).setColor(-1).setUv(u0, v);
                left = right;
                window -= length;
                offset = 0;
            }
        }
        return true;
    }

    private static DynamicTexture texture(Template template, Map<String, String> bindings) {
        Page oldest = null;
        for (Page page : PAGES) {
            // Template identity changes on reimport even if its id has stayed the same.
            if (page.template == template && page.bindings.equals(bindings)) {
                page.used = frame;
                return page.texture;
            }
            if (oldest == null || page.used < oldest.used) oldest = page;
        }
        if (PAGES.size() >= MAX_PAGES) {
            // Never delete a texture referenced by unflushed vertices in this frame.
            if (oldest.used == frame) return null;
            PAGES.remove(oldest);
            oldest.close();
        }
        DynamicTexture texture = upload(template, bindings);
        PAGES.add(new Page(template, bindings, texture));
        return texture;
    }

    private static DynamicTexture upload(Template template, Map<String, String> bindings) {
        BufferedImage image;
        try {
            image = JrLcdRaster.paint(template.scene(), bindings, template.backgroundColor(),
                    template.layout().equals(JrPlatformBoard.LAYOUT));
        } catch (java.awt.AWTError | LinkageError | RuntimeException error) {
            if (!fontErrorLogged) {
                LogUtils.getLogger().warn("LCD raster unavailable; using Minecraft fonts", error);
                fontErrorLogged = true;
            }
            return null;
        }
        if (image == null) return null;
        int[] bgr = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        NativeImage pixels = new NativeImage(image.getWidth(), image.getHeight(), false);
        for (int y = 0, i = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                pixels.setPixelRGBA(x, y, 0xFF000000 | bgr[i++]);
            }
        }
        DynamicTexture texture = new DynamicTexture(pixels);
        texture.setFilter(true, false);
        return texture;
    }

    @SubscribeEvent
    public static void endFrame(RenderFrameEvent.Post event) {
        frame++;
        if (PAGES.isEmpty()) return;
        boolean disconnected = Minecraft.getInstance().level == null;
        PAGES.removeIf(page -> {
            if (!disconnected && frame - page.used <= 300) return false;
            page.close();
            return true;
        });
    }

    private static final class Page {
        final Template template;
        final Map<String, String> bindings;
        final DynamicTexture texture;
        long used = frame;

        Page(Template template, Map<String, String> bindings, DynamicTexture texture) {
            this.template = template;
            this.bindings = bindings;
            this.texture = texture;
        }

        void close() {
            if (texture != null) {
                ScreenRenderType.release(texture.getId());
                texture.close();
            }
        }
    }
}
