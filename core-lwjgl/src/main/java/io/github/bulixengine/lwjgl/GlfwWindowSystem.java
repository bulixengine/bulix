package io.github.bulixengine.lwjgl;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.window.WindowEvents;
import io.github.bulixengine.platform.window.WindowSpec;
import io.github.bulixengine.platform.window.WindowSystem;
import org.lwjgl.glfw.GLFW;

/**
 * GLFW の窓の系（LWJGL。計画書 §3.8 BX-259 ①・BX-260。{@code META-INF/services} に登録）: GLFW の窓を開き、OpenGL 3.2 で描く。
 * Linux・macOS の単体アプリの既定（Windows は Win32 の窓が先に選ばれる。{@code --window glfw} で選べる）。GLFW の初期化と後始末は
 * {@link Glfw#use} が使い手の数で数える。GLFW の決まりで、メインのスレッドから触る（macOS）。
 */
public final class GlfwWindowSystem implements WindowSystem {
    /** 試験が差し替えた GLFW の口（無ければ実物）。 */
    private final Glfw replaced;
    /** 開いている窓（{@link #close} が残りを閉じる）。 */
    private final OwnedResources windows = new OwnedResources();
    /** 開いている窓の数（{@link #wakeUp} がほかのスレッドから読む）。 */
    private volatile int open;

    public GlfwWindowSystem() {
        this(null);
    }

    GlfwWindowSystem(Glfw glfw) {
        this.replaced = glfw;
    }

    /** GLFW の口。窓を開くときに初めて読む（LWJGL の無い層でも、この系を作って「使えない」と答えられるように）。 */
    Glfw glfw() {
        return replaced != null ? replaced : Glfw.SHARED;
    }

    @Override
    public String name() {
        return "glfw";
    }

    @Override
    public boolean available() {
        // LWJGL が読めない層（専用サーバー・LWJGL を解決していないモジュールパス）では使えない（BX-367E）。
        // 読めても開けない環境（ディスプレイが無い）は open が投げる
        return LwjglGlBackendProvider.lwjglReadable();
    }

    @Override
    public GlfwWindow open(WindowSpec spec, WindowEvents events) {
        return new GlfwWindow(this, spec, events);
    }

    /** 開き終えた窓の物の持ち主になる。 */
    void opened(OwnedResources window) {
        windows.own(window);
        open = windows.size();
    }

    /** 窓の物を消す。 */
    void closed(OwnedResources window) {
        try {
            windows.release(window);
        } finally {
            open = windows.size();
        }
    }

    @Override
    public void close() {
        open = 0;
        windows.close();
    }

    @Override
    public void pollEvents() {
        if (open > 0) GLFW.glfwPollEvents(); // 窓が 1 つも無い間は GLFW を初期化していない
    }

    @Override
    public void waitEvents(long timeoutMs) {
        if (open > 0) GLFW.glfwWaitEventsTimeout(Math.max(0, timeoutMs) / 1000.0);
    }

    /** 待っている {@code glfwWaitEventsTimeout} を空の出来事で起こす（BX-338。GLFW はどのスレッドから呼んでもよいと定める）。 */
    @Override
    public void wakeUp() {
        if (open > 0) GLFW.glfwPostEmptyEvent();
    }
}
