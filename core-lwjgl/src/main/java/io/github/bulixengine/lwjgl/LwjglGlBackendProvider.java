package io.github.bulixengine.lwjgl;

import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.platform.gpu.HostGpu;
import io.github.bulixengine.platform.gpu.GpuBackendProvider;
import io.github.bulixengine.platform.gpu.GpuContext;
import io.github.bulixengine.platform.gpu.GpuSurface;

/**
 * OpenGL 3.2 core（LWJGL）の {@link GpuBackendProvider}（{@code META-INF/services} に登録）。エンジンの文脈は見せない根の窓の
 * コンテキスト（{@link GlRootDevice}）で、面はそれとコンテキストを共有する（BX-362C・BX-365A）。ホストが場所を貸すときは、根の窓も自前の
 * コンテキストも作らず、ホストのコンテキストの中で描く（{@link HostContext}。BX-398）。
 */
public final class LwjglGlBackendProvider implements GpuBackendProvider {
    @Override public String id() { return "gl"; }
    @Override public GpuApi api() { return GpuApi.GL; }
    @Override public int priority() { return 20; } // 大きいほど先: AUTO は GL を先に試す

    @Override
    public boolean available() {
        return lwjglReadable();
    }

    /** ホストのコンテキストの中で描くだけなら、GLFW は要らない。 */
    @Override
    public boolean availableOnHost() {
        return readable("org.lwjgl.opengl.GL");
    }

    /**
     * LWJGL の GL と GLFW をこのモジュールから使えるか（BX-367E）。LWJGL は {@code requires static} なので、無い層（Minecraft の
     * 専用サーバー）や、モジュールパスで解決の根に入っていないときは使えない。GLFW の窓の系も同じ判定を使う。
     */
    static boolean lwjglReadable() {
        return readable("org.lwjgl.opengl.GL") && readable("org.lwjgl.glfw.GLFW");
    }

    private static boolean readable(String name) {
        try {
            Class<?> type = Class.forName(name, false, LwjglGlBackendProvider.class.getClassLoader());
            return LwjglGlBackendProvider.class.getModule().canRead(type.getModule());
        } catch (ClassNotFoundException | LinkageError e) {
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
        if (r.host() instanceof HostGpu.OpenGl g) return LwjglGl.borrowed(g.turn());
        if (r.shared() instanceof GlRootDevice root) return LwjglGl.sharedWith(root, r.pixelWidth(), r.pixelHeight());
        return LwjglGl.offscreen(r.pixelWidth(), r.pixelHeight());
    }
}
