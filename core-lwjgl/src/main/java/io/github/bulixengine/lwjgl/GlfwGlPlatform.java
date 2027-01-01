package io.github.bulixengine.lwjgl;

import io.github.bulixengine.gl.GlApi;
import io.github.bulixengine.gl.GlPlatform;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryUtil;

/**
 * GL のコンテキストと窓の口 {@link GlPlatform} の GLFW 版（計画書 §3.8 BX-259 ③・BX-260）: GLFW の窓（見えない窓を含む）に OpenGL 3.2 core の
 * コンテキストを作る。{@code shareWith} にエンジンの根の窓（{@link GlRootDevice}）を渡すと、そのコンテキストと物を共有する見えない窓を作り、
 * {@link #exit()} で前のコンテキストへ戻す。作れなければ、作った物を消して前のコンテキストへ戻す。
 */
final class GlfwGlPlatform implements GlPlatform {
    private final Glfw glfw;
    /** エンジンの根の窓のコンテキストと物を分け合う、窓なしの面か。 */
    private final boolean shared;
    /** 物を分け合う組（エンジンの根の窓。分け合わなければ自分）。 */
    private final Object shareGroup;
    private final LwjglGlApi gl;
    private final OwnedResources mine = new OwnedResources();
    private long window;
    private long prevContext;
    private GLCapabilities prevCaps;
    private final int[] w = new int[1], h = new int[1];

    /** 窓を作ってそのコンテキストを現在にする（根と共有するときは、{@link #exit()} で戻す前のコンテキストを覚える）。 */
    GlfwGlPlatform(Glfw glfw, int widthPx, int heightPx, float dpr, boolean visible, String title, long shareWith, boolean resizable) {
        this.glfw = glfw;
        this.shared = shareWith != MemoryUtil.NULL;
        this.shareGroup = shared ? new SharedWith(shareWith) : this;
        this.prevContext = glfw.currentContext();
        this.prevCaps = glfw.capabilities();
        try {
            if (!shared) mine.own(glfw.use());
            // 見せる窓は画面の倍率で拡げて開く（Windows・Linux。macOS は画素の面が倍率で拡がる）。倍率は窓の口が読む（BX-259 ①）
            window = glfw.createWindow(Math.max(1, Math.round(widthPx / dpr)), Math.max(1, Math.round(heightPx / dpr)),
                    title == null ? "Bulix" : title, visible, resizable, visible && !shared, shareWith);
            if (window == MemoryUtil.NULL) throw new IllegalStateException("OpenGL 3.2 のコンテキストを作れない");
            mine.own(this::destroyWindow);
            mine.own(this::leave);
            glfw.makeCurrent(window);
            if (!shared) glfw.swapInterval(1);
            this.gl = new LwjglGlApi(glfw.createCapabilities());
        } catch (RuntimeException | Error e) {
            mine.own(this::restore);
            mine.closeAfter(e);
            throw e;
        }
    }

    private void restore() {
        glfw.switchTo(prevContext, prevCaps);
    }

    /** このコンテキストが現在なら外す（ほかのコンテキストが現在なら触らない）。 */
    private void leave() {
        if (glfw.currentContext() == window) glfw.switchTo(MemoryUtil.NULL, null);
    }

    private void destroyWindow() {
        long gone = window;
        window = MemoryUtil.NULL;
        glfw.destroyWindow(gone);
    }

    /** GLFW の窓 {@code window} のコンテキストと物を分け合う組。 */
    private record SharedWith(long window) { }

    @Override
    public Object shareGroup() {
        return shareGroup;
    }

    @Override
    public GlApi gl() {
        return gl;
    }

    @Override
    public void enter() {
        prevContext = glfw.currentContext();
        prevCaps = prevContext != MemoryUtil.NULL ? glfw.capabilities() : null;
        try {
            if (prevContext != window) glfw.makeCurrent(window);
            glfw.capabilities(gl.capabilities());
        } catch (RuntimeException | Error e) { // 入れなければ、前のコンテキストのまま投げる
            OwnedResources undo = new OwnedResources();
            undo.own(this::restore);
            undo.closeAfter(e);
            throw e;
        }
    }

    @Override
    public void exit() {
        if (shared) restore();
    }

    @Override
    public void framebufferSize(int[] out) {
        if (shared) throw new IllegalStateException("根のコンテキストと共有する面には、表示する窓が無い");
        GLFW.glfwGetFramebufferSize(window, w, h);
        out[0] = w[0];
        out[1] = h[0];
    }

    @Override
    public void swapBuffers() {
        GLFW.glfwSwapBuffers(window);
    }

    @Override
    public boolean shouldClose() {
        return GLFW.glfwWindowShouldClose(window);
    }

    @Override
    public void pollEvents() {
        GLFW.glfwPollEvents();
    }

    @Override
    public long windowHandle() {
        return window;
    }

    @Override
    public void close() {
        mine.close();
    }
}
