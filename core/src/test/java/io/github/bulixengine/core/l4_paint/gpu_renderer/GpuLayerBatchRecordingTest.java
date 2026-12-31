package io.github.bulixengine.core.l4_paint.gpu_renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice.Command;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * BX-322 ⑦（GL の無い環境で、描画器が RHI へ出した命令を見る）: 重ならない兄弟の不透明度の層は 1 枚にまとめて描き、親へは 1 つのパスで
 * 重ねるので、パスの数は兄弟の数に依らない（以前は層ごとに消す・描く・重ねるパスを替え、数に比例した）。重なる兄弟は 1 枚に混ぜず、層を
 * 分ける。画素が 1 枚ずつ重ねたときと同じことは GL の {@code GpuLayerBatchTest} が見る。
 */
class GpuLayerBatchRecordingTest {
    private static final int W = 640, H = 400;

    /** {@code n} 枚の不透明度のカード（部品 2 つ。層になる）。{@code step} が幅より狭いと隣と重なる。 */
    private static String cards(int n, int step) {
        StringBuilder b = new StringBuilder("<body style='margin:0;background:#eef'><style>"
                + ".c{position:absolute;width:24px;height:16px;background:#36c;opacity:.8}"
                + ".c i{display:block;margin:3px;width:8px;height:5px;background:#fff}</style>");
        for (int i = 0; i < n; i++) {
            b.append("<div class=c style='left:").append(4 + (i % 20) * step).append("px;top:").append(4 + (i / 20) * 24).append("px'><i></i></div>");
        }
        return b.append("</body>").toString();
    }

    private record Counts(long passes, long draws) {}

    private static Counts fresh(String html) {
        RecordingGpuDevice rec = new RecordingGpuDevice();
        try (GpuRenderBackend backend = new GpuRenderBackend(() -> rec, W, H, 1f).retainLayers(false);
             StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            view.frame(1000L, backend, true);
            rec.clearLog();
            backend.invalidate();
            view.frame(1016L, backend, true);
            return new Counts(rec.count(Command.BeginPass.class), rec.count(Command.Draw.class));
        }
    }

    @Test
    void disjointSiblingLayersTakeTheSamePassesWhateverTheirNumber() {
        Counts few = fresh(cards(8, 30)), many = fresh(cards(60, 30));
        assertEquals(few.passes(), many.passes(), "離れた兄弟の層のパスの数が兄弟の数で変わった: 8 枚 " + few.passes() + "、60 枚 " + many.passes());
        assertTrue(many.draws() >= few.draws() + 52, "層ごとに 1 つ重ねる四角形を描く: 8 枚 " + few.draws() + "、60 枚 " + many.draws());
    }

    @Test
    void overlappingSiblingLayersAreKeptApart() {
        Counts apart = fresh(cards(12, 30)), overlapping = fresh(cards(12, 12));
        assertTrue(overlapping.passes() >= apart.passes() + 11,
                "重なる兄弟を 1 枚に混ぜた（層を分けるとパスが増える）: 離れた " + apart.passes() + "、重なる " + overlapping.passes());
    }
}
