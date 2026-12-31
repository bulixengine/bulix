package io.github.bulixengine.core.l4_paint;
import io.github.bulixengine.core.l4_paint.gpu.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu.GpuBackends;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l5_host.host.StandaloneHost;
import io.github.bulixengine.core.l4_paint.software.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.model.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * BX-323B ②: {@code mask-composite}（CSS Masking 1 §7.8）。マスクの層は下（最後に書いた層）から順に、上の層を自分の演算で下の層の結果へ重ねる
 * （{@code add} は source-over・{@code subtract} は source-out・{@code intersect} は source-in・{@code exclude} は xor）。演算は層の全体の絵に
 * 掛ける（タイルごとではない）。一番下の層の演算は使わない（重ねる先が無い）。以前は全ての層を {@code add} で重ねた。
 */
class MaskCompositeTest {
    private static final int W = 200, H = 120, WHITE = 0xFFFFFFFF, RED = 0xFFFF0000;
    /** 上の半分（上の層）と左の半分（下の層）。 */
    private static final String TOP = "linear-gradient(black 50%, transparent 50%)", LEFT = "linear-gradient(to right, black 50%, transparent 50%)";

    @Test
    void addKeepsTheUnionOfTheLayers() {
        assertQuadrants(composite("add"), true, true, true, false);
    }

    @Test
    void subtractKeepsTheUpperLayerOutsideTheLowerOne() {
        assertQuadrants(composite("subtract"), false, true, false, false);
    }

    @Test
    void intersectKeepsWhereBothLayersAre() {
        assertQuadrants(composite("intersect"), true, false, false, false);
    }

    @Test
    void excludeKeepsWhereExactlyOneLayerIs() {
        assertQuadrants(composite("exclude"), false, true, true, false);
    }

    /** 値の並びが層より短ければ繰り返す（2 つ目の値は一番下の層のもので使わない）。 */
    @Test
    void theListRepeatsAndTheBottomLayerOperatorIsUnused() {
        assertQuadrants(composite("intersect, subtract"), true, false, false, false);
        assertQuadrants(render("mask-image:" + TOP + ", " + LEFT + ", " + LEFT + ";mask-composite:subtract, add"), false, true, false, false);
    }

    /**
     * 演算は層の全体（全てのタイル）に掛ける。タイルごとに source-in を掛けると、後のタイルが前のタイルを消し、最後のタイルしか残らない。
     * 30px のタイルを {@code space} で 3 × 3 に並べる（x と y は 0・35・70）。左の半分と重なるのは各行の 30 + 15 列 × 90 行。
     */
    @Test
    void theOperatorAppliesToTheWholeTiledLayer() {
        int[] px = render("mask-image:linear-gradient(black, black), " + LEFT + ";mask-size:30px 30px, auto;mask-repeat:space, no-repeat;"
                + "mask-composite:intersect");
        assertEquals(45 * 90, count(px, RED), "左の半分に掛かるタイルが全て残る");
        assertEquals(RED, px[80 * W + 40], "右下の行のタイルも残る");
    }

    /**
     * GPU の描画器は層ごとに重ねる演算を持たないので、{@code add} でない演算を持つ箱は中身・マスク・マスクの層を CPU の層で描き、CPU の描画器と
     * 同じ絵になる（以前は GPU でも全ての層を {@code add} で重ねた）。
     */
    @Test
    void theGpuRendererDrawsTheSameComposedMask() {
        String body = "<div style='width:100px;height:100px;background:red;mask-image:" + TOP + ", " + LEFT + ";mask-composite:exclude'></div>";
        io.github.bulixengine.core.l4_paint.gpu.GpuRenderBackend gl;
        try {
            gl = io.github.bulixengine.core.l4_paint.gpu.GpuBackends.gl(W, H, 1f);
        } catch (Throwable t) {
            org.junit.jupiter.api.Assumptions.abort("OpenGL を使えない: " + t);
            return;
        }
        try {
            String html = "<html><body style='margin:0;background:#fff'>" + body + "</body></html>";
            io.github.bulixengine.core.l5_host.view.SoftwareRendering.renderHtml(html, W, H, 10_000L, gl);
            SoftwareRenderBackend ref = io.github.bulixengine.core.l5_host.view.SoftwareRendering.renderHtml(html, W, H, 1f, 10_000L);
            for (int[] at : new int[][]{{25, 25}, {75, 25}, {25, 75}, {75, 75}}) {
                assertEquals(ref.pixmap().get(at[0], at[1]), gl.pixmap().get(at[0], at[1]), "(" + at[0] + ", " + at[1] + ")");
            }
            assertEquals(WHITE, gl.pixmap().get(25, 25) | 0xFF000000, "重なる所は消える");
        } finally {
            gl.close();
        }
    }

    private static int[] composite(String op) {
        return render("mask-image:" + TOP + ", " + LEFT + ";mask-composite:" + op);
    }

    private static void assertQuadrants(int[] px, boolean topLeft, boolean topRight, boolean bottomLeft, boolean bottomRight) {
        assertEquals(topLeft ? RED : WHITE, px[25 * W + 25], "左上");
        assertEquals(topRight ? RED : WHITE, px[25 * W + 75], "右上");
        assertEquals(bottomLeft ? RED : WHITE, px[75 * W + 25], "左下");
        assertEquals(bottomRight ? RED : WHITE, px[75 * W + 75], "右下");
        int expected = (topLeft ? 1 : 0) + (topRight ? 1 : 0) + (bottomLeft ? 1 : 0) + (bottomRight ? 1 : 0);
        assertEquals(expected * 50 * 50, count(px, RED), "残る四分の数");
    }

    private static int[] render(String mask) {
        String html = "<style>html,body{margin:0;background:#fff}</style><div style='width:100px;height:100px;background:red;" + mask + "'></div>";
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.frame(1000, cpu, true);
            return java.util.Arrays.copyOf(cpu.pixmap().pixels(), W * H);
        } finally {
            view.close();
        }
    }

    private static int count(int[] px, int argb) {
        int n = 0;
        for (int p : px) if (p == argb) n++;
        return n;
    }
}
