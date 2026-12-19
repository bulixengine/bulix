package io.github.bulixengine.core.paint.gl.lwjgl;

import io.github.bulixengine.core.paint.RenderBackend;
import io.github.bulixengine.core.paint.gl.GlRenderBackend;
import io.github.bulixengine.core.paint.gpu.GpuApiKind;
import io.github.bulixengine.core.paint.gpu.GpuBackendProvider;
import io.github.bulixengine.core.paint.gpu.GpuDevice;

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

    /** エンジンの装置: 見せない根のコンテキスト（ビューの描画器はこれと物を共有するコンテキストで描く）。 */
    @Override
    public GpuDevice openDevice() {
        return new GlRootDevice();
    }

    @Override
    public RenderBackend create(Request r) {
        if (r.host() != null && r.host().api() != GpuApiKind.GL) {
            throw new IllegalArgumentException("GL 実装へ " + r.host().api() + " のホストデバイスは渡せない");
        }
        if (r.host() == null && r.shared() != null && !(r.shared() instanceof GlRootDevice)) {
            throw new IllegalArgumentException("GL 実装へ " + r.shared().api() + " の装置は渡せない");
        }
        GlRenderBackend b = r.host() != null
                ? LwjglGl.sharedWith(r.host().window(), r.widthCss(), r.heightCss(), r.devicePixelRatio())
                : r.shared() instanceof GlRootDevice root
                ? LwjglGl.sharedWith(root.window(), r.widthCss(), r.heightCss(), r.devicePixelRatio())
                : LwjglGl.backend(r.widthCss(), r.heightCss(), r.devicePixelRatio());
        return b.fonts(r.fonts()).images(r.images());
    }

    @Override
    public long colorTexture(RenderBackend backend) {
        return ((GlRenderBackend) backend).colorTexture();
    }
}
