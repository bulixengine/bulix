package io.github.bulixengine.lwjgl;

import io.github.bulixengine.platform.gpu.HostTurn;
import io.github.bulixengine.gl.GlSurface;
import io.github.bulixengine.platform.OwnedResources;
import org.lwjgl.opengl.GLCapabilities;

/**
 * LWJGL（GLFW + OpenGL 3.2 core）で GL の面 {@link GlSurface}（装置の契約 {@code GpuSurface} の実装）を作る工場（計画書 §3.8 BX-259 ③・
 * BX-260。BX-365A で描画器を作らず面だけを作る形にした。描画器はエンジンが面の上に組む）。窓なしの面（見えない窓のコンテキスト）・窓に出す面・
 * エンジンの根の窓とコンテキストを共有する面・ホストのコンテキストを借りる面の 4 つ。
 */
public final class LwjglGl {
    private LwjglGl() {}

    /** 窓なしで {@code widthPx × heightPx} 画素の面（自前のコンテキスト）。 */
    public static GlSurface offscreen(int widthPx, int heightPx) {
        return surface(widthPx, heightPx, 1f, false, "Bulix", 0L, false);
    }

    /** エンジンの根の装置 {@code root} とコンテキストを共有する、窓なしの面。 */
    static GlSurface sharedWith(GlRootDevice root, int widthPx, int heightPx) {
        return surface(widthPx, heightPx, 1f, false, "Bulix", root.window(), false);
    }

    /** 番 {@code turn} の中で現在のホストのコンテキストを、そのまま借りて描く面（番の中で呼ぶ。窓もコンテキストも作らない。BX-398）。 */
    public static GlSurface borrowed(HostTurn turn) {
        return new GlSurface(new HostContext(turn));
    }

    /**
     * {@code widthPx × heightPx} 画素の面。{@code visible} なら題 {@code title} の窓に出し（窓の大きさは画素を倍率 {@code dpr} で割った
     * もの。{@code resizable} で枠のドラッグと最大化を許す）、{@code shareWith}（0 でなければ）のコンテキストと共有する。
     */
    public static GlSurface surface(int widthPx, int heightPx, float dpr, boolean visible, String title, long shareWith, boolean resizable) {
        return surface(Glfw.SHARED, widthPx, heightPx, dpr, visible, title, shareWith, resizable);
    }

    static GlSurface surface(Glfw glfw, int widthPx, int heightPx, float dpr, boolean visible, String title, long shareWith, boolean resizable) {
        if (!(dpr > 0f)) throw new IllegalArgumentException("devicePixelRatio must be > 0");
        long before = glfw.currentContext();
        GLCapabilities capabilities = glfw.capabilities();
        try {
            return new GlSurface(new GlfwGlPlatform(glfw, Math.max(1, widthPx), Math.max(1, heightPx), dpr, visible, title, shareWith, resizable));
        } catch (RuntimeException | Error e) { // 作りかけの物は面と窓の口が消した: 前のコンテキストへ戻す
            OwnedResources undo = new OwnedResources();
            undo.own(() -> glfw.switchTo(before, capabilities));
            undo.closeAfter(e);
            throw e;
        }
    }
}
