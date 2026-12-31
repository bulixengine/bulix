package io.github.bulixengine.core.l4_paint;
import io.github.bulixengine.core.l4_paint.gpu.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu.GpuBackends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.host.StandaloneHost;
import io.github.bulixengine.core.l4_paint.software.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.model.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * BX-323B ②: {@code background-clip: text}（CSS Backgrounds 4 §2.3）。箱の背景だけを、箱と流れの中・浮動の子孫の文字の形で切る。箱は重ねの文脈を
 * 作らず、子孫の背景・枠と位置指定の子（{@code z-index} が負の子を含む）は切らない。文字の無い断片には背景を描かない。
 *
 * <p>以前は箱を重ねの文脈にして部分木全体を 1 枚の層に描き、その層を文字の形で切った（WPT {@code clip-text-out-of-flow-child}）。文字の無い
 * 断片はマスクが空なのでマスクを外し、背景が全面に出た（{@code clip-text-fragmentation}）。マスクの文字を白で描いたので、描画器の明るい字の
 * 補正で縁が濃く、同じ色の字を直に描いたものと違った（{@code clip-text-flex}・{@code clip-text-scaled}）。</p>
 */
class BackgroundClipTextTest {
    private static final int W = 240, H = 160;
    private static final int WHITE = 0xFFFFFFFF, AQUA = 0xFF00FFFF, VIOLET = 0xFF8A2BE2, BLUE = 0xFF0000FF, GREEN = 0xFF008000;
    private static final String CLIP = "color:transparent;background-clip:text;";

    /** {@code z-index} が負の絶対配置の子は箱より下に描かれ、文字の形に切られない（箱は重ねの文脈を作らない）。 */
    @Test
    void aNegativeZIndexChildIsNotClippedToTheText() {
        int[] px = render("<style>.box{position:relative;width:100px;height:100px;font-size:20px;background-color:aqua;" + CLIP + "}"
                + ".box::before{content:'';position:absolute;left:0;top:0;width:100px;height:100px;background-color:blueviolet;z-index:-1}</style>"
                + "<div class=box>X</div>");
        assertEquals(VIOLET, px[90 * W + 90], "文字の無い所に子の背景が見える");
        assertTrue(count(px, AQUA) > 0, "文字の形に箱の背景が見える");
    }

    /** 子孫の背景は切らない（切るのは箱自身の背景だけ）。 */
    @Test
    void descendantBackgroundsAreNotClipped() {
        int[] px = render("<div style='width:120px;height:120px;background-color:green;" + CLIP + "'>"
                + "<div style='width:60px;height:60px;background-color:blue'></div></div>");
        assertEquals(BLUE, px[30 * W + 30], "子の背景はそのまま");
        assertEquals(WHITE, px[90 * W + 90], "文字の無い所に箱の背景は無い");
    }

