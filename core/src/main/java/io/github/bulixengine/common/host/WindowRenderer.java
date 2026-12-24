package io.github.bulixengine.common.host;

import io.github.bulixengine.core.paint.RenderBackend;
import io.github.bulixengine.core.paint.gpu.GpuBackends;
import io.github.bulixengine.core.paint.gpu.GpuRenderBackend;
import io.github.bulixengine.core.paint.resource.ImageProvider;
import io.github.bulixengine.core.paint.software.SoftwareRenderBackend;
import io.github.bulixengine.core.raster.Pixmap;
import io.github.bulixengine.core.text.model.FontResolver;
import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.window.PresentTarget;

/**
 * 窓の描画先（{@link PresentTarget}。装置の契約）にエンジンの描画器を載せる（M6f-7A。前は窓の実装が描画器を作って持っていた）。
 * GPU の描画先は窓の面の上に {@link GpuRenderBackend} を作り、大きさの変更はその描画器へ渡す。CPU の描画先は
 * {@link SoftwareRenderBackend} で描いて画素を窓へ写し、大きさか倍率が変わったら描画器を作り直す。窓を開いたスレッドだけが触る。
 */
final class WindowRenderer implements AutoCloseable {
    private final PresentTarget target;
    private final int clearColor;
    private final ImageProvider images;
    /** 書体の解決（{@code null} なら描画器の既定。公開の {@code View} を窓に出すときはビューの書体。M6f-7W）。 */
    private final FontResolver fonts;
    /** 今の描画器（作り直す途中だけ、前のものと 2 つ）。 */
    private final OwnedResources mine = new OwnedResources();
    private RenderBackend backend;
    private int cssW, cssH;
    private float scale;

    /** {@code target} に {@code cssW × cssH} CSS px・倍率 {@code scale} の描画器を作る（{@code images}・{@code fonts} は {@code null} 可）。 */
    WindowRenderer(PresentTarget target, int cssW, int cssH, float scale, int clearColor, ImageProvider images, FontResolver fonts) {
        this.target = target;
        this.clearColor = clearColor;
        this.images = images;
        this.fonts = fonts;
        try {
            use(cssW, cssH, scale);
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
    }

    /** {@code w × h} CSS px・倍率 {@code s} の描画器を作って今のものにし、前のものを閉じる。作れなければ前のもののまま投げる。 */
    private void use(int w, int h, float s) {
        if (!(s > 0f)) throw new IllegalArgumentException("scale must be > 0");
        RenderBackend old = backend;
        backend = target.kind() == PresentTarget.Kind.GPU ? gpu(w, h, s) : cpu(w, h, s);
        sized(w, h, s);
        mine.release(old);
    }

    private void sized(int w, int h, float s) {
        cssW = w;
        cssH = h;
        scale = s;
    }

    private RenderBackend gpu(int w, int h, float s) {
        GpuRenderBackend gpu = mine.own(GpuBackends.renderer(target.surface(), w, h, s)).clearColor(clearColor);
        if (images != null) gpu.resources().images(images);
        if (fonts != null) gpu.fonts(fonts);
        return gpu;
    }

    private RenderBackend cpu(int w, int h, float s) {
        SoftwareRenderBackend cpu = mine.own(new SoftwareRenderBackend(w, h, s)).clearColor(clearColor);
        if (images != null) cpu.images(images);
        if (fonts != null) cpu.fonts(fonts);
        return cpu;
    }

    /** 今の描画器（{@link #resize} で作り直すことがあるので、描くたびに読む）。 */
    RenderBackend backend() {
        return backend;
    }

    /** 描画先を {@code w × h} CSS px・倍率 {@code s} にする（同じなら何もしない）。 */
    void resize(int w, int h, float s) {
        if (w == cssW && h == cssH && s == scale) return;
        if (backend instanceof GpuRenderBackend gpu) {
            gpu.resize(w, h, s); // 窓の面は提示のときに窓の大きさへ合わせる
            sized(w, h, s);
            return;
        }
        use(w, h, s);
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
        mine.close();
    }
}
