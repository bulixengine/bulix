package io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** BX-215: 面積の被覆率・重なりの印・SDF・擬似太字・縦の軽い合わせ。値は図形の面積と距離から決まる。 */
class GlyphRasterTest {

    /** y が上向きの多角形（画素の単位）。 */
    private static GlyphOutline polygon(float[]... contours) {
        GlyphOutline o = new GlyphOutline();
        for (float[] c : contours) {
            for (int i = 0; i < c.length; i += 2) o.addPoint(c[i], c[i + 1], GlyphOutline.ON);
            o.endContour();
        }
        return o;
    }

    /** 時計回り（TrueType の外の輪郭）の矩形。 */
    private static float[] rect(float x0, float y0, float x1, float y1) {
        return new float[]{x0, y0, x0, y1, x1, y1, x1, y0};
    }

    private static int at(CoverageRasterizer.Coverage c, int col, int row) {
        return c.coverage()[row * c.width() + col] & 0xFF;
    }

    private static double sum(CoverageRasterizer.Coverage c) {
        double s = 0;
        for (byte b : c.coverage()) s += b & 0xFF;
        return s / 255.0;
    }

    @Test
    void pixelAlignedSquareIsFullyCovered() {
        CoverageRasterizer.Coverage c = CoverageRasterizer.rasterize(polygon(rect(2, 1, 6, 5)));
        assertEquals(4, c.width());
        assertEquals(4, c.height());
        assertEquals(2, c.left());
        assertEquals(5, c.top(), "上端は外接矩形の上の画素の境界");
        for (byte b : c.coverage()) assertEquals(255, b & 0xFF);
    }

    @Test
    void halfPixelEdgesAreHalfCovered() {
        CoverageRasterizer.Coverage c = CoverageRasterizer.rasterize(polygon(rect(0.5f, 0, 3.5f, 2)));
        assertEquals(4, c.width());
        assertEquals(128, at(c, 0, 0), 1);
        assertEquals(255, at(c, 1, 0));
        assertEquals(255, at(c, 2, 1));
        assertEquals(128, at(c, 3, 1), 1);
    }

    @Test
    void coverageSumsToTheArea() {
        CoverageRasterizer.Coverage tri = CoverageRasterizer.rasterize(polygon(new float[]{0.3f, 0.2f, 0.3f, 10.2f, 10.3f, 0.2f}));
        assertEquals(50.0, sum(tri), 0.3, "三角の面積");
        // 2 次の曲線を含む輪郭（直線の近似の誤差は 0.08 画素以内）
        GlyphOutline arc = new GlyphOutline();
        arc.addPoint(0, 0, GlyphOutline.ON);
        arc.addPoint(5, 10, GlyphOutline.QUAD);
        arc.addPoint(10, 0, GlyphOutline.ON);
        arc.endContour();
        // 制御点の高さ 10 の 2 次の曲線の頂は 5。放物線の下の面積 = 底 × 高さ × 2/3（弦で近似するぶん少し小さい）
        assertEquals(10 * 5 * 2 / 3.0, sum(CoverageRasterizer.rasterize(arc)), 0.8);
    }

    @Test
    void nonZeroOverlapSaturates() {
        GlyphOutline two = polygon(rect(0, 0, 4, 4), rect(2, 0, 6, 4));
        assertEquals(24.0, sum(CoverageRasterizer.rasterize(two)), 0.01, "重なった所は 2 重に塗らない");
    }

    @Test
    void overlapFlaggedGlyphsDoNotDarkenSharedEdges() {
        // 2 つの輪郭の縁が同じ画素の同じ所にある: 面積の累積だと二重に数えて 255 になる（Cascadia Code の重なった字）
        GlyphOutline o = polygon(rect(0, 0, 2.5f, 2), rect(1, 0, 2.5f, 2));
        CoverageRasterizer.Coverage plain = CoverageRasterizer.rasterize(o);
        assertEquals(255, at(plain, 2, 0), "印の無い字形は面積の累積のまま");
        o.overlap = true;
        CoverageRasterizer.Coverage fine = CoverageRasterizer.rasterize(o);
        assertEquals(128, at(fine, 2, 0), 4, "印の付いた字形は細かい格子で塗る");
        assertEquals(5.0, sum(fine), 0.1);
    }

