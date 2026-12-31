package io.github.bulixengine.core.l2_document.css.property_values.shape_and_corner;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * BX-323B ②: CSS Shapes 2 の {@code shape()}（{@code clip-path}）。以前は読まずに切らなかった（WPT の clip-path-shape-* は参照の
 * {@code url(#clip)} も切らない偶然の一致で合い、参照を直して外れた）。同じ形を SVG のパスデータで書いた {@code path()} と画素で比べる。
 */
class ShapeCommandsTest {
    private static final int W = 120, H = 120, GREEN = 0xFF008000, WHITE = 0xFFFFFFFF;

    /** {@code evenodd} は同じ向きの内側の輪を穴にし、{@code nonzero} は埋める。% は基準の箱の幅・高さ。 */
    @Test
    void fillRuleAndPercentagesFollowTheReferenceBox() {
        String rings = "from 10px 10px, hline by 80px, vline by 80%, hline by -80%, close, "
                + "move to 25px 25px, hline by 50px, vline by 50px, hline by -50%, close";
        int[] odd = render("shape(evenodd " + rings + ")");
        int[] nonzero = render("shape(nonzero " + rings + ")");
        assertEquals(GREEN, odd[15 * W + 15], "外の輪");
        assertEquals(WHITE, odd[50 * W + 50], "evenodd の穴");
        assertEquals(GREEN, nonzero[50 * W + 50], "nonzero は埋める");
        assertEquals(WHITE, odd[5 * W + 5], "輪の外");
        assertEquals(WHITE, odd[95 * W + 50]);
    }

    /** 2 次と 3 次の曲線・折り返す {@code smooth} が、SVG の Q・T・C・S と同じ形になる。 */
    @Test
    void curvesAndSmoothCurvesMatchTheirPathData() {
        int[] shape = render("shape(nonzero from 10px 10px, curve to 60px 20% with 40px 0, smooth to 90px 0, "
                + "curve by -20px 60% with 10% 40px / 20% 20px, smooth by -40% -10px with -10px 70px)");
        int[] path = render("path(nonzero, 'M 10 10 Q 40 0 60 20 T 90 0 c 10 40 20 20 -20 60 s -10 70 -40 -10 Z')");
        assertSame(path, shape);
        assertEquals(GREEN, shape[40 * W + 60]);
    }

    /** 弧（半径 1 つ・2 つ、{@code cw}・{@code large}・{@code rotate}）が SVG の A と同じ形になる。 */
    @Test
    void arcsMatchTheirPathData() {
        int[] shape = render("shape(nonzero from 20px 20px, arc to 80px 20px of 25px 12px cw, "
                + "arc by -40px 50px of 33px cw large rotate 120deg, arc to 20% 20% of 20px 25px ccw)");
        int[] path = render("path(nonzero, 'M 20 20 A 25 12 0 0 1 80 20 a 33 33 120 1 1 -40 50 A 20 25 0 0 0 20 20 Z')");
        assertSame(path, shape);
    }

    /** 制御点の {@code from start}・{@code from end}・{@code from origin} と、{@code to} の命令の {@code <position>} の制御点。 */
    @Test
    void controlPointsAreRelativeToTheirAnchor() {
        int[] anchored = render("shape(from 0 50px, curve by 100px 0 with 50% -50% from start / -50% -50% from end, "
                + "curve by -100px 0 with 50% 100% from origin / -50% 50% from start, close)");
        int[] path = render("path('M 0 50 C 50 0 50 0 100 50 C 50 100 50 100 0 50 Z')");
        assertSame(path, anchored);
        int[] positioned = render("shape(from center left, curve to center right with center top / center top, "
                + "curve to center left with center bottom / center bottom, close)");
        assertSame(render("path('M 0 50 C 50 0 50 0 100 50 C 50 100 50 100 0 50 Z')"), positioned);
    }

    /** {@code hline}・{@code vline} の {@code to} は辺の語を取り、軸の違う語は値全体を無効にする（切らない）。 */
    @Test
    void axisLinesTakeTheirOwnSideKeywords() {
        int[] px = render("shape(from top left, hline to center, vline to center, hline to left, close)");
        assertEquals(GREEN, px[25 * W + 25]);
        assertEquals(WHITE, px[75 * W + 25]);
        assertEquals(WHITE, px[25 * W + 75]);
        assertNull(ClipPath.parse("shape(from 0 0, hline to top)").shape(), "hline に top は取れない");
        assertNull(ClipPath.parse("shape(from 0 0)").shape(), "命令が無い");
        assertNull(ClipPath.parse("shape(0 0, line to 10px 10px)").shape(), "from が無い");
        assertEquals(ClipPath.Shape.SHAPE, ClipPath.parse("shape(from 0 0, line to 10px 10px, close)").shape());
    }

    /** 辺の列は基準の箱の寸法で解き、箱の左上へ移す。 */
    @Test
    void edgesAreResolvedAgainstTheBoxSize() {
        ClipPath c = ClipPath.parse("shape(from 0 0, line to 100% 0, line to 100% 50%, close)");
        float[] e = c.shapeEdges(10, 20, 200, 100);
        assertArrayEquals(new float[]{10, 20, 210, 20, 210, 20, 210, 70, 210, 70, 10, 20}, e, 1e-4f);
    }

    private static void assertSame(int[] expected, int[] actual) {
        int diff = 0;
        for (int i = 0; i < expected.length; i++) if (expected[i] != actual[i]) diff++;
        assertEquals(0, diff, "path() と違う画素の数");
        int green = 0;
        for (int v : actual) if (v == GREEN) green++;
        assertNotEquals(0, green, "何か描く");
    }

    private static int[] render(String clip) {
        String html = "<style>html,body{margin:0;background:#fff}</style>"
                + "<div style=\"width:100px;height:100px;background:green;clip-path:" + clip.replace("\"", "&quot;") + "\"></div>";
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.frame(1000, cpu, true);
            return java.util.Arrays.copyOf(cpu.pixmap().pixels(), W * H);
        } finally {
            view.close();
        }
    }
}
