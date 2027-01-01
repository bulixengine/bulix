package io.github.bulixengine.whole_page.painting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.PaintTally;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * 大きさ 0 の箱の「自分を描く」と「節を出す」（BX-313G）: 2 つは別の判定。
 *
 * <ul>
 *   <li>外側の影を持つ大きさ 0 の箱は、効果の有無に依らず影を描く（Chrome と同じ。以前は効果〔不透明度など〕を持つときだけ描き、
 *       {@code opacity: .99} を足すと影が現れた）。</li>
 *   <li>効果だけを子孫へ渡す大きさ 0 の箱（中身が流れの外）は、自分の項目を数えない: 描く子が 1 つなら不透明度を子へ掛けて、グループの層を
 *       開かない（以前は自分を描く項目 2 つと数えて層を開いた）。子が 2 つ以上ならグループの層で 1 度だけ掛ける。</li>
 * </ul>
 */
class ZeroSizeNodeBoxTest {
    private static final int W = 200, H = 150;
    private static final String BASE = "<style>html,body{margin:0}html{background:#fff}</style>";

    /** 外側の影（広がり 10px）だけを持つ大きさ 0 の箱は、効果が無くても 20×20 の影を描き、不透明度をほぼ 1 にした箱と同じ絵になる。 */
    @Test
    void aZeroSizeBoxDrawsItsOuterShadowWithOrWithoutEffects() {
        String box = "position:absolute;left:50px;top:50px;width:0;height:0;box-shadow:0 0 0 10px #f00";
        int[] plain = render(BASE + "<div style='" + box + "'></div>", null);
        int[] faded = render(BASE + "<div style='" + box + ";opacity:.99'></div>", null);
        for (int y = 38; y < 62; y++) {
            for (int x = 38; x < 62; x++) {
                boolean inside = x >= 40 && x < 60 && y >= 40 && y < 60;
                int p = plain[y * W + x];
                assertEquals(inside ? 0xffff0000 : 0xffffffff, p, "影の画素 (" + x + "," + y + ") = " + Integer.toHexString(p));
                assertTrue(near(p, faded[y * W + x], 4), "効果の有無で影が変わった (" + x + "," + y + ")");
            }
        }
    }

    /** 不透明度だけを持つ大きさ 0 の箱の中の、描く子が 1 つ: グループの層を開かず、子に不透明度を掛けた絵になる。 */
    @Test
    void aZeroSizeOpacityBoxWithOneChildOpensNoGroupLayer() {
        String html = BASE + "<div style='position:absolute;left:0;top:0;width:0;height:0;opacity:.5'>"
                + "<div style='position:absolute;left:10px;top:10px;width:40px;height:40px;background:#00f'></div></div>";
        PaintTally[] tally = new PaintTally[1];
        int[] px = render(html, tally);
        assertEquals(0, tally[0].ops(PaintTally.Unit.LAYER), "描く子が 1 つの大きさ 0 の箱でグループの層を開いた");
        assertTrue(near(0xff7f7fff, px[30 * W + 30], 2), "不透明度を掛けていない: " + Integer.toHexString(px[30 * W + 30]));
        assertEquals(0xffffffff, px[5 * W + 5]);
    }

    /** 描く子が 2 つ（重なる）なら、大きさ 0 の箱のグループの層で不透明度を 1 度だけ掛ける（重なりが濃くならない）。 */
    @Test
    void aZeroSizeOpacityBoxWithTwoChildrenComposesOnce() {
        String kid = "position:absolute;top:10px;width:40px;height:40px;background:#00f";
        String html = BASE + "<div style='position:absolute;left:0;top:0;width:0;height:0;opacity:.5'>"
                + "<div style='" + kid + ";left:10px'></div><div style='" + kid + ";left:30px'></div></div>";
        PaintTally[] tally = new PaintTally[1];
        int[] px = render(html, tally);
        assertEquals(1, tally[0].ops(PaintTally.Unit.LAYER), "重なる 2 つの子をグループの層にしていない");
        assertTrue(near(px[30 * W + 20], px[30 * W + 40], 2), "重なりが濃くなった: " + Integer.toHexString(px[30 * W + 40]));
    }

    private static int[] render(String html, PaintTally[] tally) {
        try (StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            if (tally != null) tally[0] = new PaintTally().attach(cpu);
            view.frame(1000, cpu, true);
            return Arrays.copyOf(cpu.pixmap().pixels(), W * H);
        }
    }

    private static boolean near(int a, int b, int tol) {
        for (int s = 0; s < 32; s += 8) {
            if (Math.abs(((a >>> s) & 0xff) - ((b >>> s) & 0xff)) > tol) return false;
        }
        return true;
    }
}
