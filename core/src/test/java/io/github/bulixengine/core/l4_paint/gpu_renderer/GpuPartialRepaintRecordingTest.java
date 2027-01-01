package io.github.bulixengine.core.l4_paint.gpu_renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.spi.gpu.description.LoadOp;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice.Command;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ScissorSet;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.renderer_checks.retained_layers.ScatteredMotion;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-275（計画書 §1.14 決定 BQ）: GPU の描画器が、動く部品の前後の範囲だけを鋏で描くこと（GL の無い環境で、描画器が RHI へ出した命令を見る）。
 * 以前は描くたびに主の描画先を全面で消して全部を描いた。主の描画先は範囲の鋏で消して開き（フレームの最初のパス）、描くパスは全てその鋏
 * （層は 2 px 広げた鋏）の中、層を消すパスは主の鋏を覆う。BX-276: 鋏は互いに重ならない矩形の列で、離れて動く部品は別の矩形になる（1 つの
 * 外接矩形の間の止まった画素を描かない）。画素の一致は {@code PartialRepaintCheck} が見る。層割りの層を保たない描画器の範囲の鋏を見る
 * （BX-296 で層を保つ描画器は段と層をテクスチャに持って重ねる。{@code GpuRetainedLayersRecordingTest}）。
 */
class GpuPartialRepaintRecordingTest {
    private static final int W = 400, H = 300, LAYER_MARGIN = 2;

    private static final String MOVING = "<style>body{margin:0;background:#f4f4f8;font:14px sans-serif}"
            + "@keyframes spin{from{transform:rotate(0deg)}to{transform:rotate(360deg)}}"
            + "@keyframes pulse{0%,100%{opacity:1}50%{opacity:.3}}"
            + "#spin{position:absolute;left:30px;top:30px;width:40px;height:40px;background:#36c;animation:spin 1.2s linear infinite}"
            + "#pulse{position:absolute;left:120px;top:30px;width:60px;height:40px;background:#393;animation:pulse .8s infinite}"
            + "#pulse i{display:block;margin:4px;width:20px;height:10px;background:#fff}"
            + "#group{position:absolute;left:100px;top:10px;width:200px;height:90px;opacity:.6}"
            + "#group b{display:block;width:180px;height:30px;margin:4px;background:#c63}"
            + ".card{position:absolute;width:170px;height:70px;background:#fff;border:1px solid #ccd;border-radius:8px;padding:6px}</style>"
            + "<div id=group><b></b><b></b></div><div id=spin></div><div id=pulse><i></i><i></i></div>"
            + "<div class=card style='left:20px;top:200px'>static card one</div><div class=card style='left:210px;top:200px'>static card two</div>";

    /** 1 つのパス: 鋏・消すか・描いた数・作ったばかりの描画先を消すだけのパスか。 */
    private record Pass(int[] scissor, LoadOp load, int draws, boolean init) { }

    /** フレームごとの、主の描画先と同じ大きさの描画先（主の描画先と層）へのパス。 */
    private static List<List<Pass>> passesPerFrame(String html, int frames) {
        return passesPerFrame(html, frames, W, H, 1f);
    }

    private static List<List<Pass>> passesPerFrame(String html, int frames, int w, int h, float dpr) {
        RecordingGpuDevice rec = new RecordingGpuDevice();
        List<List<Pass>> out = new ArrayList<>();
        // 層割りの層を保たない描画器で見る（保つ層の段と層を重ねるパスは GpuRetainedLayersRecordingTest。BX-296）
        try (GpuRenderBackend backend = new GpuRenderBackend(() -> rec, w, h, dpr).retainLayers(false);
             StandaloneHost view = new StandaloneHost(html, w, h, FontResolver.FALLBACK)) {
            long t = 1000L;
            for (int i = 0; i < frames; i++) {
                rec.clearLog();
                view.frame(t += 16, backend, true);
                out.add(passes(rec.commands(), Math.round(w * dpr), Math.round(h * dpr)));
            }
        }
        return out;
    }

