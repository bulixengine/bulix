package com.nishiyu.enderframelib.core.paint.gl.lwjgl;

import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.gl.GlRenderBackend;
import com.nishiyu.enderframelib.core.paint.gpu.GpuApiKind;
import com.nishiyu.enderframelib.core.paint.gpu.GpuBackendProvider;

/** OpenGL 3.2 Core の {@link GpuBackendProvider} の LWJGL 版（{@code META-INF/services} に登録。計画書 §3.8 M6c ③）。 */
public final class LwjglGlBackendProvider implements GpuBackendProvider {
    @Override public String id() { return "gl"; }
    @Override public GpuApiKind api() { return GpuApiKind.GL; }
    @Override public int priority() { return 10; }

    @Override
    public boolean available() {
        try {
            Class.forName("org.lwjgl.opengl.GL", false, LwjglGlBackendProvider.class.getClassLoader());
            Class.forName("org.lwjgl.glfw.GLFW", false, LwjglGlBackendProvider.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    @Override
    public RenderBackend create(Request r) {
        if (r.host() != null && r.host().api() != GpuApiKind.GL) {
            throw new IllegalArgumentException("GL 実装へ " + r.host().api() + " のホストデバイスは渡せない");
        }
        GlRenderBackend b = r.host() != null
                ? LwjglGl.sharedWith(r.host().window(), r.widthCss(), r.heightCss(), r.devicePixelRatio())
                : LwjglGl.backend(r.widthCss(), r.heightCss(), r.devicePixelRatio());
        return b.fonts(r.fonts()).images(r.images());
    }

    @Override
    public long colorTexture(RenderBackend backend) {
        return ((GlRenderBackend) backend).colorTexture();
    }
}
