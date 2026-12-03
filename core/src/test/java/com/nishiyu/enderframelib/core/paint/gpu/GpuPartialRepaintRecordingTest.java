package com.nishiyu.enderframelib.core.paint.gpu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.LoadOp;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.RecordingGpuDevice;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.RecordingGpuDevice.Command;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * M3e-7（計画書 §1.14 決定 BQ）: GPU の描画器が、動く部品の前後の範囲だけを鋏で描くこと（GL の無い環境で、描画器が RHI へ出した命令を見る）。
 * 以前は描くたびに主の描画先を全面で消して全部を描いた。主の描画先は範囲の鋏で消して開き（フレームの最初のパス）、描くパスは全てその鋏
 * （層は 2 px 広げた鋏）の中、層を消すパスは主の鋏を覆う。画素の一致は GL の {@code GpuPartialRepaintTest} が見る。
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
        RecordingGpuDevice rec = new RecordingGpuDevice();
        List<List<Pass>> out = new ArrayList<>();
        try (GpuRenderBackend backend = new GpuRenderBackend(() -> rec, W, H, 1f);
             StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000L;
            for (int i = 0; i < frames; i++) {
                rec.clearLog();
                view.frame(t += 16, backend, true);
                out.add(passes(rec.commands()));
            }
        }
        return out;
    }

    private static List<Pass> passes(List<Command> cmds) {
        List<Pass> out = new ArrayList<>();
        Command.BeginPass open = null;
        boolean init = false, created = false;
        int draws = 0;
        for (Command c : cmds) {
            if (c instanceof Command.CreateTexture ct) {
                created = ct.renderTarget();
            } else if (c instanceof Command.BeginPass b) {
                open = b.targetWidth() == W && b.targetHeight() == H ? b : null;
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

    private static boolean inside(int[] in, int[] out, int margin) {
        return in[0] >= out[0] - margin && in[1] >= out[1] - margin
                && in[0] + in[2] <= out[0] + out[2] + margin && in[1] + in[3] <= out[1] + out[3] + margin;
    }

    private static String str(int[] s) { return s[0] + "," + s[1] + " " + s[2] + "x" + s[3]; }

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
            assertEquals(LoadOp.CLEAR, main.load(), "フレーム " + f + " の主の描画先は範囲を消して開く");
            assertTrue((long) m[2] * m[3] < (long) W * H / 2, "フレーム " + f + " の範囲が広すぎる: " + str(m));
            assertTrue(m[1] + m[3] <= 110, "止まったカード（y ≥ 200）まで描き直している: " + str(m));
            for (Pass p : passes.subList(1, passes.size())) {
                if (p.init()) continue; // 作ったばかりの層の描画先を全部消す（1 度だけ）
                assertTrue(inside(p.scissor(), m, LAYER_MARGIN), "フレーム " + f + " のパスが範囲の外まで描く: " + str(p.scissor()) + "（範囲 " + str(m) + "）");
                if (p.draws() == 0 && p.load() == LoadOp.CLEAR) {
                    layerClears++;
                    assertTrue(inside(m, p.scissor(), 0), "フレーム " + f + " の層を範囲より狭く消した: " + str(p.scissor()) + "（範囲 " + str(m) + "）");
                } else if (p.draws() > 0) {
                    layerDraws++;
                }
            }
        }
        assertTrue(layerClears + layerDraws > 0, "主の描画先の後のパスが無い（層の鋏を確かめられない）: 消す " + layerClears + "・描く " + layerDraws);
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
