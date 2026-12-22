package io.github.bulixengine.common.host;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.EngineContext;
import io.github.bulixengine.core.dom.element.ElementDefinition;
import io.github.bulixengine.core.kernel.gpu.RecordingGpuDevice;
import io.github.bulixengine.core.paint.gpu.GpuRenderBackend;
import io.github.bulixengine.core.text.model.FontResolver;
import io.github.bulixengine.extension.HostDrawing;
import io.github.bulixengine.extension.IntrinsicSize;
import io.github.bulixengine.extension.SurfaceImage;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * 拡張の描き手の画素の GPU の資源（M6f-5C）: 描き手が毎回新しい画像を返しても、大きさが同じ間は要素の画素の器 1 つへ書き直し、GPU は同じ
 * テクスチャへ上げ直す（更新のたびにテクスチャを作らない）。大きさが変われば器を作り直すが、数は画像のテクスチャの表の上限で抑えられ、
 * 描画器を閉じれば全て返す。GL の無い記録の装置（{@link RecordingGpuDevice}）で数える。
 */
class ExtensionRenderersGpuTest {

    @Test
    void repeatedUpdatesReuseOneTextureAndCloseReleasesEverything() throws Exception {
        AtomicInteger frame = new AtomicInteger();
        ExtensionRenderers renderers = new ExtensionRenderers(io.github.bulixengine.core.dom.node.UserErrors.LOG);
        var painter = renderers.painter("test", a -> IntrinsicSize.of(Float.parseFloat(a.getOrDefault("data-w", "40")), 20), slot -> {
            int[] px = new int[slot.pixelWidth() * slot.pixelHeight()];
            Arrays.fill(px, 0xFF000000 | (frame.get() * 40 & 0xFF) << 16);
            return HostDrawing.pixels(SurfaceImage.of(slot.pixelWidth(), slot.pixelHeight(), px)); // 毎回新しい画像（最悪の描き手）
        });
        EngineContext ctx = new EngineContext();
        ctx.updateHost(h -> h.withVocabulary(h.vocabulary().withElement("x-live", ElementDefinition.host("x-live", painter))));
        RecordingGpuDevice rec = new RecordingGpuDevice();
        EngineContext.callWith(ctx, () -> {
            try (StandaloneHost view = new StandaloneHost("<body style='margin:0'><x-live id='l' data-w='40'></x-live></body>", 100, 60, FontResolver.FALLBACK)) {
                GpuRenderBackend backend = new GpuRenderBackend(() -> rec, 100, 60, 1f);
                try {
                    view.frame(0L, backend, true);
                    int baseline = rec.liveTextures();
                    assertTrue(baseline > 0, "描いた（テクスチャがある）");
                    rec.clearLog();
                    for (int i = 1; i <= 20; i++) {
                        frame.set(i);
                        view.frame(16L * i, backend, true);
                    }
                    assertEquals(baseline, rec.liveTextures(), "同じ大きさの更新はテクスチャを増やさない");
                    assertEquals(0, rec.count(RecordingGpuDevice.Command.CreateTexture.class), "作らずに上げ直す");
                    assertTrue(rec.count(RecordingGpuDevice.Command.Upload.class) >= 20, "版ごとに上げ直す");

                    for (int i = 0; i < 100; i++) { // 大きさが変わり続けても、テクスチャの数は表の上限で止まる
                        int w = 41 + i;
                        view.document().getElementById("l").setAttribute("data-w", Integer.toString(w));
                        view.frame(1000L + 16L * i, backend, true);
                    }
                    assertTrue(rec.liveTextures() <= baseline + 64, "画像のテクスチャは表の上限まで: " + rec.liveTextures());
                } finally {
                    backend.close();
                }
                assertEquals(0, rec.liveTextures(), "描画器を閉じれば全て返す");
            }
            return null;
        });
    }

    /**
     * ホストのテクスチャの同期（M6f-7B）: 描き手がフェンスつきで返したフレームでは、テクスチャを貼る描画の命令より前に GPU の側で待ち、
     * 同期を返さないフレームでは待たない（ホストは描き終えたら同期を消してよい）。
     */
    @Test
    void aHostTextureFenceIsWaitedOnBeforeTheDrawThatSamplesItAndOnlyInItsFrame() throws Exception {
        AtomicInteger frame = new AtomicInteger();
        ExtensionRenderers renderers = new ExtensionRenderers(io.github.bulixengine.core.dom.node.UserErrors.LOG);
        var painter = renderers.painter("test", a -> IntrinsicSize.of(40, 20),
                slot -> HostDrawing.texture(77, 40, 20, frame.get() == 1 ? 1001L : 0L));
        EngineContext ctx = new EngineContext();
        ctx.updateHost(h -> h.withVocabulary(h.vocabulary().withElement("x-tex", ElementDefinition.host("x-tex", painter))));
        RecordingGpuDevice rec = new RecordingGpuDevice();
        java.util.List<long[]> waits = new java.util.ArrayList<>(); // {同期, 待った時点までの描画の命令の数}
        io.github.bulixengine.platform.gpu.GpuSurface surface = new io.github.bulixengine.platform.gpu.GpuSurface() {
            @Override public io.github.bulixengine.platform.gpu.GpuDevice device() { return rec; }
            @Override public void waitForHost(long fence) { waits.add(new long[]{fence, draws(rec)}); }
        };
        EngineContext.callWith(ctx, () -> {
            try (StandaloneHost view = new StandaloneHost("<body style='margin:0'><x-tex></x-tex></body>", 100, 60, FontResolver.FALLBACK);
                 GpuRenderBackend backend = new GpuRenderBackend(surface, 100, 60, 1f)) {
                frame.set(1);
                view.frame(0L, backend, true);
                assertEquals(1, waits.size(), "同期つきのフレームで 1 度待つ");
                assertEquals(1001L, waits.getFirst()[0]);
                assertTrue(draws(rec) > waits.getFirst()[1], "待った後にテクスチャを貼る描画の命令を出す");
                frame.set(2);
                view.frame(16L, backend, true);
                assertEquals(1, waits.size(), "同期を返さないフレームでは待たない（前の同期は消えていてよい）");
            }
            return null;
        });
    }

    private static long draws(RecordingGpuDevice rec) {
        return rec.count(RecordingGpuDevice.Command.Draw.class) + rec.count(RecordingGpuDevice.Command.DrawIndexed.class);
    }
}
