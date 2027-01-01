package io.github.bulixengine.whole_page.images_and_media;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * CSS Backgrounds 3 §2.11.1・§2.11.2: 根の要素の背景（無ければ body から伝えた背景）はキャンバスの全面に描き、画像の大きさと位置は根の要素の
 * 箱で決める（BX-323B ②）。以前は色だけをキャンバスへ伝え、画像は持ち主の箱（body なら body）の中に、その箱を基準に描いていた
 * （WPT {@code background-root-*}・{@code transform-background-005} の参照）。
 */
class CanvasBackgroundImageTest {
    private static final int W = 200, H = 120;
    private static final int LIME = 0xFF00FF00, BLUE = 0xFF0000FF, CLEAR = 0;
    /** 透明のキャンバス（単体のビューの既定）に半透明の青を 1 度（画素は乗算済みのアルファ）。 */
    private static final int HALF_BLUE = 0x80000080;

    @Test
    void rootImagesRepeatOverTheWholeCanvas() {
        int[] px = render("<html style='background:linear-gradient(lime,lime) 0 0/20px 20px'><body></body></html>");
        assertNear(LIME, px[100 * W + 150], "根の箱（高さ 16px）の外のキャンバスにも敷く");
        assertNear(LIME, px[3 * W + 3], "根の箱の中も");
    }

    @Test
    void bodyImagesArePositionedFromTheRootElementBox() {
        // body の背景は根へ伝わり、位置の基準は body（8px の余白の内側・高さ 0）でなく根の要素の余白の箱（左上 0,0）
        int[] px = render("<html><body style='background:linear-gradient(lime,lime) no-repeat 50px 60px/10px 10px'></body></html>");
        assertNear(LIME, px[61 * W + 51], "根の箱から 50px・60px");
        assertNear(CLEAR, px[67 * W + 67], "body の箱から数えた位置（58px・68px から）には描かない");
    }

    @Test
    void rootBorderPaintsAboveTheCanvasImage() {
        int[] px = render("<html style='margin:20px;border:10px solid blue;background:linear-gradient(lime,lime)'><body style='margin:0;height:30px'></body></html>");
        assertNear(LIME, px[5 * W + 5], "根の余白（マージン）の所もキャンバス");
        assertNear(BLUE, px[25 * W + 25], "根の枠線は画像の上");
        assertNear(LIME, px[110 * W + 100], "根の箱の下");
    }

    @Test
    void theOwnerBoxDoesNotPaintThePropagatedImageAgain() {
        int[] px = render("<html><body style='margin:0;height:50px;background-image:linear-gradient(rgba(0,0,255,.5),rgba(0,0,255,.5))'></body></html>");
        assertNear(HALF_BLUE, px[20 * W + 20], "半透明の青を 1 度だけ（2 度なら濃くなる）");
        assertNear(HALF_BLUE, px[100 * W + 20], "body の箱の外も");
    }

    @Test
    void rootEffectsApplyToTheCanvasImages() {
        // 根の要素のフィルターは根のグループ（キャンバスの背景を含む）に掛かる（Compositing 1 §3.3。WPT hidpi-invert-filter-background）
        int[] px = render("<html style='filter:invert(100%)'><body style='margin:0;height:30px;background-image:linear-gradient(blue,blue)'></body></html>");
        assertNear(0xFFFFFF00, px[10 * W + 10], "根の箱の中: 青を反転した黄");
        assertNear(0xFFFFFF00, px[100 * W + 150], "根の箱の外のキャンバスも");
    }

    @Test
    void canvasTilesCoverTheViewportNotTheWholeDocument() {
        // 1 フレームの費用を文書の長さに比例させない（決定 Y）: 敷く項目はビューポートの分だけ
        String html = "<html style='background:linear-gradient(lime,lime) 0 0/10px 10px'><body style='margin:0;height:%dpx'></body></html>";
        assertEquals(canvasTiles(String.format(html, 200)), canvasTiles(String.format(html, 20000)));
    }

    private static long canvasTiles(String html) {
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.frame(1000, cpu, true);
            return io.github.bulixengine.test_support.page_samples.TestItems.drawn(view.ui().commitFrame(null, null, 1000)).stream()
                    .filter(i -> i.id().contains("_bgl")).count();
        } finally {
            view.close();
        }
    }

    @Test
    void partialRepaintFollowsTheRootBoxThatPositionsTheImage() {
        // 画像の下端は根の箱の下端から 30px 下（根の箱の外）。根の箱だけを描き直すと、前の画像が残り新しい画像が出ない
        String before = "<html style='background:linear-gradient(lime,lime) no-repeat 100px calc(100% + 30px)/10px 10px'><body style='margin:0'>"
                + "<div id='d' style='height:20px'></div></body></html>";
        StandaloneHost view = new StandaloneHost(before, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.frame(1000, cpu, true);
            assertNear(LIME, cpu.pixmap().pixels()[45 * W + 105], "前の位置（20 − 10 + 30px から 10px）");
            view.ui().document().root.getElementById("d").setAttribute("style", "height:40px");
            view.frame(1016, cpu, false);
            int[] partial = java.util.Arrays.copyOf(cpu.pixmap().pixels(), W * H);
            int[] fresh = render(before.replace("height:20px", "height:40px"));
            assertNear(CLEAR, partial[45 * W + 105], "前の画像を消す");
            assertNear(LIME, partial[65 * W + 105], "根の箱が伸びた分だけ下（40 − 10 + 30px から）");
            for (int i = 0; i < W * H; i++) assertNear(fresh[i], partial[i], "全面で描き直した絵と同じ: " + (i % W) + "," + (i / W));
        } finally {
            view.close();
        }
    }

    private static int[] render(String html) {
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.frame(1000, cpu, true);
            return java.util.Arrays.copyOf(cpu.pixmap().pixels(), W * H);
        } finally {
            view.close();
        }
    }

    private static void assertNear(int expected, int actual, String what) {
        for (int sh = 0; sh < 32; sh += 8) {
            int e = (expected >>> sh) & 0xFF, a = (actual >>> sh) & 0xFF;
            if (Math.abs(e - a) > 3) assertEquals(Integer.toHexString(expected), Integer.toHexString(actual), what);
        }
    }
}
