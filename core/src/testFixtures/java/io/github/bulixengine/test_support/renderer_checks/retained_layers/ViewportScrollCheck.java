package io.github.bulixengine.test_support.renderer_checks.retained_layers;

import static io.github.bulixengine.test_support.renderer_checks.retained_layers.ViewportScrollScenes.H;
import static io.github.bulixengine.test_support.renderer_checks.retained_layers.ViewportScrollScenes.W;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.test_support.PixelDifference;
import io.github.bulixengine.test_support.RendererMaker;

import java.util.List;

/** BX-356: 文書全体（ビューポート）のスクロールの場面（{@link ViewportScrollScenes}）。CPU は {@code ViewportScrollTest}。 */
public final class ViewportScrollCheck {
    private static final float[] PLACES = {0f, 333f, 1234f, 99_999f};

    private ViewportScrollCheck() { }

    /** 範囲の鋏で描いた画素が毎フレーム全面で描いた画素と一致し、中身の層を保つ文書（BX-356 ④）のスクロールは全面にしない。 */
    public static void partialRepaint(GpuUnderTest gpu) {
        int rounding = gpu.rounding();
        for (float dpr : new float[]{1f, 1.5f}) {
            PartialRepaintCheck.script(ViewportScrollScenes.html(), W, H, dpr, ViewportScrollScenes.steps(), gpu::open, rounding);
            List<String> full = PartialRepaintCheck.script(ViewportScrollScenes.retainedHtml(), W, H, dpr, ViewportScrollScenes.steps(), gpu::open, rounding);
            assertEquals(List.of(), full, "dpr " + dpr + ": 中身の層を保つ文書のスクロールは全面にしない");
        }
    }

    /** スクロールした位置の絵が CPU と同じ（固定の帯は留まり、sticky の見出しは貼り付き、絶対配置の箱は流れる）。 */
    public static void sameAsTheCpu(GpuUnderTest gpu) {
        for (float y : PLACES) {
            Pixmap got = samePicture(gpu::open, SoftwareRenderBackend::new, ViewportScrollScenes.html(), y, gpu.name() + " と CPU");
            assertEquals(0x222222, got.get(5, H - 5) & 0xFFFFFF, "固定の帯は下に留まる: " + y);
            samePicture(gpu::open, SoftwareRenderBackend::new, ViewportScrollScenes.retainedHtml(), y, gpu.name() + " と CPU");
        }
    }

    /** スクロールした位置の絵が、もう 1 つの GPU の描画器と同じ。 */
    public static void sameAs(GpuUnderTest gpu, GpuUnderTest other) {
        for (float y : PLACES) {
            for (String html : List.of(ViewportScrollScenes.html(), ViewportScrollScenes.retainedHtml())) samePicture(gpu::open, other::open, html, y, gpu.name() + " と " + other.name());
        }
    }

    private static Pixmap samePicture(RendererMaker got, RendererMaker want, String html, float scrollY, String who) {
        Pixmap a = render(html, scrollY, got);
        PixelDifference.assertClose(a, render(html, scrollY, want), 8, 0, "scrollY=" + scrollY + " の " + who);
        return a;
    }

    private static Pixmap render(String html, float scrollY, RendererMaker maker) {
        try (RenderBackend be = maker.make(W, H, 1f); StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            v.frame(10_000L, be, true);
            v.document().getDefaultView().scrollTo(0, scrollY);
            v.frame(10_016L, be, true);
            return be.pixmap().copy();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