    @Test
    void signedDistanceFieldFollowsTheEdgeDistance() {
        int spread = 8;
        CoverageRasterizer.Coverage c = SdfRasterizer.rasterize(polygon(rect(0, 0, 20, 20)), spread);
        assertEquals(20 + 2 * spread, c.width());
        assertEquals(-spread, c.left());
        assertEquals(20 + spread, c.top());
        int row = c.height() / 2;
        for (int col = 0; col < c.width(); col++) {
            float cx = c.left() + col + 0.5f;
            float d = Math.min(cx, 20 - cx); // 縁までの距離（中は正）。行は真ん中なので左右の縁だけ
            int expected = Math.clamp(Math.round(128 + d * 128f / spread), 0, 255);
            assertEquals(expected, at(c, col, row), 2, "列 " + col);
        }
    }

    @Test
    void emboldenGrowsTheOutlineByTheStrength() {
        GlyphOutline cw = polygon(rect(0, 0, 10, 10));
        assertEquals(-1, OutlineEmbolden.orientation(cw), "時計回り（TrueType）");
        GlyphOutline ccw = polygon(new float[]{0, 0, 10, 0, 10, 10, 0, 10});
        assertEquals(1, OutlineEmbolden.orientation(ccw), "反時計回り（PostScript）");
        for (GlyphOutline o : new GlyphOutline[]{cw, ccw}) {
            float[] box = OutlineEmbolden.embolden(o, 1f).controlBox();
            assertEquals(11f, box[2] - box[0], 1e-3, "幅が strength だけ増える");
            assertEquals(11f, box[3] - box[1], 1e-3, "高さが strength だけ増える");
            assertEquals(0f, box[0], 1e-3, "左下は動かない（右と上へ太る）");
            assertEquals(0f, box[1], 1e-3);
        }
    }

    @Test
    void verticalHintingSnapsStemsAndBlueZones() {
        // 単位 1000・12 px。横画 100..170（1.2..2.04 px）と、キャップの高さ 700 の四角
        GlyphOutline bar = polygon(rect(0, 100, 1000, 170));
        GlyphOutline hinted = VerticalHinter.hint(bar, 12 / 1000.0, 1000, 500, 700);
        float[] box = hinted.controlBox();
        assertEquals(1f, box[1], 1e-4, "横画の下の辺は画素の境界");
        assertEquals(2f, box[3], 1e-4, "太さは整数の画素（最低 1）");
        assertEquals(0f, box[0], 1e-4, "横の位置は変えない");
        assertEquals(12f, box[2], 1e-4);

        float[] cap = VerticalHinter.hint(polygon(rect(0, 0, 500, 700)), 12 / 1000.0, 1000, 500, 700).controlBox();
        assertEquals(0f, cap[1], 1e-4, "ベースライン");
        assertEquals(8f, cap[3], 1e-4, "キャップの高さ 8.4 → 8");
        float[] x = VerticalHinter.hint(polygon(rect(0, 0, 500, 510)), 12 / 1000.0, 1000, 500, 700).controlBox();
        assertEquals(6f, x[3], 1e-4, "x ハイトの近くの辺は x ハイト（6.0）へ揃える");
    }

    @Test
    void crowdedStemsAreLeftUnhinted() {
        // 12 px で横画 0.72 px・隙間 0.48 px が 8 本: どう丸めても横画がくっつくので、その字は合わせない
        float[][] bars = new float[8][];
        for (int i = 0; i < 8; i++) bars[i] = rect(0, 30 + i * 100, 1000, 90 + i * 100);
        GlyphOutline o = polygon(bars);
        double k = 12 / 1000.0;
        GlyphOutline hinted = VerticalHinter.hint(o, k, 1000, 500, 700);
        for (int i = 0; i < o.points; i++) assertEquals(o.y(i) * k, hinted.y(i), 1e-4, "点 " + i);
        assertTrue(hinted.points > 0);
    }
}
