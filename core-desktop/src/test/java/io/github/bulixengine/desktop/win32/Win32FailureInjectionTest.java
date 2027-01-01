package io.github.bulixengine.desktop.win32;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.desktop.UpgradeSteps;
import io.github.bulixengine.test_support.Faults;
import io.github.bulixengine.spi.gpu.GpuSurface;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.spi.window.GpuUpgrade;
import io.github.bulixengine.spi.window.PresentTarget;
import io.github.bulixengine.spi.window.WindowEvents;
import io.github.bulixengine.spi.window.WindowSpec;
import java.lang.foreign.Arena;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * Win32 の窓の系・窓・WGL のコンテキスト・捕捉・クリップボードを開く・使う・閉じる間の呼び出しを 1 つずつ失敗させる（BX-389。口は
 * {@link FaultyWin32} で、見えない本物の窓を使う）。どの位置で失敗しても、残る物 0・消した回数は各 1 で、前の GL のコンテキストへ戻る。
 *
 * <p>OpenGL 3.2 を作れない機械（GitHub の Windows）では、GPU の窓は開けないのが正しい。そこでは中断せずに、開けなかった後に物が残らないことを
 * 同じ形で確かめる。GL のある機械では、開けなければ不合格にする。</p>
 */
@EnabledOnOs(OS.WINDOWS)
class Win32FailureInjectionTest {
    /** この機械で OpenGL 3.2 のコンテキストを作れるか（{@link Win32GlTest} が飛ばす条件と同じ）。 */
    private static boolean gl;

    @BeforeAll
    static void lookForGl() {
        Win32WindowSystem system = new Win32WindowSystem();
        try (Win32Window w = system.open(WindowSpec.of("win32-faults", 8, 8).visible(false).render(WindowSpec.Render.GPU), new WindowEvents() { })) {
            gl = true;
        } catch (IllegalStateException e) {
            System.out.println("GPU の窓は、開けないことを確かめる: " + e.getMessage());
        } finally {
            system.close();
        }
    }

    private abstract static class Win extends Faults.Scene {
        final FaultyWin32 win32 = new FaultyWin32(faults);

        abstract void use() throws Exception;

        @Override
        protected void live() throws Exception {
            try {
                use();
            } catch (IllegalStateException e) { // 番号で知らせる失敗は、持ち主の言葉で投げ直される
                throw faults.caused(e);
            }
        }
    }

    /** 窓 2 つ（{@code second} の描き方の窓は、先の窓の GL のコンテキストが現在のまま開く）と、窓の系の後始末。 */
    private static final class Windows extends Win {
        private final WindowSpec.Render first, second;
        private final Win32WindowSystem system = new Win32WindowSystem(this::openTarget, win32);
        private final boolean opensGl;
        private long current;
        private boolean opening;

        Windows(WindowSpec.Render first, WindowSpec.Render second) { this(first, second, gl); }

        Windows(WindowSpec.Render first, WindowSpec.Render second, boolean opensGl) {
            this.first = first;
            this.second = second;
            this.opensGl = opensGl;
            win32.noGl = !opensGl && gl;
        }

        private PresentTarget openTarget(Win32Window window) {
            current = win32.currentContext();
            opening = true;
            PresentTarget target = Win32GlTarget.open(window);
            opening = false;
            return target;
        }

        /** 窓を開く。GL の無い機械の GPU の窓は開けないのが正しく、null を返す。 */
        private Win32Window open(WindowSpec.Render render) {
            WindowSpec spec = WindowSpec.of("win32-faults", 40, 30).visible(false).render(render);
            if (opensGl || render != WindowSpec.Render.GPU) return system.open(spec, new WindowEvents() { });
            try {
                system.open(spec, new WindowEvents() { });
            } catch (IllegalStateException refused) {
                if (faults.failed != null) throw refused;
                assertEquals(current, win32.currentContext(), "開けなければ前のコンテキストのまま");
                opening = false;
                return null;
            }
            throw new AssertionError("GL が無いのに GPU の窓が開いた");
        }

        @Override
        void use() {
            Win32Window a = open(first);
            if (a != null && a.target().surface() == null) {
                a.present(new int[8 * 8], 8, 8);
                a.present(new int[4 * 4], 4, 4);
                a.present(new int[16 * 16], 16, 16);
            }
            Win32Window b = open(second);
            if (b != null && b.target().surface() == null) assertEquals(current, win32.currentContext(), "CPU で描く窓は GL のコンテキストを替えない");
            opening = false;
            system.pollEvents();
            if (a != null) {
                a.close();
                a.close();
            }
            system.wakeUp();
            system.close(); // 残りの窓も閉じる
        }

        @Override
        protected void after(String when) {
            if (opening) assertEquals(current, win32.currentContext(), when + ": 開けなければ前のコンテキストのまま");
            system.wakeUp();
            system.close();
            system.close();
            system.wakeUp();
            assertEquals(0, win32.heldDCs(), when + ": 返していない DC");
            assertEquals(0L, win32.currentContext(), when + ": 閉じた後のコンテキスト");
        }
    }

    /**
     * CPU で描いている窓を、後から GPU に替える（BX-407C）。{@code take} が偽なら、用意した面を受け取らない（用意の途中で窓を閉じた）。替えられなければ、
     * 窓は CPU で描き続けられ、窓のスレッドのコンテキストも元のまま。
     */
    private static final class Upgrade extends Win {
        private final boolean take;
        private final Win32WindowSystem system = new Win32WindowSystem(Win32GlTarget::open, win32);
        private Win32Window window;

        Upgrade(boolean take) {
            this.take = take;
        }

