package io.github.bulixengine.lwjgl;

import io.github.bulixengine.gl.GlApi;
import io.github.bulixengine.gl.GlPlatform;
import io.github.bulixengine.platform.OwnedResources;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryUtil;

/**
 * GL のコンテキストと窓の口 {@link GlPlatform} の GLFW 版（計画書 §3.8 M6c ③・M6d）: GLFW の窓（見えない窓を含む）に OpenGL 3.2 core の
 * コンテキストを作る。{@code shareWith} にホストの GLFW の窓を渡すと、そのコンテキストと物を共有する見えない窓を作り、
 * {@link #exit()} でホストのコンテキストへ戻す（MOD）。作れなければ、作った物を消して前のコンテキストへ戻す。
 */
final class GlfwGlPlatform implements GlPlatform {
    private final Glfw glfw;
    private final boolean hostManaged;
    /** 物を分け合う組（ホストの窓か、エンジンの根の窓。分け合わなければ自分）。 */
    private final Object shareGroup;
    private final LwjglGlApi gl;
    private final OwnedResources mine = new OwnedResources();
    private long window;
    private long prevContext;
    private GLCapabilities prevCaps;
    private final int[] w = new int[1], h = new int[1];

    /** 窓を作ってそのコンテキストを現在にする（ホストと共有するときは、{@link #exit()} で戻す前のコンテキストを覚える）。 */
    GlfwGlPlatform(Glfw glfw, int widthPx, int heightPx, float dpr, boolean visible, String title, long shareWith, boolean resizable) {
        this.glfw = glfw;
        this.hostManaged = shareWith != MemoryUtil.NULL;
        this.shareGroup = hostManaged ? new SharedWith(shareWith) : this;
        this.prevContext = glfw.currentContext();
        this.prevCaps = glfw.capabilities();
        try {
            if (!hostManaged) mine.own(glfw.use());
            // 見せる窓は画面の倍率で拡げて開く（Windows・Linux。macOS は画素の面が倍率で拡がる）。倍率は窓の口が読む（M6c ①）
            window = glfw.createWindow(Math.max(1, Math.round(widthPx / dpr)), Math.max(1, Math.round(heightPx / dpr)),
                    title == null ? "Bulix" : title, visible, resizable, visible && !hostManaged, shareWith);
            if (window == MemoryUtil.NULL) throw new IllegalStateException("OpenGL 3.2 のコンテキストを作れない");
            mine.own(this::destroyWindow);
            mine.own(this::leave);
            glfw.makeCurrent(window);
            if (!hostManaged) glfw.swapInterval(1);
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
    public boolean hostManaged() {
        return hostManaged;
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
        if (hostManaged) restore();
    }

    @Override
    public void framebufferSize(int[] out) {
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
