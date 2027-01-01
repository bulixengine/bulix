package io.github.bulixengine.whole_page.clips_and_effects;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * BX-322 ④: 走査は {@code clip-path} の図形を毎フレーム読み直さず、シーンが箱の左上を原点に 1 度だけ読んだ図形を描く位置へずらす。半端な位置
 * （0.5px）の箱でも、切り抜きの縁は箱の本当の位置から測った所に掛かる（ずらし忘れると縁が半画素ずれる）。塗りの箱は画素に揃えて描くので、
 * 比べる相手は切り抜かない箱ではなく、縁の画素の覆い方と図形の対称で見る。
 */
class ClipPathPositionTest {
    private static final int W = 200, H = 160;
    /** 背景 #36c の青の成分（白い地の上）。 */
    private static final int IN = 0xCC, OUT = 0xFF;

    private static int[] render(String body) {
        try (StandaloneHost v = new StandaloneHost("<html><body style='margin:0'>" + body + "</body></html>", W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f).clearColor(0xFFFFFFFF)) {
            v.frame(1000, b, true);
            return b.pixmap().pixels().clone();
        }
    }

    private static int blue(int[] px, int x, int y) {
        return px[y * W + x] & 0xFF;
    }

    /** 左上が (20.5, 30.5) の箱を inset(10px 20px) で切ると、縁は x = 40.5・100.5、y = 40.5・100.5: その画素は半分だけ覆われる。 */
    @Test
    void insetClipEdgesSitAtTheFractionalBoxPosition() {
        int[] a = render("<div style='position:absolute;left:20.5px;top:30.5px;width:100px;height:80px;background:#36c;clip-path:inset(10px 20px)'></div>");
        int half = (IN + OUT) / 2;
        int[][] edges = {{40, 70}, {100, 70}, {70, 40}, {70, 100}};
        for (int[] e : edges) {
            int v = blue(a, e[0], e[1]);
            assertTrue(Math.abs(v - half) <= 4, "縁の画素 (" + e[0] + "," + e[1] + ") は半分覆われる: " + v);
        }
        assertTrue(blue(a, 39, 70) == OUT && blue(a, 41, 70) == IN, "縁の外と内: " + blue(a, 39, 70) + " / " + blue(a, 41, 70));
    }

    /** 左上が (20.5, 30.5) の 100px 四方の箱を circle(40px) で切ると、円の中心は (70.5, 80.5): 行の画素は中心の左右で対称。 */
    @Test
    void circleClipIsCenteredOnTheFractionalBoxPosition() {
        int[] a = render("<div style='position:absolute;left:20.5px;top:30.5px;width:100px;height:100px;background:#36c;clip-path:circle(40px at 50% 50%)'></div>");
        for (int k = 0; k <= 45; k++) {
            int l = blue(a, 70 - k, 80), r = blue(a, 70 + k, 80); // 画素 70−k と 70+k は中心 70.5 から等しく離れる
            assertTrue(Math.abs(l - r) <= 2, "中心の左右で対称（k=" + k + "）: " + l + " / " + r);
        }
        int edge = blue(a, 30, 80);
        assertTrue(edge > IN + 10 && edge < OUT - 10, "左の縁の画素は一部だけ覆われる: " + edge);
    }
}
