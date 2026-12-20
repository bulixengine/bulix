package io.github.bulixengine.desktop.win32;

import io.github.bulixengine.gl.GlSurface;
import io.github.bulixengine.platform.gpu.GpuSurface;
import io.github.bulixengine.platform.window.PresentTarget;

/**
 * Win32 の窓の WGL の面（M6c ④）: 窓の DC に OpenGL のコンテキストを作り、その上の GL の面をエンジンへ渡す（M6f-7A: 描画器は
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
        WglPlatform platform = new WglPlatform(window);
        try {
            return new Win32GlTarget(platform, new GlSurface(platform));
        } catch (RuntimeException | Error e) {
            platform.close();
            throw e;
        }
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
