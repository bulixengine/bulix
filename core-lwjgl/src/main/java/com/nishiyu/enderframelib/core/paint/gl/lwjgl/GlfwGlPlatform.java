package com.nishiyu.enderframelib.core.paint.gl.lwjgl;

import com.nishiyu.enderframelib.core.paint.gl.GlApi;
import com.nishiyu.enderframelib.core.paint.gl.GlPlatform;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryUtil;

/**
 * GL のコンテキストと窓の口 {@link GlPlatform} の GLFW 版（計画書 §3.8 M6c ③・M6d）: GLFW の窓（見えない窓を含む）に OpenGL 3.2 core の
 * コンテキストを作る。{@code shareWith} にホストの GLFW の窓を渡すと、そのコンテキストと物を共有する見えない窓を作り、
 * {@link #exit()} でホストのコンテキストへ戻す（MOD）。GLFW の初期化と後始末は生きている窓の数で数える。
 */
final class GlfwGlPlatform implements GlPlatform {
    private static int liveInstances = 0;
    private static GLFWErrorCallback errorCallback;

    private final long shareWith;
    private final boolean hostManaged;
    private final LwjglGlApi gl;
    private long window;
    private boolean closed;
    private long prevContext;
    private GLCapabilities prevCaps;
    private final int[] w = new int[1], h = new int[1];

    /** 窓を作ってそのコンテキストを現在にする（ホストと共有するときは、{@link #exit()} で戻す前のコンテキストを覚える）。 */
    GlfwGlPlatform(int widthPx, int heightPx, float dpr, boolean visible, String title, long shareWith, boolean resizable) {
        this.shareWith = shareWith;
        this.hostManaged = shareWith != MemoryUtil.NULL;
        this.prevContext = GLFW.glfwGetCurrentContext();
        this.prevCaps = currentCaps();
        try {
            if (!hostManaged) init();
            GLFW.glfwDefaultWindowHints();
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, visible ? GLFW.GLFW_TRUE : GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_CORE_PROFILE);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_FORWARD_COMPAT, GLFW.GLFW_TRUE);
            GLFW.glfwWindowHint(GLFW.GLFW_RESIZABLE, resizable ? GLFW.GLFW_TRUE : GLFW.GLFW_FALSE);
            // 見せる窓は画面の倍率で拡げて開く（Windows・Linux。macOS は画素の面が倍率で拡がる）。倍率は窓の口が読む（M6c ①）
            if (visible && !hostManaged) GLFW.glfwWindowHint(GLFW.GLFW_SCALE_TO_MONITOR, GLFW.GLFW_TRUE);
            int winW = Math.max(1, Math.round(widthPx / dpr));
            int winH = Math.max(1, Math.round(heightPx / dpr));
            window = GLFW.glfwCreateWindow(winW, winH, title == null ? "EnderFrame" : title, MemoryUtil.NULL, shareWith);
            if (window == MemoryUtil.NULL) {
                throw new IllegalStateException("OpenGL 3.2 のコンテキストを作れない");
            }
            GLFW.glfwMakeContextCurrent(window);
            if (!hostManaged) GLFW.glfwSwapInterval(1);
            this.gl = new LwjglGlApi(GL.createCapabilities());
        } catch (RuntimeException | Error e) {
            if (hostManaged) restore();
            close();
            throw e;
        }
    }

    private static void init() {
        synchronized (GlfwGlPlatform.class) {
            if (liveInstances == 0) {
                errorCallback = GLFWErrorCallback.createPrint(System.err);
                GLFW.glfwSetErrorCallback(errorCallback);
                if (!GLFW.glfwInit()) {
                    throw new IllegalStateException("GLFW を初期化できない（ディスプレイが無い環境かもしれない）");
                }
            }
            liveInstances++;
        }
    }

    private static GLCapabilities currentCaps() {
        try {
            return GL.getCapabilities();
        } catch (IllegalStateException none) {
            return null;
        }
    }

    private void restore() {
        GLFW.glfwMakeContextCurrent(prevContext);
        GL.setCapabilities(prevCaps);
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
        prevContext = GLFW.glfwGetCurrentContext();
        prevCaps = prevContext != MemoryUtil.NULL ? currentCaps() : null;
        if (prevContext != window) GLFW.glfwMakeContextCurrent(window);
        if (gl != null) GL.setCapabilities(gl.capabilities());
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
        if (closed) return;
        closed = true;
        if (window != MemoryUtil.NULL) {
            if (!hostManaged) GLFW.glfwMakeContextCurrent(MemoryUtil.NULL);
            GLFW.glfwDestroyWindow(window);
            window = MemoryUtil.NULL;
        }
        if (!hostManaged) synchronized (GlfwGlPlatform.class) {
            if (liveInstances > 0 && --liveInstances == 0) {
                GLFW.glfwTerminate();
                if (errorCallback != null) {
                    GLFW.glfwSetErrorCallback(null);
                    errorCallback.free();
                    errorCallback = null;
                }
            }
        }
    }
}
