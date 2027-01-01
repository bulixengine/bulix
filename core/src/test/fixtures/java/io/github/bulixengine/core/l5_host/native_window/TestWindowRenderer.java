package io.github.bulixengine.core.l5_host.native_window;

import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.spi.window.PresentTarget;

/**
 * 窓の系の試験の描画器（BX-365A）: 窓の描画先 {@link PresentTarget} に、{@link WindowedView} と同じエンジンの描画器
 * （{@link WindowRenderer}）を載せる。ビューを通さずに窓を開く試験が、描いて出す・大きさを変えるのに使う。
 */
public final class TestWindowRenderer implements AutoCloseable {
    private final WindowRenderer renderer;

    private TestWindowRenderer(WindowRenderer renderer) {
        this.renderer = renderer;
    }

    /** {@code target} に {@code cssW × cssH} CSS px・倍率 {@code scale}・白の地の描画器を載せる。 */
    public static TestWindowRenderer open(PresentTarget target, int cssW, int cssH, float scale) {
        return new TestWindowRenderer(new WindowRenderer(target, cssW, cssH, scale, 0xFFFFFFFF, null, null));
    }

    /** GPU の用意が片付いたか（{@code WindowedView#settled}）。 */
    public static boolean settled(WindowedView win) {
        return win.settled();
    }

    /** 今 GPU で描いているか。 */
    public static boolean onGpu(WindowedView win) {
        return win.onGpu();
    }

    /** 窓のビュー {@code view} が窓の描画先に載せた描画器（描いた画素を読む）。 */
    public static RenderBackend backendOf(WindowedView view) {
        return view.renderer().backend();
    }

    public RenderBackend backend() {
        return renderer.backend();
    }

    public void resize(int cssW, int cssH, float scale) {
        renderer.resize(cssW, cssH, scale);
    }

    public void present() {
        renderer.present();
    }

    @Override
    public void close() {
        renderer.close();
    }
}