    /** 文字の無い断片には背景を描かない（段組みの 1 段目は改行だけ）。 */
    @Test
    void aFragmentWithoutTextPaintsNoBackground() {
        int[] px = render("<div style='font-size:20px;width:200px;columns:2;column-gap:0;orphans:1;widows:1'>"
                + "<div style='background-color:green;" + CLIP + "'><div><br>PASS</div></div></div>");
        int greenLeft = 0, greenRight = 0;
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                if (px[y * W + x] != GREEN) continue;
                if (x < 100) greenLeft++;
                else greenRight++;
            }
        }
        assertEquals(0, greenLeft, "1 段目（文字の無い断片）は塗らない");
        assertTrue(greenRight > 0, "2 段目の文字の形に背景が見える");
    }

    /** 文字の形に見える背景は、その色の字を直に描いたものと画素まで同じ（ブロックの箱）。 */
    @Test
    void theRevealedBackgroundMatchesTextOfThatColor() {
        int[] clip = render("<div style='font-size:40px;background-color:green;" + CLIP + "'>Clip text</div>");
        int[] ref = render("<div style='font-size:40px;color:green'>Clip text</div>");
        assertEquals(0, differing(clip, ref), "縁の被覆率と丸めが直に描いた字と同じ");
        assertTrue(count(clip, GREEN) > 100, "字が描かれる");
    }

    /** 色と画像の両方を文字の形で切る箱は、2 つを 1 枚の層に重ねてから 1 度だけ切る（別々に切ると字の縁が濃くなる。BX-399C）。 */
    @Test
    void aColorAndAnImageAreCutOnce() {
        int[] both = render("<div style='font-size:40px;background:linear-gradient(green,green) green;" + CLIP + "'>Clip text</div>");
        int[] ref = render("<div style='font-size:40px;color:green'>Clip text</div>");
        assertEquals(0, differing(both, ref), "字の縁を 2 度塗った");
    }

    /** 背景色が動く間も、動く色は文字の形にだけ現れる。 */
    @Test
    void aMovingColorStaysInsideTheText() {
        String html = "<style>html{background:#fff}html,body{margin:0}@keyframes k{from{background-color:#00f}to{background-color:#008000}}</style>"
                + "<div style='width:200px;height:100px;font-size:40px;background-color:#008000;animation:k 4s linear;" + CLIP + "'>Clip text</div>";
        try (StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK); SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.frame(1000, cpu, true);
            view.frame(3000, cpu, true);
            assertEquals(WHITE, cpu.pixmap().pixels()[90 * W + 190], "文字の無い所に動く色が出た");
            assertTrue(count(cpu.pixmap().pixels(), GREEN) == 0, "色が動いていない");
        }
    }

    /**
     * インラインの箱も、ずらして変形した祖先の下で同じ位置・同じ画素に描く（背景とマスクの文字が同じ親の錨・原点）。背景の領域は断片の枠の箱で、
     * そこからはみ出す字の部分は塗らない（枠の箱と字の形の交わり）ので、上下の padding で字を収める。
     */
    @Test
    void anInlineBoxUnderATransformMatchesTextOfThatColor() {
        String scaled = "<div style='margin:7px 0 0 13px;transform:scale(2);transform-origin:0 0'>";
        int[] clip = render(scaled + "<span style='font-size:20px;padding:6px 0;background-color:blue;" + CLIP + "'>Sharp</span></div>");
        int[] ref = render(scaled + "<span style='font-size:20px;padding:6px 0;color:blue'>Sharp</span></div>");
        assertEquals(0, differing(clip, ref));
        assertTrue(count(clip, BLUE) > 100, "字が描かれる");
    }

    /** グラデーションの層も文字の形で切り、切った層の下の色の層も同じ形（{@code background-clip} は最後の層の値が色に効く）。 */
    @Test
    void imageLayersAreClippedToo() {
        int[] px = render("<div style='width:200px;height:100px;font-size:40px;background:linear-gradient(blue, blue) text, red;color:transparent'>"
                + "X</div>");
        assertEquals(0xFFFF0000, px[50 * W + 150], "text でない色の層は箱いっぱい");
        int[] clipped = render("<div style='width:200px;height:100px;font-size:40px;background:linear-gradient(blue, blue);" + CLIP + "'>X</div>");
        assertEquals(WHITE, clipped[50 * W + 150], "文字の無い所にグラデーションは無い");
        assertTrue(count(clipped, BLUE) > 0, "文字の形にグラデーションが見える");
    }

    /** GPU の描画器も背景だけを文字の形で切り、同じ色の字を GPU で直に描いたものと同じ形になる（層とマスクの層を GPU が持つ）。 */
    @Test
    void theGpuRendererClipsTheBackgroundToTheText() {
        io.github.bulixengine.core.l4_paint.gpu.GpuRenderBackend gl;
        try {
            gl = io.github.bulixengine.core.l4_paint.gpu.GpuBackends.gl(W, H, 1f);
        } catch (Throwable t) {
            org.junit.jupiter.api.Assumptions.abort("OpenGL を使えない: " + t);
            return;
        }
        try {
            String head = "<html><head><style>html{background:#fff}html,body{margin:0}</style></head><body>";
            io.github.bulixengine.core.l5_host.view.SoftwareRendering.renderHtml(head + "<div style='position:relative;font-size:40px;height:120px;"
                    + "background-color:green;" + CLIP + "'>Clip<div style='position:absolute;left:150px;top:60px;width:40px;height:40px;"
                    + "background:blue;z-index:-1'></div></div></body></html>", W, H, 10_000L, gl);
            int[] clip = java.util.Arrays.copyOf(gl.pixmap().pixels(), W * H);
            io.github.bulixengine.core.l5_host.view.SoftwareRendering.renderHtml(head + "<div style='position:relative;font-size:40px;height:120px;"
                    + "color:green'>Clip<div style='position:absolute;left:150px;top:60px;width:40px;height:40px;background:blue;z-index:-1'>"
                    + "</div></div></body></html>", W, H, 10_000L, gl);
            int[] ref = java.util.Arrays.copyOf(gl.pixmap().pixels(), W * H);
            assertEquals(BLUE, clip[80 * W + 170] | 0xFF000000, "負の z-index の子は切らない");
            assertEquals(WHITE, clip[100 * W + 100] | 0xFF000000, "文字の無い所に箱の背景は無い");
            int far = 0;
            for (int i = 0; i < clip.length; i++) if (maxChannelDiff(clip[i], ref[i]) > 8) far++;
            assertEquals(0, far, "文字の形が直に描いた字と同じ");
        } finally {
            gl.close();
        }
    }

    private static int maxChannelDiff(int a, int b) {
        int d = 0;
        for (int s = 0; s < 24; s += 8) d = Math.max(d, Math.abs(((a >> s) & 0xFF) - ((b >> s) & 0xFF)));
        return d;
    }

    private static int[] render(String body) {
        String html = "<style>html{background:#fff}html,body{margin:0}</style>" + body;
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

    private static int differing(int[] a, int[] b) {
        int n = 0;
        for (int i = 0; i < a.length; i++) if (a[i] != b[i]) n++;
        return n;
    }
}
