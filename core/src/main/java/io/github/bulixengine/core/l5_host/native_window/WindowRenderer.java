package io.github.bulixengine.core.l5_host.native_window;

import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.platform.window.PresentTarget;

/**
 * 窓の描画先（{@link PresentTarget}。装置の契約）にエンジンの描画器を載せる（BX-365A。前は窓の実装が描画器を作って持っていた）。
 * GPU の描画先は窓の面の上に {@link GpuRenderBackend} を作り、CPU の描画先は {@link SoftwareRenderBackend} で描いて画素を窓へ写す。大きさと倍率の
 * 変更は、どちらもその描画器へ渡す（BX-403）。窓を開いたスレッドだけが触る。
 */
final class WindowRenderer implements AutoCloseable {
    private final PresentTarget target;
    private final RenderBackend backend;
    private int cssW, cssH;
    private float scale;

    /**
     * {@code target} に {@code cssW × cssH} CSS px・倍率 {@code scale} の描画器を作る。{@code images}・{@code fonts} は {@code null} なら描画器の既定
     * （公開の {@code View} を窓に出すときはビューの書体。BX-365I）。
     */
    WindowRenderer(PresentTarget target, int cssW, int cssH, float scale, int clearColor, ImageProvider images, FontResolver fonts) {
        if (!(scale > 0f)) throw new IllegalArgumentException("scale must be > 0");
        this.target = target;
        this.cssW = cssW;
        this.cssH = cssH;
        this.scale = scale;
        if (target.kind() == PresentTarget.Kind.GPU) {
            GpuRenderBackend gpu = GpuBackends.renderer(target.surface(), cssW, cssH, scale).clearColor(clearColor);
            if (images != null) gpu.resources().images(images);
            if (fonts != null) gpu.fonts(fonts);
            backend = gpu;
        } else {
            SoftwareRenderBackend cpu = new SoftwareRenderBackend(cssW, cssH, scale).clearColor(clearColor);
            if (images != null) cpu.images(images);
            if (fonts != null) cpu.fonts(fonts);
            backend = cpu;
        }
    }

    RenderBackend backend() {
        return backend;
    }

    /** 描画先を {@code w × h} CSS px・倍率 {@code s} にする（同じなら何もしない。窓の面は提示のときに窓の大きさへ合わせる）。 */
    void resize(int w, int h, float s) {
        if (w == cssW && h == cssH && s == scale) return;
        if (!(s > 0f)) throw new IllegalArgumentException("scale must be > 0");
        backend.resize(w, h, s);
        cssW = w;
        cssH = h;
        scale = s;
    }

    /** 最後に描いたフレームを窓へ出す。 */
    void present() {
        if (backend instanceof GpuRenderBackend gpu) {
            gpu.present();
            return;
        }
        Pixmap pm = backend.pixmap();
        target.blit(pm.pixels(), pm.width(), pm.height());
    }

    /** 描画器を閉じる（GPU なら窓の面も。窓と描画先は窓が閉じる）。2 度目からは何もしない。 */
    @Override
    public void close() {
        backend.close();
    }
}
