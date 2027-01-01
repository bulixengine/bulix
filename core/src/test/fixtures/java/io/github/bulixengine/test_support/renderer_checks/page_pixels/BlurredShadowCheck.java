package io.github.bulixengine.test_support.renderer_checks.page_pixels;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.shape_emission.SoftShapes;
import io.github.bulixengine.test_support.GpuUnderTest;

/**
 * BX-322 ③: ぼかした影は、形を 2 次元でガウスぼかしした絵（シェーダーの {@code blurredRR} は CPU の {@link SoftShapes#blurredRoundRect} と同じ式）。
 * 式そのものは {@code BlurredRoundRectTest}。
 */
public final class BlurredShadowCheck {
    private static final int W = 360, H = 260, WHITE = 0xFFFFFFFF;

    private BlurredShadowCheck() { }

    /** 箱から横へ離した黒い影（σ = 10）の、影の形の左上の角の頂点の画素は 1/4 の濃さ（以前の式は 1/2 で、角が濃かった）。 */
    public static void aSharpCornerIsAQuarter(GpuUnderTest gpu) {
        String html = page("<div style='position:absolute;left:30px;top:60px;width:100px;height:80px;background:#000;box-shadow:160px 0 20px #000'></div>");
        float a = SoftShapes.blurredRoundRect(190.5f, 60.5f, 190, 60, 290, 140, new float[4], new float[4], 10f);
        int want = Math.round(255 * (1 - a)), got = CpuParity.render(html, W, H, gpu.open(W, H, 1f).clearColor(WHITE)).get(190, 60) & 0xFF;
        assertTrue(Math.abs(got - want) <= 2, "角の頂点の画素 " + got + "（期待 " + want + "）");
        CpuParity.assertSamePicture(gpu, html, W, H, WHITE, 2, 24);
    }

    /** 角丸と楕円の角の影。 */
    public static void roundedAndEllipticalCorners(GpuUnderTest gpu) {
        assertMatches(gpu, "<div style='position:absolute;left:30px;top:40px;width:120px;height:70px;background:#fff;border-radius:24px;"
                + "box-shadow:0 6px 24px rgba(0,0,40,.8)'></div>"
                + "<div style='position:absolute;left:200px;top:40px;width:120px;height:70px;background:#fff;border-radius:10px 36px / 30px 8px;"
                + "box-shadow:4px 4px 18px 3px #036'></div>"
                + "<div style='position:absolute;left:60px;top:160px;width:70px;height:70px;border-radius:50%;background:#f39;"
                + "box-shadow:0 0 40px rgba(255,61,154,.9)'></div>");
    }

    /** 内側の影。 */
    public static void insetShadows(GpuUnderTest gpu) {
        assertMatches(gpu, "<div style='position:absolute;left:30px;top:30px;width:140px;height:90px;background:#fff;border-radius:40px 10px;"
                + "box-shadow:inset 0 4px 16px rgba(0,0,0,.7)'></div>"
                + "<div style='position:absolute;left:200px;top:30px;width:120px;height:90px;background:#fff;"
                + "box-shadow:inset 10px 10px 20px #036'></div>");
    }

    private static String page(String body) {
        return "<html><body style='margin:0'>" + body + "</body></html>";
    }

    /** 縁の丸めを除いて CPU と一致する。 */
    private static void assertMatches(GpuUnderTest gpu, String body) {
        CpuParity.assertSamePicture(gpu, page(body), W, H, WHITE, 2, 24);
    }
}
