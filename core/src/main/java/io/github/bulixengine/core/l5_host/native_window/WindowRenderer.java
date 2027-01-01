package io.github.bulixengine.core.l5_host.native_window;

import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.spi.window.PresentTarget;
import org.jetbrains.annotations.Nullable;

import java.util.function.BooleanSupplier;

/**
 * 窓の描画先（{@link PresentTarget}。装置の契約）にエンジンの描画器を載せる（BX-365A。前は窓の実装が描画器を作って持っていた）。
 * GPU の描画先は窓の面の上に {@link GpuRenderBackend} を作り、CPU の描画先は {@link SoftwareRenderBackend} で描いて画素を窓へ写す。大きさと倍率の
 * 変更は、どちらもその描画器へ渡す（BX-403）。CPU で描き始めた窓は、別のスレッドが用意した GPU の描画器へ 1 度だけ替えられる（{@link #switchTo}。
 * BX-407C）。窓を開いたスレッドだけが触る。
 */
final class WindowRenderer implements AutoCloseable {
    private final PresentTarget target;
    private final int clearColor;
    private RenderBackend backend;
    private ImageProvider images;
    private FontResolver fonts;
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
        this.clearColor = clearColor;
        this.backend = target.kind() == PresentTarget.Kind.GPU ? GpuBackends.renderer(target.surface(), cssW, cssH, scale)
                : new SoftwareRenderBackend(cssW, cssH, scale);
        resources(images, fonts);
    }

    /** 描く中身の画像の読み方と書体（{@code null} なら描画器の既定）。窓より後に中身が出来たときも、ここで渡す（BX-407B）。 */
    void resources(ImageProvider images, FontResolver fonts) {
        this.images = images;
        this.fonts = fonts;
        equip();
    }

    private void equip() {
        if (backend instanceof GpuRenderBackend gpu) {
            gpu.clearColor(clearColor);
            if (images != null) gpu.resources().images(images);
            if (fonts != null) gpu.fonts(fonts);
        } else if (backend instanceof SoftwareRenderBackend cpu) {
            cpu.clearColor(clearColor);
            if (images != null) cpu.images(images);
            if (fonts != null) cpu.fonts(fonts);
        }
    }

    /**
     * 窓につないだ GPU の描画器 {@code gpu} に替え、前の描画器を閉じる（BX-407C）。持ち主になる。中身の画素はまだ無いので、呼び手が続けて 1 フレーム
     * 描いて出す（それまで画面には前の画素が残る）。
     */
    void switchTo(GpuRenderBackend gpu) {
        RenderBackend before = backend;
        backend = gpu;
        try (before) {
            equip();
            gpu.resize(cssW, cssH, scale); // 用意を始めた後に変わった大きさ（同じなら何もしない）
        }
    }

    /** CPU で描きかけたフレームを、{@code stop} が真になったらやめる（{@link SoftwareRenderBackend#giveUpWhen}。GPU の描画器では何もしない）。 */
    void giveUpWhen(@Nullable BooleanSupplier stop) {
        if (backend instanceof SoftwareRenderBackend cpu) cpu.giveUpWhen(stop);
    }

    /** 地の色だけを窓へ出す（中身がまだ無い窓。BX-407B）。 */
    void blank() {
        backend.render(RenderFrame.empty(0));
        present();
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
