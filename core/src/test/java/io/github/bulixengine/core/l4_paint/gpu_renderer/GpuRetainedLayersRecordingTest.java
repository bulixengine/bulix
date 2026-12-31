package io.github.bulixengine.core.l4_paint.gpu_renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice.Command;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-296 の番人（計画書 §3.5d。GL の無い環境で、描画器が RHI へ出した命令を見る）: GPU の描画器が層割りの層をテクスチャで保ち、保つ層の変形
 * だけが動くフレームでは層の中身を記録も描きもせず（層の大きさの描く先へのパスが無い・矩形の木へ積むのは層を写す 1 つと、層の前と今の範囲に
 * 掛かる根の項目だけ）、主の描画先への 1 つのパスだけを出すこと。保つ層を切った描画器は同じフレームで中身を描き直す（比べる基準）。持つ
 * テクスチャのバイトは上限の中。画素の一致は GL の {@code GpuRetainedLayersTest}。
 */
class GpuRetainedLayersRecordingTest {
    private static final int W = 480, H = 320;

    /** 重い中身（影と勾配の付いた字の行の多い箱）が回るだけの場面: 保つ値打ちのある層が 1 つ、ほかは止まっている。 */
    static final String SPIN = "<style>body{margin:0;background:#eef;font:12px sans-serif}"
            + "@keyframes spin{to{transform:rotate(360deg)}}"
            + "#card{position:absolute;left:60px;top:40px;width:220px;height:200px;background:#fff;border-radius:14px;padding:8px;"
            + "box-shadow:0 4px 18px rgba(0,0,0,.3);animation:spin 3s linear infinite}"
            + "#card p{margin:2px 0;border-radius:6px;background:linear-gradient(90deg,#fde,#def);box-shadow:0 1px 3px #0004}"
            + ".still{position:absolute;left:320px;top:40px;width:140px;height:240px;background:#cde;color:#123}</style>"
            + "<div id=card>" + "<p>retained layer text line that is long enough</p>".repeat(14) + "</div>"
            + "<div class=still>static column of text that never moves at all</div>";

    /** フレームごとの数え: パスの数・層の大きさ（主と違う大きさ）の描く先へのパスの数・矩形の木へ積んだ図形の数・段と層を重ねた回数。 */
    private record Frame(int passes, int layerPasses, long shapes, long composites) { }

    private static List<Frame> frames(String html, boolean retain, int n) {
        return frames(html, retain, n, (v, i) -> { });
    }

    /** 同じ。各フレームの前に {@code before}（ビューとフレームの番号）を呼ぶ。 */
    private static List<Frame> frames(String html, boolean retain, int n, java.util.function.BiConsumer<StandaloneHost, Integer> before) {
        RecordingGpuDevice rec = new RecordingGpuDevice();
        List<Frame> out = new ArrayList<>();
        try (GpuRenderBackend backend = new GpuRenderBackend(() -> rec, W, H, 1f).retainLayers(retain);
             StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000L;
            for (int i = 0; i < n; i++) {
                before.accept(view, i);
                rec.clearLog();
                long composed = backend.retainedComposites(), shapes = backend.rectTreeShapes();
                view.frame(t += 16, backend, true);
                int passes = 0, layerPasses = 0;
                for (Command c : rec.commands()) {
                    if (!(c instanceof Command.BeginPass b)) continue;
                    passes++;
                    if (b.targetWidth() != W || b.targetHeight() != H) layerPasses++;
                }
                out.add(new Frame(passes, layerPasses, backend.rectTreeShapes() - shapes, backend.retainedComposites() - composed));
            }
            assertTrue(!retain || backend.retainedLayerBytes() <= GpuRetainedLayers.MAX_BYTES, "テクスチャが上限を越える: " + backend.retainedLayerBytes());
        }
        return out;
    }

    /** 斜めに傾く重い箱（矩形の木が層を重ねる形を受け取れない）。 */
    static final String SKEW = SPIN.replace("rotate(360deg)", "skewX(35deg)");

    /** 重ねる形を受け取れない層割りは、そのフレームを層を保たずに描き直し、以後その形では保たない（毎フレーム 2 度走査しない）。 */
    @Test
    void anUnacceptableLayerStopsRetainingThatShape() {
        List<Frame> kept = frames(SKEW, true, 10), flat = frames(SKEW, false, 10);
        long composites = 0;
        for (Frame f : kept.subList(2, kept.size())) composites += f.composites(); // 初めのフレームは傾きが 0 で受け取れる
        assertEquals(0, composites, "受け取れない層を重ねた: " + kept);
        for (int i = 3; i < kept.size(); i++) assertEquals(flat.get(i).shapes(), kept.get(i).shapes(), "フレーム " + i + " で層を保たない描画器と違う数を積んだ（保とうとし続けた）: " + kept.get(i));
    }

