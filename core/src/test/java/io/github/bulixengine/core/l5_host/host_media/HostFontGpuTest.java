package io.github.bulixengine.core.l5_host.host_media;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.OverrideImages;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.extension.HostDrawing;
import io.github.bulixengine.extension.HostFont;
import io.github.bulixengine.extension.HostTextRun;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * 字形をホストが描く書体の GPU の経路（BX-365F）と、拡張の画像の使い回し。GL の無い記録の装置（{@link RecordingGpuDevice}）で数える。
 */
class HostFontGpuTest {

    /** 1 字 5 px の書体。描くときはホストのテクスチャ（{@code fence} つき）。 */
    private static final class TextureFont implements HostFont {
        final List<HostTextRun> runs = new ArrayList<>();
        volatile long fence = 0L;

        @Override public float unitsPerEm() { return 10f; }
        @Override public float ascent() { return 8f; }
        @Override public float descent() { return 2f; }
        @Override public float advance(String text, boolean bold) { return 5f * text.length(); }

        @Override
        public HostDrawing draw(HostTextRun run) {
            runs.add(run);
            return HostDrawing.texture(91, run.pixelWidth() * 2, run.pixelHeight() * 2, fence, true);
        }
    }

    private static FontResolver fonts(HostFont font) {
        SystemFonts none = new SystemFonts(List.of(), Locale.ROOT);
        return HostFonts.over(none, List.of(name -> name.equals("tex") ? font : null), io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors.LOG);
    }

    private static long draws(RecordingGpuDevice rec) {
        return rec.count(RecordingGpuDevice.Command.Draw.class) + rec.count(RecordingGpuDevice.Command.DrawIndexed.class);
    }

    /**
     * 書体が返したテクスチャを文字の片へ貼り、同期つきのフレームでは貼る描画の命令の前に GPU の側で待つ（同期の無いフレームでは待たない）。
     * 片の画素の大きさはデバイスの拡大を掛けたもの。
     */
    @Test
    void aHostFontTextureIsWaitedOnAndSampledForTheRun() {
        TextureFont font = new TextureFont();
        RecordingGpuDevice rec = new RecordingGpuDevice();
        List<long[]> waits = new ArrayList<>();
        io.github.bulixengine.platform.gpu.GpuSurface surface = new io.github.bulixengine.platform.gpu.GpuSurface() {
            @Override public io.github.bulixengine.platform.gpu.GpuDevice device() { return rec; }
            @Override public void waitForHost(long fence) { waits.add(new long[]{fence, draws(rec)}); }
        };
        FontResolver fonts = fonts(font);
        try (StandaloneHost view = new StandaloneHost("<body style='margin:0'><span style='font:20px tex'>abc</span></body>", 100, 40, 2f, fonts,
                new LogicLoop(LogicLoop.CALLER));
             GpuRenderBackend backend = new GpuRenderBackend(surface, 100, 40, 2f)) {
            backend.fonts(fonts);
            font.fence = 4242L;
            view.frame(0L, backend, true);
            assertFalse(font.runs.isEmpty(), "書体に描かせた");
            HostTextRun run = font.runs.getLast();
            assertEquals("abc", run.text());
            assertEquals(30f, run.width(), 0.01f, "3 字 × 5 px × (20 / 10)");
            assertEquals(60, run.pixelWidth(), "片の幅 × 倍率 2");
            assertEquals(1, waits.size(), "同期つきのフレームで 1 度待つ");
            assertEquals(4242L, waits.getFirst()[0]);
            assertTrue(draws(rec) > waits.getFirst()[1], "待った後にテクスチャを貼る");
            font.fence = 0L;
            view.frame(16L, backend, true);
            assertEquals(1, waits.size(), "同期の無いフレームでは待たない");
        }
    }

    /** CPU の描画器はホストのテクスチャを貼れないので何も描かない（例外にしない）。輪郭の書体で描き直さない。 */
    @Test
    void theCpuBackendDrawsNothingForATextureRun() {
        TextureFont font = new TextureFont();
        FontResolver fonts = fonts(font);
        try (StandaloneHost view = new StandaloneHost("<body style='margin:0;background:#fff'><span style='font:20px tex;color:#000'>abc</span></body>", 100, 40, 1f, fonts,
                new LogicLoop(LogicLoop.CALLER));
             var cpu = new io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend(100, 40, 1f)) {
            cpu.fonts(fonts);
            view.frame(0L, cpu, true);
            assertFalse(font.runs.isEmpty());
            var p = cpu.pixmap();
            for (int y = 0; y < 40; y++) for (int x = 0; x < 100; x++) assertEquals(0xFFFFFFFF, p.getStraight(x, y), "白のまま @" + x + "," + y);
        }
    }

    /**
     * 拡張の画像の口（{@code ImageSource}）が同じ画素の配列を返す間は、変換した画素を使い回し、GPU へ上げ直さない（描くたびに変換して
     * 上げ直していた。BX-365F。MOD の品物の画像を描くたびに呼ぶ）。
     */
    @Test
    void anExtensionImageReturnedAgainIsNotConvertedOrUploadedAgain() {
        int[] px = new int[16 * 16];
        java.util.Arrays.fill(px, 0xFF3060C0);
        AtomicInteger asked = new AtomicInteger();
        OverrideImages images = new OverrideImages(ImageProvider.standard(), src -> {
            asked.incrementAndGet();
            return src.startsWith("item:") ? new OverrideImages.Raw(16, 16, px, 16, 16) : null;
        });
        RecordingGpuDevice rec = new RecordingGpuDevice();
        try (StandaloneHost view = new StandaloneHost("<body style='margin:0'><img id='i' src='item:x' style='width:32px;height:32px'></body>", 100, 40,
                FontResolver.FALLBACK);
             GpuRenderBackend backend = new GpuRenderBackend(() -> rec, 100, 40, 1f)) {
            backend.resources().images(images);
            view.frame(0L, backend, true);
            long uploads = rec.count(RecordingGpuDevice.Command.Upload.class);
            assertTrue(uploads > 0, "1 度は上げる");
            for (int i = 1; i <= 10; i++) {
                view.root().getNodeById("i").setAttribute("style", "width:" + (32 + i) + "px;height:32px"); // 描き直させる
                view.frame(16L * i, backend, true);
            }
            assertTrue(asked.get() > 10, "描くたびに口へ聞く");
            assertEquals(uploads, rec.count(RecordingGpuDevice.Command.Upload.class), "同じ配列なら上げ直さない");
        }
    }
}
