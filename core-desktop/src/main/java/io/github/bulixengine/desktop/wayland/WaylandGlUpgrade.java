package io.github.bulixengine.desktop.wayland;

import io.github.bulixengine.desktop.wayland.native_calls.Egl;
import io.github.bulixengine.spi.gpu.GpuSurface;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.spi.window.GpuUpgrade;
import io.github.bulixengine.spi.window.PlatformWindow;

import java.util.function.Consumer;

/**
 * CPU で描いている Wayland の窓を、開いたまま EGL で描くように替える（BX-407C）。EGL の画面とコンテキストと GL の物は、用意のスレッドが面なしで作り、
 * 窓の面（{@code wl_surface}）に触るのは、つなぐときの窓のスレッドだけ。画面には、最初の {@code eglSwapBuffers} まで、{@code wl_shm} で渡した最後の
 * 画素が残る。
 */
final class WaylandGlUpgrade implements GpuUpgrade {
    private final WaylandWindowSystem system;
    /** 用意した描画先（用意のスレッドが書き、渡した後に窓のスレッドが読む）。 */
    private Egl egl;
    private WaylandGpuTarget target;

    WaylandGlUpgrade(WaylandWindowSystem system) {
        this.system = system;
    }

    @Override
    public void prepare(Consumer<? super GpuSurface> use) {
        egl = system.egl();
        target = WaylandGpuTarget.later(new EglPlatform(egl));
        use.accept(target.surface());
    }

    @Override
    public void attach(PlatformWindow on) {
        WaylandWindow window = (WaylandWindow) on;
        OwnedResources undo = new OwnedResources();
        undo.own(egl.backToCurrent());
        try {
            target.moveTo(window);
        } catch (RuntimeException | Error e) {
            undo.closeAfter(e);
            throw e;
        }
        window.drawnBy(target);
    }
}
