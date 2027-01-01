package io.github.bulixengine.test_support.renderer_checks.page_pixels;

import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.test_support.PixelDifference;

/** 1 枚の頁を GPU と CPU の描画器で描いて比べる手順。 */
public final class CpuParity {
    private CpuParity() { }

    /** {@code html} の最初のフレームが CPU と同じ絵（{@code allowed} を超えて違う画素は {@code pixels} 個まで）。{@code clear} は頁の下の色。 */
    public static void assertSamePicture(GpuUnderTest gpu, String html, int w, int h, int clear, int allowed, int pixels) {
        Pixmap got = render(html, w, h, gpu.open(w, h, 1f).clearColor(clear));
        PixelDifference.assertClose(got, render(html, w, h, new SoftwareRenderBackend(w, h, 1f).clearColor(clear)), allowed, pixels, gpu.name() + " と CPU（" + html + "）");
    }

    /** {@code html} の最初のフレームの画素（描画器はここで閉じる）。 */
    public static Pixmap render(String html, int w, int h, RenderBackend backend) {
        try (backend; StandaloneHost v = new StandaloneHost(html, w, h, FontResolver.FALLBACK)) {
            v.frame(10_000L, backend, true);
            return backend.pixmap().copy();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