    private static List<Pass> passes(List<Command> cmds, int w, int h) {
        List<Pass> out = new ArrayList<>();
        Command.BeginPass open = null;
        boolean init = false, created = false;
        int draws = 0;
        for (Command c : cmds) {
            if (c instanceof Command.CreateTexture ct) {
                created = ct.renderTarget();
            } else if (c instanceof Command.BeginPass b) {
                open = b.targetWidth() == w && b.targetHeight() == h ? b : null;
                init = created;
                created = false;
                draws = 0;
            } else if (c instanceof Command.Draw || c instanceof Command.DrawIndexed) {
                draws++;
            } else if (c instanceof Command.EndPass) {
                if (open != null) out.add(new Pass(open.scissor(), open.load(), draws, init && draws == 0));
                open = null;
            }
        }
        return out;
    }

    /** 鋏 {@code in} の矩形がどれも鋏 {@code out} のどれかの矩形の中か（矩形の列 {@code {x, y, 幅, 高さ}}）。 */
    private static boolean inside(int[] in, int[] out) {
        for (int i = 0; i < in.length; i += 4) {
            boolean ok = false;
            for (int o = 0; o < out.length && !ok; o += 4) {
                ok = in[i] >= out[o] && in[i + 1] >= out[o + 1] && in[i] + in[i + 2] <= out[o] + out[o + 2] && in[i + 1] + in[i + 3] <= out[o + 1] + out[o + 3];
            }
            if (!ok) return false;
        }
        return true;
    }

    private static long area(int[] s) {
        long a = 0;
        for (int o = 0; o < s.length; o += 4) a += (long) s[o + 2] * s[o + 3];
        return a;
    }

    /** 鋏の矩形の外接矩形の面積。 */
    private static long boundsArea(int[] s) {
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
        for (int o = 0; o < s.length; o += 4) {
            x0 = Math.min(x0, s[o]);
            y0 = Math.min(y0, s[o + 1]);
            x1 = Math.max(x1, s[o] + s[o + 2]);
            y1 = Math.max(y1, s[o + 1] + s[o + 3]);
        }
        return (long) (x1 - x0) * (y1 - y0);
    }

    private static String str(int[] s) {
        StringBuilder b = new StringBuilder();
        for (int o = 0; o < s.length; o += 4) b.append(o == 0 ? "" : " + ").append(s[o]).append(',').append(s[o + 1]).append(' ').append(s[o + 2]).append('x').append(s[o + 3]);
        return b.toString();
    }

    @Test
    void movingPartsAreDrawnInsideTheDamageScissor() {
        List<List<Pass>> frames = passesPerFrame(MOVING, 12);
        Pass first = frames.get(0).get(0);
        assertEquals(LoadOp.CLEAR, first.load(), "最初のフレームは主の描画先を消して開く");
        assertEquals(W * H, first.scissor()[2] * first.scissor()[3], "最初のフレームは全面");
        int layerClears = 0, layerDraws = 0;
        for (int f = 1; f < frames.size(); f++) {
            List<Pass> passes = frames.get(f);
            assertTrue(!passes.isEmpty(), "動く部品のあるフレーム " + f + " を描いていない");
            Pass main = passes.get(0);
            int[] m = main.scissor();
            int[] grown = ScissorSet.grow(m, LAYER_MARGIN, W, H); // 層の鋏（主の鋏の矩形を 2 px 広げて、重なれば合わせる）
            assertEquals(LoadOp.CLEAR, main.load(), "フレーム " + f + " の主の描画先は範囲を消して開く");
            assertTrue(area(m) < (long) W * H / 2, "フレーム " + f + " の範囲が広すぎる: " + str(m));
            for (int o = 0; o < m.length; o += 4) assertTrue(m[o + 1] + m[o + 3] <= 110, "止まったカード（y ≥ 200）まで描き直している: " + str(m));
            for (Pass p : passes.subList(1, passes.size())) {
                if (p.init()) continue; // 作ったばかりの層の描画先を全部消す（1 度だけ）
                assertTrue(inside(p.scissor(), grown), "フレーム " + f + " のパスが範囲の外まで描く: " + str(p.scissor()) + "（範囲 " + str(m) + "）");
                if (p.draws() == 0 && p.load() == LoadOp.CLEAR) {
                    layerClears++;
                    assertTrue(inside(m, p.scissor()), "フレーム " + f + " の層を範囲より狭く消した: " + str(p.scissor()) + "（範囲 " + str(m) + "）");
                } else if (p.draws() > 0) {
                    layerDraws++;
                }
            }
        }
        assertTrue(layerClears + layerDraws > 0, "主の描画先の後のパスが無い（層の鋏を確かめられない）: 消す " + layerClears + "・描く " + layerDraws);
    }

