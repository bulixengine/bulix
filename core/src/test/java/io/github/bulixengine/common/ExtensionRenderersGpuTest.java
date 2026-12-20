package io.github.bulixengine.common;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.EngineContext;
import io.github.bulixengine.core.dom.element.ElementDefinition;
import io.github.bulixengine.core.kernel.gpu.rhi.RecordingGpuDevice;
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
        ExtensionRenderers renderers = new ExtensionRenderers();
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
}
