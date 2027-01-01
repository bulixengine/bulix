package io.github.bulixengine.desktop.wayland.native_calls;

import io.github.bulixengine.spi.lifetime.OwnedResources;

/**
 * Wayland の接続 1 つの EGL の画面（計画書 §3.8 BX-258 ③）: 窓の系の {@code wl_display} の {@code EGLDisplay} と OpenGL の窓の形
 * （{@code EGLConfig}）を持つ。{@code EGLDisplay} は接続ごとに 1 つで、{@code eglTerminate} はその上の全てのコンテキストを消すので、窓の系が
 * 持って全ての窓の後に閉じる（窓ごとのコンテキストと面は {@code EglPlatform}）。LWJGL を使わない。中身は変わらないので、後からつなぐコンテキストを
 * 作るスレッド（BX-407C）も使う（EGL の初期化の往復は、libwayland が別の列で受ける）。
 */
public final class Egl implements AutoCloseable {
    public final WaylandHandles handles;
    private final OwnedResources mine = new OwnedResources();
    /** 接続の {@code EGLDisplay} と、窓に描く OpenGL の形。 */
    public final long display, config;

    /** 接続 {@code wlDisplay} の EGL の画面を開いて初期化し、OpenGL の窓の形を選ぶ。使えなければ投げる（初期化した物は戻す）。 */
    public Egl(WaylandHandles handles, long wlDisplay) {
        this.handles = handles;
        try {
            long d = display = handles.eglDisplay(wlDisplay);
            if (d == 0L) throw new IllegalStateException("Wayland の EGL の画面を取れない: " + handles.eglError());
            if (!handles.eglInitialize(d)) throw new IllegalStateException("EGL を初期化できない: " + handles.eglError());
            mine.own(() -> handles.eglTerminate(d));
            config = handles.eglConfig(d);
            if (config == 0L) throw new IllegalStateException("EGL に OpenGL の窓の形が無い: " + handles.eglError());
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
    }

    /** 今の GL のコンテキストへ戻す手順（新しい窓を開き損ねたときに使う）。 */
    public AutoCloseable backToCurrent() {
        long context = handles.currentContext(), of = context == 0L ? display : handles.currentDisplay(), surface = handles.currentSurface();
        return () -> {
            if (!handles.makeCurrent(of, surface, context)) throw new IllegalStateException("前の GL のコンテキストへ戻せない: " + handles.eglError());
        };
    }

    /** EGL の画面を終える（その上のコンテキストと面は窓が先に消してある）。 */
    @Override
    public void close() {
        mine.close();
    }
}
