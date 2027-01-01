package io.github.bulixengine.desktop.win32;

import io.github.bulixengine.spi.gpu.GpuSurface;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.spi.window.GpuUpgrade;
import io.github.bulixengine.spi.window.PlatformWindow;

import java.util.function.Consumer;

/**
 * CPU で描いている Win32 の窓を、開いたまま WGL で描くように替える（BX-407C）。コンテキストと GL の物は、用意のスレッドが自分の見えない窓の DC に
 * 作る: 見せる窓の DC には、つなぐときに窓のスレッドが触るだけ。見えない窓は用意のスレッドのもので、ほかのスレッドの窓への送信が起きない。
 *
 * <p>見せる窓の画素の形は、つなぐときに初めて決める。決めた後に GDI で写した画素は出るとは限らないので、つないだ窓は GPU だけが描く。画面には、
 * 最初の {@code SwapBuffers} まで、GDI で写した最後の画素が残る。</p>
 */
final class Win32GlUpgrade implements GpuUpgrade {
    private final Win32Handles handles;
    /** 用意した描画先（用意のスレッドが書き、渡した後に窓のスレッドが読む）。 */
    private Win32GlTarget target;

    Win32GlUpgrade(Win32Handles handles) {
        this.handles = handles;
    }

    @Override
    public void prepare(Consumer<? super GpuSurface> use) {
        try (OwnedResources mine = new OwnedResources()) {
            Win32Frame.awareThread(); // 見せる窓と同じ、画面ごとの倍率の扱い
            long hidden = handles.createHiddenWindow();
            if (hidden == 0L) throw new IllegalStateException("GL を用意する窓を作れない");
            mine.own(() -> handles.destroyWindow(hidden));
            long dc = handles.getDC(hidden);
            if (dc == 0L) throw new IllegalStateException("GL を用意する窓の DC を取れない");
            mine.own(() -> handles.releaseDC(hidden, dc));
            target = Win32GlTarget.later(handles, dc);
            use.accept(target.surface());
        }
    }

    @Override
    public void attach(PlatformWindow on) {
        Win32Window window = (Win32Window) on;
        OwnedResources undo = new OwnedResources();
        undo.own(Win32GlTarget.backToCurrent(handles));
        try {
            target.platform().moveTo(window);
        } catch (RuntimeException | Error e) {
            undo.closeAfter(e);
            throw e;
        }
        window.drawnBy(target);
    }
}
