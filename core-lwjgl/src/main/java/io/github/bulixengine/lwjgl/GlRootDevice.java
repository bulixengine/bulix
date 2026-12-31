package io.github.bulixengine.lwjgl;

import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.GpuContext;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryUtil;

/**
 * エンジンの GL の装置（BX-362C）: 見せない 1×1 の窓のコンテキスト。ビューの描画器はこれと物（テクスチャ・バッファ・シェーダ）を
 * 共有するコンテキストを作って描き、この根のコンテキストでは描かない。エンジンが子のビューを閉じた後に {@link #close} する。
 */
final class GlRootDevice implements GpuContext {

    private final OwnedResources mine = new OwnedResources();
    private final GlfwGlPlatform root;

    GlRootDevice() {
        this(Glfw.SHARED);
    }

    GlRootDevice(Glfw glfw) {
        long prev = glfw.currentContext();
        GLCapabilities prevCaps = prev != MemoryUtil.NULL ? glfw.capabilities() : null;
        root = mine.own(new GlfwGlPlatform(glfw, 1, 1, 1f, false, "Bulix", MemoryUtil.NULL, false));
        try {
            glfw.switchTo(prev, prevCaps); // 作ったスレッドの今のコンテキストを戻す（根では描かない）
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
    }

    /** 共有の根の窓（描画器が {@link LwjglGl#sharedWith} で共有する）。 */
    long window() {
        return root.windowHandle();
    }

    @Override
    public GpuApi api() {
        return GpuApi.GL;
    }

    @Override
    public void close() {
        mine.close();
    }
}
