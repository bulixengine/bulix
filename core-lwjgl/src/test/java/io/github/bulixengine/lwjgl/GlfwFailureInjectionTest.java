package io.github.bulixengine.lwjgl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.bulixengine.test_support.Faults;
import io.github.bulixengine.platform.window.CursorShape;
import io.github.bulixengine.platform.window.PlatformWindow;
import io.github.bulixengine.platform.window.WindowEvents;
import io.github.bulixengine.platform.window.WindowSpec;
import org.junit.jupiter.api.Test;

/**
 * GLFW のコンテキスト・共有の根・窓を作る・使う・閉じる間の呼び出しを 1 つずつ失敗させる（BX-389。偽物は {@link FaultyGlfw}）。どの位置で
 * 失敗しても、残る物 0・消した回数は各 1 で、前のコンテキストへ戻り、GLFW は最後の使い手が閉じたときに 1 度だけ終わる。
 */
class GlfwFailureInjectionTest {
    private abstract static class Fake extends Faults.Scene {
        final FaultyGlfw glfw = new FaultyGlfw(faults, false);

        GlfwGlPlatform platform(long shareWith) {
            return new GlfwGlPlatform(glfw, 8, 8, 1f, false, null, shareWith, false);
        }

        abstract void use();

        @Override
        protected void live() {
            glfw.current = FaultyGlfw.HOST;
            try {
                use();
            } catch (IllegalStateException e) { // 番号で知らせる失敗（init・createWindow）は、持ち主の言葉で投げ直される
                throw faults.caused(e);
            }
        }

        @Override
        protected void after(String when) {
            assertFalse(glfw.running, when + ": GLFW が動いたまま");
        }
    }

    /** 自前のコンテキスト 2 つ（後から閉じた方が GLFW を終える）。 */
    private static final class Own extends Fake {
        private GlfwGlPlatform a, b;

        @Override
        void use() {
            a = platform(0);
            assertEquals(a.windowHandle(), glfw.current, "作った直後は自分のコンテキスト");
            glfw.current = FaultyGlfw.HOST;
            b = platform(0);
            a.close();
            assertTrue(glfw.running, "もう 1 つが使っている");
            assertEquals(b.windowHandle(), glfw.current, "ほかのコンテキストは外さない");
            b.close();
        }

        @Override
        protected void after(String when) {
            if (a == null || b == null) assertEquals(FaultyGlfw.HOST, glfw.current, when + ": 作れなければ前のコンテキストへ戻す");
            for (int i = 0; i < 2; i++) {
                if (a != null) a.close();
                if (b != null) b.close();
            }
            super.after(when);
        }
    }

    /** ホストのコンテキストと共有する窓（出入りのたびにホストへ戻す）。 */
    private static final class Shared extends Fake {
        private GlfwGlPlatform p;
        private boolean entering;

        @Override
        void use() {
            p = platform(FaultyGlfw.HOST);
            p.exit();
            assertEquals(FaultyGlfw.HOST, glfw.current);
            entering = true;
            p.enter();
            entering = false;
            p.exit();
            p.close();
        }

        @Override
        protected void after(String when) {
            if (entering) assertEquals(FaultyGlfw.HOST, glfw.current, when + ": 入れなければ前のコンテキストのまま");
            if (p != null && glfw.current != FaultyGlfw.HOST) p.exit(); // 入ったままなら、使い手（GlSurface）が出る
            assertEquals(FaultyGlfw.HOST, glfw.current, when);
            if (p != null) p.close();
            assertEquals(FaultyGlfw.HOST, glfw.current, when + "（閉じた後）");
            super.after(when);
        }
    }

    /** 描画器が共有する根（作っても閉じても、作ったスレッドの今のコンテキストは変わらない）。 */
    private static final class Root extends Fake {
        private GlRootDevice root;

        @Override
        void use() {
            root = new GlRootDevice(glfw);
            assertEquals(FaultyGlfw.HOST, glfw.current);
            root.close();
        }

        @Override
        protected void after(String when) {
            assertEquals(FaultyGlfw.HOST, glfw.current, when);
            if (root != null) root.close();
            assertEquals(FaultyGlfw.HOST, glfw.current, when + "（閉じた後）");
            super.after(when);
        }
    }

    /** 実物の GLFW の見えない窓（窓の受け口・カーソル・系が残りの窓を閉じること）。 */
    private static final class Window extends Faults.Scene {
        private final FaultyGlfw glfw = new FaultyGlfw(faults, true);
        private final GlfwWindowSystem system = new GlfwWindowSystem(glfw);
        private int opened;

        @Override
        protected void live() {
            try {
                PlatformWindow a = open();
                a.cursor(CursorShape.POINTER);
                a.cursor(CursorShape.TEXT);
                a.close();
                PlatformWindow b = open();
                b.cursor(CursorShape.TEXT);
                system.close(); // 残りの窓も閉じる
            } catch (IllegalStateException e) {
                throw faults.caused(e);
            }
        }

        private PlatformWindow open() {
            PlatformWindow w = system.open(WindowSpec.of("glfw-faults", 64, 48).visible(false), new WindowEvents() { });
            opened++;
            assertNotNull(w.target().surface().device());
            return w;
        }

        @Override
        protected void after(String when) {
            system.close();
            system.close();
            assertFalse(glfw.running, when + ": GLFW が動いたまま");
            assertTrue(glfw.freedCallbacks >= opened, when + ": 受け口を消した回数 " + glfw.freedCallbacks + " / 開いた窓 " + opened);
        }
    }

    @Test void everyCallOfOwnContextsMayFail() { Faults.failEveryCall(Own::new); }

    @Test void everyCallOfASharedContextMayFail() { Faults.failEveryCall(Shared::new); }

    @Test void everyCallOfTheRootMayFail() { Faults.failEveryCall(Root::new); }

    @Test
    void everyCallOfAWindowMayFail() {
        try {
            GlfwWindowSystem probe = new GlfwWindowSystem();
            assumeTrue(probe.available(), "LWJGL が読めない");
            probe.open(WindowSpec.of("glfw-probe", 8, 8).visible(false), new WindowEvents() { }).close();
        } catch (IllegalStateException noDisplay) {
            assumeTrue(false, "GLFW を初期化できない（画面が無い）: " + noDisplay.getMessage());
        }
        Faults.failEveryCall(Window::new);
    }
}
