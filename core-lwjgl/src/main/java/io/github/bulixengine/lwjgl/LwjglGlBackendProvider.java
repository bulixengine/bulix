package io.github.bulixengine.lwjgl;

import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.platform.HostGpu;
import io.github.bulixengine.platform.gpu.GpuBackendProvider;
import io.github.bulixengine.platform.gpu.GpuContext;
import io.github.bulixengine.platform.gpu.GpuSurface;

/**
 * OpenGL 3.2 core（LWJGL）の {@link GpuBackendProvider}（{@code META-INF/services} に登録）。エンジンの文脈は見せない根の窓の
 * コンテキスト（{@link GlRootDevice}）で、面はそれかホストの GLFW の窓とコンテキストを共有する（M6f-4C・M6f-7A）。
 */
public final class LwjglGlBackendProvider implements GpuBackendProvider {
    @Override public String id() { return "gl"; }
    @Override public GpuApi api() { return GpuApi.GL; }
    @Override public int priority() { return 20; } // 大きいほど先: AUTO は GL を先に試す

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
    public GpuContext openContext() {
        return new GlRootDevice();
    }

    @Override
    public GpuSurface openSurface(SurfaceRequest r) {
        if (r.host() != null && !(r.host() instanceof HostGpu.OpenGl)) {
            throw new IllegalArgumentException("GL 実装へ " + r.host().api() + " のホストデバイスは渡せない");
        }
        if (r.host() == null && r.shared() != null && !(r.shared() instanceof GlRootDevice)) {
            throw new IllegalArgumentException("GL 実装へ " + r.shared().api() + " の装置は渡せない");
        }
        if (r.host() instanceof HostGpu.OpenGl g) return LwjglGl.sharedWith(g.window(), r.pixelWidth(), r.pixelHeight());
        if (r.shared() instanceof GlRootDevice root) return LwjglGl.sharedWith(root.window(), r.pixelWidth(), r.pixelHeight());
        return LwjglGl.offscreen(r.pixelWidth(), r.pixelHeight());
    }
}