        @Override
        void use() {
            GpuUpgrade upgrade = system.gpuUpgrade();
            window = system.open(WindowSpec.of("win32-upgrade", 40, 30).visible(false).render(WindowSpec.Render.SOFTWARE), new WindowEvents() { });
            window.present(new int[8 * 8], 8, 8);
            try {
                UpgradeSteps.run(upgrade, window, take && gl, surface -> {
                    surface.enter();
                    surface.exit();
                });
            } catch (IllegalStateException noGl) {
                if (gl || faults.failed != null) throw noGl;
            }
            boolean switched = window.target().kind() == PresentTarget.Kind.GPU;
            assertEquals(take && gl, switched);
            if (switched) {
                GpuSurface s = window.target().surface();
                s.enter();
                s.present(s.device().createTexture(TextureDesc.rgba8(40, 30, true)), 40, 30);
                s.exit();
            }
            system.close();
        }

        @Override
        protected void after(String when) {
            if (window != null && window.target().kind() == PresentTarget.Kind.SOFTWARE && window.handle() != 0L) {
                assertEquals(0L, win32.currentContext(), when + ": 替えられなければ、前のコンテキスト（無し）のまま");
                window.present(new int[16 * 16], 16, 16);
            }
            system.close();
            system.close();
            assertEquals(0, win32.heldDCs(), when + ": 返していない DC");
            assertEquals(0L, win32.currentContext(), when + ": 閉じた後のコンテキスト");
        }
    }

    /** ポインタの捕捉（カーソルは偽物）。 */
    private static final class Lock extends Win {
        private final Arena arena = Arena.ofConfined();
        private final Win32PointerLock lock = new Win32PointerLock(win32, arena);

        @Override
        void use() {
            assertTrue(lock.set(0L, new int[]{40, 30}, true) || faults.failed != null);
            lock.moved(1, 2, 0, new WindowEvents() { });
            assertFalse(lock.set(0L, new int[2], false));
        }

        @Override
        protected void after(String when) {
            lock.set(0L, new int[2], false);
            arena.close();
            assertFalse(win32.clipped, when + ": カーソルを閉じ込めたまま");
            assertEquals(11, win32.cursorX, when + ": カーソルは元の所へ戻る");
            assertEquals(22, win32.cursorY, when);
        }
    }

    /** クリップボードへ書く（クリップボードは偽物、メモリは本物）。 */
    private static final class Clipboard extends Win {
        @Override
        void use() {
            new Win32Clipboard(win32, 0L).set("渡す文字");
            assertTrue(win32.given != 0L || faults.failed != null, "渡していない");
        }

        @Override
        protected void after(String when) {
            win32.osFreesGiven();
            assertFalse(win32.clipboardOpen, when + ": クリップボードを開いたまま");
        }
    }

    @Test void everyCallOfGlWindowsMayFail() { Faults.failEveryCall(() -> new Windows(WindowSpec.Render.GPU, WindowSpec.Render.GPU)); }

    @Test void everyCallMayFailWhenTheCpuTakesOver() { Faults.failEveryCall(() -> new Windows(WindowSpec.Render.GPU, WindowSpec.Render.AUTO)); }

    /** GL の無い機械（コンテキストを作れない）。GL のある機械でも同じ所を通す。 */
    @Test void everyCallMayFailWhereThereIsNoGl() { Faults.failEveryCall(() -> new Windows(WindowSpec.Render.GPU, WindowSpec.Render.AUTO, false)); }

    @Test void everyCallOfSoftwareWindowsMayFail() { Faults.failEveryCall(() -> new Windows(WindowSpec.Render.SOFTWARE, WindowSpec.Render.SOFTWARE)); }

    @Test void everyCallOfSwitchingToTheGpuMayFail() { Faults.failEveryCall(() -> new Upgrade(true)); }

    @Test void everyCallOfAnUnwantedGpuMayFail() { Faults.failEveryCall(() -> new Upgrade(false)); }

    @Test void everyCallOfThePointerLockMayFail() { Faults.failEveryCall(Lock::new); }

    @Test void everyCallOfTheClipboardMayFail() { Faults.failEveryCall(Clipboard::new); }

    /** 不具合: 別のスレッドから系を閉じると、OS は窓を消さないのに、持っていた番号とメモリだけを捨てた。閉じた窓への求めは何もしない。 */
    @Test
    void aWindowSystemIsClosedByTheThreadThatOpenedIt() throws Exception {
        Faults faults = new Faults();
        faults.failAt = -1;
        Win32WindowSystem system = new Win32WindowSystem(Win32GlTarget::open, new FaultyWin32(faults));
        Win32Window w = system.open(WindowSpec.of("win32-thread", 40, 30).visible(false).render(WindowSpec.Render.SOFTWARE), new WindowEvents() { });
        var left = faults.left();
        Throwable[] refused = new Throwable[1];
        Thread other = new Thread(() -> {
            try {
                system.close();
            } catch (Throwable e) {
                refused[0] = e;
            }
        });
        other.start();
        other.join();
        assertTrue(refused[0] instanceof WrongThreadException, "断る: " + refused[0]);
        assertEquals(left, faults.left(), "断ったら何も閉じない");
        system.close();
        faults.assertNothingLeft("開いたスレッドで閉じる");
        assertFalse(w.pointerLock(true) || w.pointerLock(false), "閉じた窓は捕捉しない");
        assertFalse(w.startDrag(io.github.bulixengine.api.input.DragData.builder().build(), e -> { }), "閉じた窓からドラッグを始めない");
        w.perform(io.github.bulixengine.spi.window.PlatformWindow.Command.MINIMIZE);
    }
}
