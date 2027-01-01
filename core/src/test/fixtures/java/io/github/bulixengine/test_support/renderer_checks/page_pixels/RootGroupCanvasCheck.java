package io.github.bulixengine.test_support.renderer_checks.page_pixels;

import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.test_support.PixelDifference;

/**
 * BX-322 ②: 主の描画先は透明で消し、根のグループを描いた後に UA の塗りの色を下へ敷く（fx の段 mode 9）。mix-blend-mode の子は塗りの色と
 * 混ざらず、根へ直に重ねる backdrop-filter の背景には塗りの色が入る。CPU の画素は {@code RootGroupCanvasTest}。
 */
public final class RootGroupCanvasCheck {
    private static final int W = 320, H = 300, WHITE = 0xFFFFFFFF;
    private static final String BLEND = "<style>div{width:200px;height:200px}.green{background:rgba(0,160,0,0.5);mix-blend-mode:soft-light}"
            + ".blue{position:absolute;top:75px;left:75px;background:rgba(0,0,160,0.5)}</style><div class=blue></div><div class=green></div>";
    private static final String MOVER = "<p id=t style='position:absolute;left:230px;top:%dpx;margin:0;width:80px;height:30px;background:rgba(255,0,0,0.4)'></p>";

    private RootGroupCanvasCheck() { }

    /** 根のグループの {@code mix-blend-mode}。 */
    public static void blendModes(GpuUnderTest gpu) {
        assertMatches(gpu, BLEND);
    }

    /** 根へ直に重ねる {@code backdrop-filter}。 */
    public static void backdropFilter(GpuUnderTest gpu) {
        assertMatches(gpu, "<div style='position:absolute;left:50px;top:50px;width:100px;height:100px;backdrop-filter:invert(1)'></div>"
                + "<div style='position:absolute;left:180px;top:20px;width:60px;height:60px;background:rgba(0,0,255,0.5)'></div>");
    }

    /** 差分の描き直し（主の描画先は範囲の中だけ透明で消し、範囲の中へ塗りの色を敷く）の絵は、CPU で初めから描いた絵と同じ。 */
    public static void partialRepaint(GpuUnderTest gpu) {
        String before = page(BLEND + String.format(MOVER, 10)), after = page(BLEND + String.format(MOVER, 120));
        try (RenderBackend b = gpu.open(W, H, 1f).clearColor(WHITE); StandaloneHost v = new StandaloneHost(before, W, H, FontResolver.FALLBACK)) {
            v.frame(10_000L, b, true);
            ((HtmlElement) v.root().getNodeById("t")).setAttribute("style",
                    "position:absolute;left:230px;top:120px;margin:0;width:80px;height:30px;background:rgba(255,0,0,0.4)");
            v.frame(10_016L, b, true);
            Pixmap want = CpuParity.render(after, W, H, new SoftwareRenderBackend(W, H, 1f).clearColor(WHITE));
            PixelDifference.assertClose(b.pixmap(), want, 2, 24, gpu.name() + " の差分の描き直しと CPU");
        } catch (Exception e) {
            if (e instanceof RuntimeException r) throw r;
            throw new IllegalStateException(e);
        }
    }

    private static String page(String body) {
        return "<html><body style='margin:0'>" + body + "</body></html>";
    }

    /** 縁の丸めを除いて CPU と一致する。 */
    private static void assertMatches(GpuUnderTest gpu, String body) {
        CpuParity.assertSamePicture(gpu, page(body), W, H, WHITE, 2, 24);
    }
}
