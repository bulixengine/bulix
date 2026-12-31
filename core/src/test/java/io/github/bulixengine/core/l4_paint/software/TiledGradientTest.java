package io.github.bulixengine.core.l4_paint.software;
import io.github.bulixengine.core.l4_paint.gpu.GpuBackends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view.SoftwareRendering;
import io.github.bulixengine.core.l4_paint.ShaderGradientEmulator;
import io.github.bulixengine.core.l4_paint.gpu.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.model.ShaderGradient;
import io.github.bulixengine.core.l4_paint.model.Tiling;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * 背景・マスクの層のグラデーションの敷き詰め（BX-323B ②。{@link Tiling}）: 全てのタイルを 1 つの命令にし、描画器が画素の位置を
 * 最初のタイルへ畳む。以前はタイルごとに 1 項目で、1 層 400 タイルより先（小さなタイルを大きな箱に敷いた残り）を描かなかった。
 * 色の境は {@code red 50%, blue 50%}（タイルの左半分が赤）なので、画素ごとに期待の色が決まる。
 */
class TiledGradientTest {
    private static final int W = 400, H = 400;
    private static final int RED = 0xFFFF0000, BLUE = 0xFF0000FF, WHITE = 0xFFFFFFFF;

    private static String html(String background) {
        return "<html><body style='margin:0;background:#fff'><div style='width:400px;height:400px;background:linear-gradient(to right, red 50%, "
                + "blue 50%);" + background + "'></div></body></html>";
    }

    private static Pixmap cpu(String background) {
        return SoftwareRendering.renderHtml(html(background), W, H, 1f, 10_000L).pixmap();
    }

    /** 10px のタイル 1,600 枚: 最後のタイルまで描く（以前は 400 枚目で止まり、下の 3/4 が白かった）。 */
    @Test
    void everyTileOfALargeGridIsPainted() {
        Pixmap p = cpu("background-size:10px 10px");
        for (int y : new int[]{5, 205, 395}) {
            assertEquals(RED, p.get(392, y), "(392, " + y + ") はタイルの左半分");
            assertEquals(BLUE, p.get(397, y), "(397, " + y + ") はタイルの右半分");
        }
    }

    /** {@code background-position} のずれは最初のタイルの位置（箱の外から始まる）で畳む。 */
    @Test
    void theGridOriginFollowsThePosition() {
        Pixmap p = cpu("background-size:10px 10px;background-position:5px 0");
        assertEquals(BLUE, p.get(2, 50), "x=2 は x=-5 から始まるタイルの右半分");
        assertEquals(RED, p.get(7, 50), "x=7 は x=5 から始まるタイルの左半分");
    }

    /** {@code space} のタイルの間の隙間は塗らない。{@code no-repeat} の軸は並べない。 */
    @Test
    void spaceLeavesGapsAndNoRepeatPaintsOneTile() {
        Pixmap space = cpu("background-size:60px 400px;background-repeat:space no-repeat");
        // 6 枚（360px）を 400px に並べる: 隙間は 40/5 = 8px で、k 枚目は x = 68k から
        assertEquals(RED, space.get(5, 50));
        assertEquals(WHITE, space.get(64, 50), "1 枚目と 2 枚目の間");
        assertEquals(RED, space.get(70, 50), "2 枚目の左半分");
        assertEquals(BLUE, space.get(395, 50), "最後のタイルは右の端に揃う");
        Pixmap once = cpu("background-size:20px 20px;background-repeat:no-repeat");
        assertEquals(RED, once.get(5, 5));
        assertEquals(WHITE, once.get(25, 5), "横に並べない");
        assertEquals(WHITE, once.get(5, 25), "縦に並べない");
    }

