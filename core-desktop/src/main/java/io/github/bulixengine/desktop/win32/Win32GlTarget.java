package io.github.bulixengine.desktop.win32;

import io.github.bulixengine.gl.GlSurface;
import io.github.bulixengine.spi.gpu.GpuSurface;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.spi.window.PresentTarget;

/**
 * Win32 の窓の WGL の面（BX-259 ④）: 窓の DC に OpenGL のコンテキストを作り、その上の GL の面をエンジンへ渡す（BX-365A: 描画器は
 * エンジンが面の上に組む）。窓は {@link Win32Window} が消す。
 */
final class Win32GlTarget implements PresentTarget {
    private final WglPlatform platform;
    private final GlSurface surface;

    private Win32GlTarget(WglPlatform platform, GlSurface surface) {
        this.platform = platform;
        this.surface = surface;
    }

    static PresentTarget open(Win32Window window) {
        OwnedResources undo = new OwnedResources();
        undo.own(backToCurrent(window.handles()));
        try {
            WglPlatform platform = new WglPlatform(window);
            return new Win32GlTarget(platform, new GlSurface(platform)); // 面が platform の持ち主（作れなければ消す）
        } catch (RuntimeException | Error e) {
            undo.closeAfter(e);
            throw e;
        }
    }

    /**
     * まだ窓につながない描画先（BX-407C）: 見えない窓の DC {@code hidden} にコンテキストを作る。窓には {@link WglPlatform#moveTo} でつなぐ。DC は、
     * これを閉じるか窓につないだ後に返すこと。
     */
    static Win32GlTarget later(Win32Handles handles, long hidden) {
        WglPlatform platform = new WglPlatform(handles, hidden);
        return new Win32GlTarget(platform, new GlSurface(platform));
    }

    /** 今のスレッドの GL のコンテキストへ戻す手順（窓につなぎ損ねたときに使う）。 */
    static AutoCloseable backToCurrent(Win32Handles handles) {
        long dc = handles.currentDC(), context = handles.currentContext();
        return () -> {
            if (!handles.makeCurrent(dc, context)) throw new IllegalStateException("前の GL のコンテキストへ戻せない");
        };
    }

    WglPlatform platform() {
        return platform;
    }

    @Override
    public Kind kind() {
        return Kind.GPU;
    }

    @Override
    public GpuSurface surface() {
        return surface;
    }

    @Override
    public void close() {
        surface.close(); // GL の物・コンテキストを消し、窓の DC を返す（描画器が先に閉じていれば何もしない）
    }
}
