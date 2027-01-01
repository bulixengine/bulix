package io.github.bulixengine.core.l4_paint.gpu_renderer;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.spi.gpu.GpuTexture;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-405F: 描く範囲を全て覆う画像を貼るだけの命令にし、不透明な画像に隠れる図形を描かないこと（画素が同じことは GL と Vulkan の
 * {@code ImageCoverCheck}）。ここでは GPU の命令の列と、書き換わる画像の不透明かを、装置なしで見る。
 */
class ImageCoverTest {
    private static final int W = 200, H = 120;
    private static final String COVER = "position:absolute;left:0;top:0;width:200px;height:120px";

    private static final class Bench implements AutoCloseable {
        final RecordingGpuDevice device = new RecordingGpuDevice();
        final Pixmap image = new Pixmap(16, 16);
        final GpuRenderBackend gpu = new GpuRenderBackend(() -> device, W, H, 1f);
        final StandaloneHost host;
        double now = 1000;

        Bench(String html) {
            host = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
            Arrays.fill(image.pixels(), 0xFF336699);
            gpu.resources().images(new ImageProvider() {
                @Override public Image load(String src, int w, int h) { return null; }
                @Override public Image load(PaintItem item, int w, int h) { return new Image(image, 16, 16); }
            });
        }

        /** 1 フレーム描き、{@code {貼るだけの命令, 描かない図形}} の増えた数。 */
        List<Long> frame() {
            long copies = gpu.copyCount(), hidden = gpu.hiddenShapeCount();
            device.clearLog();
            gpu.invalidate();
            host.frame(now += 16, gpu, true);
            return List.of(gpu.copyCount() - copies, gpu.hiddenShapeCount() - hidden);
        }

        List<String> bound() {
            return device.commands().stream().filter(RecordingGpuDevice.Command.Bind.class::isInstance).map(c -> ((RecordingGpuDevice.Command.Bind) c).shaderId()).toList();
        }

        List<Integer> drawn() {
            return device.commands().stream().filter(RecordingGpuDevice.Command.Draw.class::isInstance).map(c -> ((RecordingGpuDevice.Command.Draw) c).instanceCount()).toList();
        }

        @Override
        public void close() {
            try (gpu; host) { }
        }
    }

    private static String page(String before, String after) {
        return "<body style='margin:0;height:120px;background:#234'>" + before + "<img src='dyn:a' style='" + COVER + "'>" + after;
    }

    /** 下にいくつ図形があっても、覆う画像の 1 命令だけで描く。上に載る図形は、その後にいつもの命令で描く。 */
    @Test
    void theCostUnderAnOpaqueImageDoesNotDependOnThePage() {
        for (int n : new int[]{1, 400}) {
            try (Bench b = new Bench(page("<i style='float:left;width:6px;height:6px;background:#f80'></i>".repeat(n), ""))) {
                assertEquals(List.of(1L, n + 1L), b.frame());
                assertEquals(List.of("copy"), b.bound());
                assertEquals(List.of(1), b.drawn());
            }
        }
        try (Bench b = new Bench(page("<p style='margin:0'>under</p>", "<div style='position:absolute;left:5px;top:5px;width:9px;height:9px;background:#fff'></div>"))) {
            b.frame();
            assertEquals(List.of("copy", "rects"), b.bound());
            assertEquals(List.of(1, 1), b.drawn());
        }
    }

    /** 透ける所のある画像は、下の図形を残し、混ぜて貼る。書き換わる画像は、送り直すたびに見直す。 */
    @Test
    void anImageThatBecomesTranslucentStopsHidingThePage() {
        try (Bench b = new Bench(page("<div style='width:9px;height:9px;background:#f80'></div>", ""))) {
            for (int round = 0; round < 2; round++) {
                assertEquals(List.of(1L, 2L), b.frame(), "不透明");
                b.image.pixels()[37] = 0x80102030;
                b.image.markChanged();
                assertEquals(List.of(1L, 0L), b.frame(), "1 画素だけ透ける");
                assertEquals(List.of("rects", "copy"), b.bound());
                assertEquals(List.of(2, 1), b.drawn());
                b.image.pixels()[37] = 0xFF102030;
                b.image.markChanged();
            }
        }
    }

    /** 同じ画像を、書き換える前と後に貼る: 前の画素を貼る図形は、送り直す前に描く。 */
    @Test
    void aShapeThatPastesTheOldPixelsIsDrawnBeforeTheUpload() {
        try (Bench b = new Bench("<body style='margin:0;height:120px;background:#234'>")) {
            b.frame();
            GpuTexture t = b.device.createTexture(TextureDesc.rgba8Linear(16, 16, false)), other = b.device.createTexture(TextureDesc.rgba8Linear(16, 16, false));
            RectStream s = b.gpu.rects;
            assertFalse(s.uses(t));
            image(s, t, 50);
            assertTrue(s.uses(t));
            assertFalse(s.uses(other));
            s.skipPending();
            assertFalse(s.uses(t));
            assertTrue(cover(s, t), "全面を覆う");
            assertTrue(s.uses(t));
            assertFalse(s.uses(other));
            s.skipPending();
            assertFalse(s.uses(t));
        }
    }

    private static void image(RectStream s, GpuTexture t, float size) {
        s.pushImage(t, Matrix2D.IDENTITY, 0, 0, size, size, 0, 0, 16 / size, 16 / size, 0, 0, size, size, new float[4], new float[4], 16, 16, 1, 0, 0, Tiling.NONE, null, 1f);
    }

    private static boolean cover(RectStream s, GpuTexture t) {
        return s.pushCover(t, true, null, W, H, Matrix2D.IDENTITY, -1, -1, W + 1, H + 1, 0, 0, 16f / W, 16f / H, 0, 0, W, H, new float[4], new float[4], 16, 16, 1, 1, 1, Tiling.NONE, null, 1f);
    }

    /** 1 回に吐く図形の中で、2 枚目の覆う画像: 不透明なら 1 枚目ごと隠し、透けるならいつもの図形で重ねる。 */
    @Test
    void aSecondCoveringImageIsDrawnInOrder() {
        String two = page("", "<img src='dyn:a' style='" + COVER + "'>");
        try (Bench b = new Bench(two)) {
            assertEquals(List.of(1L, 2L), b.frame());
            assertEquals(List.of("copy"), b.bound());
            b.image.pixels()[0] = 0;
            b.image.markChanged();
            assertEquals(List.of(1L, 0L), b.frame());
            assertEquals(List.of("rects", "copy", "rects"), b.bound());
            assertEquals(List.of(1, 1, 1), b.drawn());
        }
    }
}
