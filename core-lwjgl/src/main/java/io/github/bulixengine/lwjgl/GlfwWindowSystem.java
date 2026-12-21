package io.github.bulixengine.lwjgl;

import io.github.bulixengine.platform.window.WindowEvents;
import io.github.bulixengine.platform.window.WindowSpec;
import io.github.bulixengine.platform.window.WindowSystem;
import org.lwjgl.glfw.GLFW;

/**
 * GLFW の窓の系（LWJGL。計画書 §3.8 M6c ①・M6d。{@code META-INF/services} に登録）: GLFW の窓を開き、OpenGL 3.2 で描く。
 * Linux・macOS の単体アプリの既定（Windows は Win32 の窓が先に選ばれる。{@code --window glfw} で選べる）。GLFW の初期化と後始末は
 * GL のコンテキストの側（{@code GlfwGlPlatform}）が生きている窓の数で数える。GLFW の決まりで、メインのスレッドから触る（macOS）。
 */
public final class GlfwWindowSystem implements WindowSystem {
    /** 開いている窓の数（{@link #wakeUp} がほかのスレッドから読む）。 */
    private volatile int open;

    @Override
    public String name() {
        return "glfw";
    }

    @Override
    public boolean available() {
        // LWJGL が読めない層（専用サーバー・LWJGL を解決していないモジュールパス）では使えない（M6f-7H-5）。
        // 読めても開けない環境（ディスプレイが無い）は open が投げる
        return LwjglGlBackendProvider.lwjglReadable();
    }

    @Override
    public GlfwWindow open(WindowSpec spec, WindowEvents events) {
        GlfwWindow w = new GlfwWindow(this, spec, events);
        open++;
        return w;
    }

    void closed() {
        open--;
    }

    @Override
    public void pollEvents() {
        if (open > 0) GLFW.glfwPollEvents(); // 窓が 1 つも無い間は GLFW を初期化していない
    }

    @Override
    public void waitEvents(long timeoutMs) {
        if (open > 0) GLFW.glfwWaitEventsTimeout(Math.max(0, timeoutMs) / 1000.0);
    }

    /** 待っている {@code glfwWaitEventsTimeout} を空の出来事で起こす（M6a-1。GLFW はどのスレッドから呼んでもよいと定める）。 */
    @Override
    public void wakeUp() {
        if (open > 0) GLFW.glfwPostEmptyEvent();
    }
}