    /**
     * {@code will-change: transform} の重い箱を利用者の Java の口がスタイルで動かす（補間は無い。BX-297）: 層の中身を描かず、テクスチャを写す 1 つと
     * 範囲に掛かる根の項目だけを積む。
     */
    @Test
    void javaStyleMovesOfAWillChangeLayerOnlyComposite() {
        String html = SPIN.replace("animation:spin 3s linear infinite", "will-change:transform;transform:translate(1px,0)");
        java.util.function.BiConsumer<StandaloneHost, Integer> move = (v, i) -> {
            if (i > 0) v.ui().findNode("card").setStyleProperty("transform", "translate(" + (i * 5) + "px," + (i * 2) + "px)");
        };
        List<Frame> kept = frames(html, true, 10, move), flat = frames(html, false, 10, move);
        for (int i = 3; i < kept.size(); i++) {
            Frame k = kept.get(i), f = flat.get(i);
            assertEquals(1, k.composites(), "フレーム " + i + " で層を写していない: " + k);
            assertEquals(0, k.layerPasses(), "フレーム " + i + " で層の中身を描き直した: " + k);
            assertTrue(f.shapes() > 200, "比べる基準（層を保たない）が層の中身を積んでいない: " + f);
            assertTrue(k.shapes() * 10 < f.shapes(), "フレーム " + i + " で層の中身を積んだ: " + k + " / 保たない " + f);
        }
    }

    @Test
    void onlyCompositesWhenARetainedLayerMoves() {
        List<Frame> kept = frames(SPIN, true, 12), flat = frames(SPIN, false, 12);
        for (int i = 4; i < kept.size(); i++) { // 初めの数フレームは層を作り、全面で描く
            Frame k = kept.get(i), f = flat.get(i);
            assertEquals(1, k.composites(), "フレーム " + i + " で層を写していない: " + k);
            assertEquals(0, k.layerPasses(), "フレーム " + i + " で層の中身を描き直した: " + k);
            assertEquals(1, k.passes(), "フレーム " + i + " で主の描画先への 1 つのパスの他に描いた: " + k);
            assertTrue(f.shapes() > 200, "比べる基準（層を保たない）が層の中身を積んでいない: " + f);
            assertTrue(k.shapes() * 10 < f.shapes(), "フレーム " + i + " で層の中身を積んだ（走査と記録を作り直した）: " + k + " / 保たない " + f);
        }
    }

    /**
     * 大きさの違う 2 つの保つ層（中身を保つスクロールコンテナ）を交互にずらしても、写し先のテクスチャを溜めない（BX-389: 大きさの違う写し先を
     * 閉じずに忘れ、ずらすたびに 1 枚残った）。
     */
    @Test
    void shiftingLayersOfDifferentSizesKeepsNoTextures() {
        String rows = "<div style='height:26px;margin:2px;background:#eef;border:1px solid #99a'>some text of a row</div>".repeat(200);
        String html = "<style>body{margin:0;background:#123}.s{position:absolute;top:20px;overflow-y:auto}</style>"
                + "<div class=s style='left:10px;width:180px;height:200px'>" + rows + "</div><div class=s style='left:220px;width:220px;height:160px'>" + rows + "</div>";
        RecordingGpuDevice rec = new RecordingGpuDevice();
        try (GpuRenderBackend backend = new GpuRenderBackend(() -> rec, W, H, 1f);
             StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            double t = 1000;
            int most = 0, warm = 0;
            for (int i = 0; i < 120; i++) {
                view.mouseMove(i % 2 == 0 ? 60 : 280, 60);
                view.scroll(0, -2);
                view.frame(t += 16, backend, true);
                if (i == 20) warm = rec.liveTextures();
                most = Math.max(most, rec.liveTextures());
            }
            assertTrue(backend.retainedLayerShifts() > 4, "層をずらしていない: " + backend.retainedLayerShifts());
            assertTrue(most <= warm + 3, "ずらすたびにテクスチャが残る: " + warm + " → " + most + "（ずらした " + backend.retainedLayerShifts() + " 回）");
        }
        assertEquals(0, rec.liveTextures());
    }
}
