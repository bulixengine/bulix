package com.nishiyu.enderframelib.desktop.win32;

import com.nishiyu.enderframelib.common.PresentTarget;
import com.nishiyu.enderframelib.common.WindowSpec;
import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.gl.GlRenderBackend;

/**
 * Win32 の窓の GPU の描画先（計画書 §3.8 M6c ③）: 窓の DC に作った WGL のコンテキスト（{@link WglPlatform}）の上の GL の描画器
 * {@link GlRenderBackend} で窓の面へ直に描き、{@code SwapBuffers} で出す。LWJGL を使わない。窓と一緒に閉じる。
 */
final class Win32GlTarget implements PresentTarget {
    private final WglPlatform platform;
    private final GlRenderBackend gl;

    private Win32GlTarget(WglPlatform platform, GlRenderBackend gl) {
        this.platform = platform;
        this.gl = gl;
    }

    /** {@code window}（中は {@code cssW × cssH} CSS px・倍率 {@code scale}）に GL の描画先を作る。作れなければ投げる（作りかけの物は消す）。 */
    static PresentTarget open(Win32Window window, WindowSpec spec, int cssW, int cssH, float scale) {
        WglPlatform platform = new WglPlatform(window);
        GlRenderBackend gl = new GlRenderBackend(platform, cssW, cssH, scale);
        gl.clearColor(spec.clearColor());
        if (spec.images() != null) gl.images(spec.images());
        return new Win32GlTarget(platform, gl);
    }

    /** 窓の WGL のコンテキスト（試験と診断用）。 */
    WglPlatform platform() {
        return platform;
    }

    @Override
    public Kind kind() {
        return Kind.GPU;
    }

    @Override
    public RenderBackend backend() {
        return gl;
    }

    @Override
    public void resize(int cssW, int cssH, float scale) {
        gl.resize(cssW, cssH, scale);
    }

    @Override
    public void present() {
        gl.present();
    }

    @Override
    public void close() {
        gl.close(); // GL の物・コンテキストを消し、窓の DC を返す（窓は Win32Window が消す）
    }
}