    /** 四隅で動く部品と、真ん中の止まったカード（BX-276）。 */
    private static final String CORNERS = "<style>body{margin:0;background:#f4f4f8;font:14px sans-serif}"
            + "@keyframes spin{from{transform:rotate(0deg)}to{transform:rotate(360deg)}}"
            + "@keyframes pulse{0%,100%{opacity:1}50%{opacity:.3}}"
            + ".m{position:absolute;width:30px;height:30px;background:#36c;animation:spin 1.1s linear infinite}"
            + ".p{position:absolute;width:30px;height:20px;background:#393;animation:pulse .7s infinite}"
            + "#mid{position:absolute;left:120px;top:110px;width:160px;height:80px;background:#fff;border:1px solid #ccd;border-radius:8px}</style>"
            + "<div class=m style='left:10px;top:10px'></div><div class=p style='left:360px;top:12px'></div>"
            + "<div class=p style='left:12px;top:268px'></div><div class=m style='left:360px;top:260px'></div><div id=mid>static</div>";

    @Test
    void distantMovingPartsAreDrawnInSeparateScissorRects() {
        List<List<Pass>> frames = passesPerFrame(CORNERS, 10);
        for (int f = 1; f < frames.size(); f++) {
            int[] m = frames.get(f).get(0).scissor();
            assertEquals(4 * 4, m.length, "フレーム " + f + " の四隅の部品は 4 つの矩形で描く: " + str(m));
            assertTrue(area(m) * 10 < boundsArea(m), "フレーム " + f + " の矩形の面積が外接矩形に比べて大きい: " + area(m) + " / " + boundsArea(m));
            for (int o = 0; o < m.length; o += 4) {
                boolean hitsCard = m[o] < 282 && 118 < m[o] + m[o + 2] && m[o + 1] < 192 && 108 < m[o + 1] + m[o + 3];
                assertTrue(!hitsCard, "フレーム " + f + " で止まったカードまで描き直している: " + str(m));
            }
        }
    }

    /** 散らばった動く部品（{@link ScatteredMotion}）: 塊は上限の {@link ScissorSet#MAX} 個までに合わせ（上限に届く）、外接矩形より狭い所だけを描く。 */
    @Test
    void scatteredMotionIsDrawnInSeveralRectsWithinTheLimit() {
        float dpr = 1.5f;
        int w = Math.round(ScatteredMotion.W * dpr), h = Math.round(ScatteredMotion.H * dpr);
        List<List<Pass>> frames = passesPerFrame(ScatteredMotion.HTML, 8, ScatteredMotion.W, ScatteredMotion.H, dpr);
        int most = 0;
        for (int f = 1; f < frames.size(); f++) {
            int[] m = frames.get(f).get(0).scissor();
            int rects = m.length / 4;
            most = Math.max(most, rects);
            assertTrue(rects >= 2 && rects <= ScissorSet.MAX, "フレーム " + f + " の矩形の数: " + str(m));
            assertTrue(area(m) * 2 < (long) w * h, "フレーム " + f + " の範囲が面の半分を超える: " + area(m) + " / " + (long) w * h);
            assertTrue(area(m) < boundsArea(m), "フレーム " + f + " は外接矩形より狭く描く");
        }
        assertEquals(ScissorSet.MAX, most, "上限まで合わせる場面になっていない（合わせる経路を通らない）");
    }

    @Test
    void unchangedFramesIssueNoPasses() {
        String still = "<style>body{margin:0;background:#fff}#a{position:absolute;left:20px;top:20px;width:80px;height:40px;background:#c33}</style>"
                + "<div id=a></div>";
        List<List<Pass>> frames = passesPerFrame(still, 4);
        assertTrue(!frames.get(0).isEmpty());
        for (int f = 1; f < frames.size(); f++) {
            assertEquals(0, frames.get(f).size(), "何も変わらないフレーム " + f + " で描画先を開いた（前は毎回全面を描いた）");
        }
    }
}
