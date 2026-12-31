package io.github.bulixengine.core.l5_host.view_surface.extension_install;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.engine_context.EngineContext;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementDefinition;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.extension.HostDrawing;
import io.github.bulixengine.extension.IntrinsicSize;
import io.github.bulixengine.extension.SurfaceImage;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * 拡張の描き手の画素の GPU の資源（BX-363C）: 描き手が毎回新しい画像を返しても、大きさが同じ間は要素の画素の器 1 つへ書き直し、GPU は同じ
 * テクスチャへ上げ直す（更新のたびにテクスチャを作らない）。大きさが変われば器を作り直すが、数は画像のテクスチャの表の上限で抑えられ、
 * 描画器を閉じれば全て返す。GL の無い記録の装置（{@link RecordingGpuDevice}）で数える。
 */
class ExtensionRenderersGpuTest {

    @Test
    void repeatedUpdatesReuseOneTextureAndCloseReleasesEverything() throws Exception {
        AtomicInteger frame = new AtomicInteger();
        ExtensionRenderers renderers = new ExtensionRenderers(io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors.LOG);
        var painter = renderers.painter("test", a -> IntrinsicSize.of(Float.parseFloat(a.getOrDefault("data-w", "40")), 20), slot -> {
            int[] px = new int[slot.pixelWidth() * slot.pixelHeight()];
            Arrays.fill(px, 0xFF000000 | (frame.get() * 40 & 0xFF) << 16);
            return HostDrawing.pixels(SurfaceImage.of(slot.pixelWidth(), slot.pixelHeight(), px)); // 毎回新しい画像（最悪の描き手）
        });
        EngineContext ctx = new EngineContext();
        ctx.updateHost(h -> h.document(d -> d.withVocabulary(h.document().vocabulary().withElement("x-live", ElementDefinition.host("x-live", painter)))));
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

                    int most = 0;
                    for (int i = 0; i < 400; i++) { // 大きさが変わり続けても、使わなくなったテクスチャは溜まり続けない
                        view.document().getElementById("l").setAttribute("data-w", Integer.toString(41 + i));
                        view.frame(1000L + 16L * i, backend, true);
                        most = Math.max(most, rec.liveTextures());
                    }
                    assertTrue(most <= baseline + 125, "120 フレーム描いていない物は放す（BX-396 で枚数の上限を、描いていない時間とバイトの上限へ替えた）: " + most);
                    for (int i = 0; i < 125; i++) view.frame(10_000L + 16L * i, backend, true);
                    assertTrue(rec.liveTextures() <= baseline + 1, "変わらなくなれば今の 1 枚だけ: " + rec.liveTextures());
                } finally {
                    backend.close();
                }
                assertEquals(0, rec.liveTextures(), "描画器を閉じれば全て返す");
            }
            return null;
        });
    }

    /**
     * ホストのテクスチャの同期（BX-365B）: 描き手がフェンスつきで返したフレームでは、テクスチャを貼る描画の命令より前に GPU の側で待ち、
     * 同期を返さないフレームでは待たない（ホストは描き終えたら同期を消してよい）。
     */
    @Test
    void aHostTextureFenceIsWaitedOnBeforeTheDrawThatSamplesItAndOnlyInItsFrame() throws Exception {
        AtomicInteger frame = new AtomicInteger();
        ExtensionRenderers renderers = new ExtensionRenderers(io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors.LOG);
        var painter = renderers.painter("test", a -> IntrinsicSize.of(40, 20),
                slot -> HostDrawing.texture(77, 40, 20, frame.get() == 1 ? 1001L : 0L));
        EngineContext ctx = new EngineContext();
        ctx.updateHost(h -> h.document(d -> d.withVocabulary(h.document().vocabulary().withElement("x-tex", ElementDefinition.host("x-tex", painter)))));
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

    /** 計画書 §1.2 の 31: Vulkan の持ち手は 64 ビットの番地で、{@code int} の範囲を超えても描く（以前は黙って断った）。 */
    @Test
    void aHostTextureHandleWiderThanAnIntIsDrawn() throws Exception {
        long[] handle = {0x0000_7F3A_1234_5678L};
        ExtensionRenderers renderers = new ExtensionRenderers(io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors.LOG);
        var painter = renderers.painter("test", a -> IntrinsicSize.of(40, 20), slot -> HostDrawing.texture(handle[0], 40, 20));
        EngineContext ctx = new EngineContext();
        ctx.updateHost(h -> h.document(d -> d.withVocabulary(h.document().vocabulary().withElement("x-tex", ElementDefinition.host("x-tex", painter)))));
        RecordingGpuDevice rec = new RecordingGpuDevice();
        EngineContext.callWith(ctx, () -> {
            try (StandaloneHost view = new StandaloneHost("<body style='margin:0'><x-tex></x-tex></body>", 100, 60, FontResolver.FALLBACK);
                 GpuRenderBackend backend = new GpuRenderBackend(() -> rec, 100, 60, 1f)) {
                view.frame(0L, backend, true);
                long before = draws(rec);
                view.frame(16L, backend, true);
                long with = draws(rec) - before;
                handle[0] = 0L; // 持ち手が無い
                before = draws(rec);
                view.frame(32L, backend, true);
                assertTrue(with > draws(rec) - before, "テクスチャを貼る描画の命令を出す: " + with);
            }
            return null;
        });
    }

    private static long draws(RecordingGpuDevice rec) {
        return rec.count(RecordingGpuDevice.Command.Draw.class) + rec.count(RecordingGpuDevice.Command.DrawIndexed.class);
    }
}