    /**
     * 畳み方（{@link Tiling#fold}）は割り算の丸めで {@code [0, 間隔)} の外へはみ出さない。隙間は間隔がタイルより広い軸だけ
     * （1 点の畳み方 {@code ShaderGradientEmulator#wrapX}。GL で隙間の無い並びの継ぎ目の行を隙間として抜いた。GpuBaselineTest の飾りの文書 4 で見つけた）。
     */
    @Test
    void foldingStaysInsideThePeriod() {
        for (float step : new float[]{26.7f, 33.333332f, 0.1f, 17.05f, 0.75f}) {
            Tiling t = new Tiling(3.3f, -7.1f, step, step, step, step);
            for (int i = -20_000; i < 20_000; i++) {
                float v = i * step + (i % 3) * 1e-4f;
                float d = Tiling.fold(v, t.x(), step);
                if (!(d >= 0f && d < step)) throw new AssertionError("間隔 " + step + " の " + v + " を " + d + " へ畳んだ");
                if (Float.isNaN(ShaderGradientEmulator.wrapX(t, v)) || Float.isNaN(ShaderGradientEmulator.wrapY(t, v))) throw new AssertionError("間隔 " + step + " の " + v + " を隙間にした");
            }
        }
        Tiling gaps = new Tiling(0f, 0f, 10f, 0f, 6f, 5f);
        assertEquals(Float.NaN, ShaderGradientEmulator.wrapX(gaps, 27f), "間隔 10・幅 6 の 7 は隙間");
        assertEquals(3f, ShaderGradientEmulator.wrapX(gaps, 23f), 1e-6);
        assertEquals(123f, ShaderGradientEmulator.wrapY(gaps, 123f), "並べない軸は畳まない");
    }

    /**
     * 継ぎ目にかかる画素は両側の色を被覆率で混ぜる（以前のタイルごとの項目の縁と同じ）。点で取ると、継ぎ目の上の画素は CPU と GPU の 1 ulp の差で
     * 継ぎ目の別の側の色になった（GpuBaselineTest の飾りの文書 4・13。上端が .5 の箱と回した箱）。継ぎ目がちょうど画素の中心を通れば半々。
     */
    @Test
    void seamPixelsBlendBothSides() {
        Pixmap half = cpu("background-size:10px 10px;background-position:0.5px 0");
        int c = half.get(10, 50); // 中心 10.5 が継ぎ目: 左のタイルの終わり（青）と右のタイルの始まり（赤）が半々
        assertEquals(0x80, (c >>> 16) & 0xFF, 2, "赤の半分: " + Integer.toHexString(c));
        assertEquals(0x80, c & 0xFF, 2, "青の半分: " + Integer.toHexString(c));
        assertEquals(RED, half.get(11, 50));
        assertEquals(BLUE, half.get(9, 50));
    }

    /**
     * GPU の描画器もシェーダーで同じ畳み方と継ぎ目の混ぜ方をし、CPU の描画器と同じ画素になる（継ぎ目の画素は混ぜた色の丸めの差で各色 2 まで。CPU は
     * 256 段の整数、GPU は浮動小数で混ぜる）。
     */
    @Test
    void theGpuRendererFoldsTheSameWay() {
        GpuRenderBackend gl;
        try {
            gl = io.github.bulixengine.core.l4_paint.gpu.GpuBackends.gl(W, H, 1f);
        } catch (Throwable t) {
            Assumptions.abort("OpenGL を使えない: " + t);
            return;
        }
        try {
            for (String bg : new String[]{"background-size:10px 10px", "background-size:60px 60px;background-repeat:space", "background-size:10px 10px;background-position:3px 7px",
                    "background-size:33.3px 26.7px;background-position:1.7px 2.15px"}) {
                SoftwareRendering.renderHtml(html(bg), W, H, 10_000L, gl);
                Pixmap ref = cpu(bg);
                for (int y = 1; y < H; y += 37) {
                    for (int x = 1; x < W; x += 3) {
                        int a = ref.get(x, y), b = gl.pixmap().get(x, y), d = 0;
                        for (int sh = 0; sh < 24; sh += 8) d = Math.max(d, Math.abs(((a >>> sh) & 0xFF) - ((b >>> sh) & 0xFF)));
                        assertTrue(d <= 2, bg + " (" + x + ", " + y + "): " + Integer.toHexString(a) + " と " + Integer.toHexString(b));
                    }
                }
            }
        } finally {
            gl.close();
        }
    }
}
