package io.github.bulixengine.core.paint.gl.lwjgl;

import io.github.bulixengine.core.paint.gpu.GpuApiKind;
import io.github.bulixengine.core.paint.gpu.GpuDevice;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryUtil;

/**
 * エンジンの GL の装置（M6f-4C）: 見せない 1×1 の窓のコンテキスト。ビューの描画器はこれと物（テクスチャ・バッファ・シェーダ）を
 * 共有するコンテキストを作って描き、この根のコンテキストでは描かない。エンジンが子のビューを閉じた後に {@link #close} する。
 */
final class GlRootDevice implements GpuDevice {

    private final GlfwGlPlatform root;

    GlRootDevice() {
        long prev = GLFW.glfwGetCurrentContext();
        GLCapabilities prevCaps = prev != MemoryUtil.NULL ? caps() : null;
        root = new GlfwGlPlatform(1, 1, 1f, false, "Bulix", MemoryUtil.NULL, false);
        GLFW.glfwMakeContextCurrent(prev); // 作ったスレッドの今のコンテキストを戻す（根では描かない）
        GL.setCapabilities(prevCaps);
    }

    /** 共有の根の窓（描画器が {@link LwjglGl#sharedWith} へ渡す）。 */
    long window() {
        return root.windowHandle();
    }

    @Override
    public GpuApiKind api() {
        return GpuApiKind.GL;
    }

    @Override
    public void close() {
        root.close();
    }

    private static GLCapabilities caps() {
        try {
            return GL.getCapabilities();
        } catch (IllegalStateException none) {
            return null;
        }
    }
}
