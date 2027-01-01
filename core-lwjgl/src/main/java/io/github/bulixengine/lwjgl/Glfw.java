package io.github.bulixengine.lwjgl;

import io.github.bulixengine.spi.lifetime.OwnedResources;
import org.lwjgl.glfw.Callbacks;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryUtil;

/**
 * GLFW のうち、開いて閉じる物と今の GL のコンテキストの口（BX-389。失敗を注入する試験は、継いで偽物にする）。GLFW の初期化と後始末は
 * プロセスに 1 つなので、使い手の数で数える（{@link #use}。実物は {@link #SHARED} だけ）。
 */
class Glfw {
    static final Glfw SHARED = new Glfw();

    /** 使い手の数と、GLFW を動かしている間に持つ物（数が 0 なら null）。 */
    private int users;
    private OwnedResources running;

    /** GLFW を使い始める（最初の使い手なら初期化する）。返した物を閉じれば使い終わり、最後の使い手なら GLFW を終える。 */
    final synchronized AutoCloseable use() {
        if (users == 0) {
            OwnedResources r = new OwnedResources();
            try {
                r.own(printErrors());
                if (!init()) throw new IllegalStateException("GLFW を初期化できない（ディスプレイが無い環境かもしれない）");
                r.own(this::terminate);
            } catch (RuntimeException | Error e) {
                r.closeAfter(e);
                throw e;
            }
            running = r;
        }
        users++;
        return this::done;
    }

    private synchronized void done() {
        if (--users > 0) return;
        OwnedResources r = running;
        running = null;
        r.close();
    }

    /** このスレッドのコンテキストと LWJGL の能力を {@code context} のものにする（片方が投げても、もう片方は切り替える）。 */
    final void switchTo(long context, GLCapabilities caps) {
        try {
            makeCurrent(context);
        } finally {
            capabilities(caps);
        }
    }

    // ------------------------------------------------------------------ 実物の呼び出し

    /** GLFW の誤りを標準エラーへ書く受け口を付ける。 */
    AutoCloseable printErrors() {
        GLFWErrorCallback callback = GLFWErrorCallback.createPrint(System.err);
        GLFW.glfwSetErrorCallback(callback);
        return () -> {
            GLFW.glfwSetErrorCallback(null);
            callback.free();
        };
    }

    boolean init() { return GLFW.glfwInit(); }

    void terminate() { GLFW.glfwTerminate(); }

    long currentContext() { return GLFW.glfwGetCurrentContext(); }

    void makeCurrent(long window) { GLFW.glfwMakeContextCurrent(window); }

    /** このスレッドの今の能力（無ければ null）。 */
    GLCapabilities capabilities() {
        try {
            return GL.getCapabilities();
        } catch (IllegalStateException none) {
            return null;
        }
    }

    void capabilities(GLCapabilities caps) { GL.setCapabilities(caps); }

    /** 今のコンテキストの能力を作り、このスレッドの能力にする。 */
    GLCapabilities createCapabilities() { return GL.createCapabilities(); }

    void swapInterval(int frames) { GLFW.glfwSwapInterval(frames); }

    /** OpenGL 3.2 core のコンテキストを持つ窓（作れなければ 0）。{@code scale} なら画面の倍率で拡げて開く。 */
    long createWindow(int width, int height, String title, boolean visible, boolean resizable, boolean scale, long shareWith) {
        GLFW.glfwDefaultWindowHints();
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, visible ? GLFW.GLFW_TRUE : GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_CORE_PROFILE);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_FORWARD_COMPAT, GLFW.GLFW_TRUE);
        GLFW.glfwWindowHint(GLFW.GLFW_RESIZABLE, resizable ? GLFW.GLFW_TRUE : GLFW.GLFW_FALSE);
        if (scale) GLFW.glfwWindowHint(GLFW.GLFW_SCALE_TO_MONITOR, GLFW.GLFW_TRUE);
        return GLFW.glfwCreateWindow(width, height, title, MemoryUtil.NULL, shareWith);
    }

    void destroyWindow(long window) { GLFW.glfwDestroyWindow(window); }

    /** 窓に付けた受け口（LWJGL のネイティブの口）を全て外して消す。 */
    void freeCallbacks(long window) { Callbacks.glfwFreeCallbacks(window); }

    /** GLFW の標準の形のカーソル（作れなければ 0）。 */
    long createCursor(int standard) { return GLFW.glfwCreateStandardCursor(standard); }

    void destroyCursor(long cursor) { GLFW.glfwDestroyCursor(cursor); }
}
