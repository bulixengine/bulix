package io.github.bulixengine.desktop.win32;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.abort;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l5_host.native_window.TestWindowRenderer;
import io.github.bulixengine.core.l5_host.native_window.WindowApp;
import io.github.bulixengine.core.l5_host.native_window.WindowedView;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.spi.gpu.GpuSurface;
import io.github.bulixengine.spi.window.GpuUpgrade;
import io.github.bulixengine.spi.window.PlatformWindow;
import io.github.bulixengine.spi.window.PresentTarget;
import io.github.bulixengine.spi.window.WindowEvents;
import io.github.bulixengine.spi.window.WindowSpec;
import io.github.bulixengine.test_support.Faults;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * CPU で開いた Win32 の窓が、同じ窓のまま WGL で描くように替わる（BX-407C）: 替わる前後の画素・用意の間に届いた大きさの変更とスクロールとクリック・
 * 途中で閉じる・用意できない機械。見えない窓で、CPU の画素は窓自身に写させ、GPU の画素は描画器から読み戻す。
 */
@Timeout(120)
class Win32GlSwitchTest {
    /** CPU と GPU の 1 チャンネルの最大差の許容（{@code GpuBaselineTest} と同じ）。 */
    private static final int TOLERANCE = 8;
    private static final String PAGE = "<html><body style='margin:0;background:#fff;height:600px'>"
            + "<div id='red' style='position:absolute;left:0;top:0;width:40px;height:40px;background:#f00'></div>"
            + "<div style='position:absolute;left:60px;top:10px;width:80px;height:50px;border:3px solid #036;border-radius:12px;"
            + "background:linear-gradient(90deg,#0c6,#fc0);box-shadow:4px 4px 6px rgba(0,0,0,.4)'></div>"
            + "<p style='position:absolute;left:10px;top:80px;margin:0;font:16px sans-serif;opacity:.8;transform:rotate(-4deg)'>"
            + "替わっても同じ Hello</p></body></html>";

    private static WindowSpec spec(WindowSpec.Render render) {
        return WindowSpec.of("win32-switch", 160, 100).visible(false).render(render);
    }

    @BeforeEach
    void windows() {
        assumeTrue(Win32Window.available(), "64 ビットの Windows だけ");
    }

    /** GPU の画素を見る試験だけが呼ぶ。ほかは GL の無い機械（GitHub の Windows）でも走り、用意に失敗する道を通る。 */
    private static void needsGl() {
        Win32WindowSystem system = new Win32WindowSystem();
        try (Win32Window w = system.open(spec(WindowSpec.Render.GPU), new WindowEvents() { })) {
            // 作れれば良い
        } catch (RuntimeException | LinkageError e) {
            abort("OpenGL 3.2 のコンテキストを作れない: " + e);
        } finally {
            system.close();
        }
    }

    private static WindowedView open(WindowApp app, WindowSpec.Render render) {
        return app.open(spec(render), new StandaloneHost(PAGE, 160, 100), null);
    }

    /** GPU に替わるまで回す（用意が済むと系が起きる）。 */
    private static void untilSettled(WindowApp app, WindowedView win) {
        while (!TestWindowRenderer.settled(win)) {
            if (!app.step()) app.system().waitEvents(20);
        }
    }

    private static int[] pixels(WindowedView win) {
        return TestWindowRenderer.backendOf(win).pixmap().pixels().clone();
    }

    private static int worst(int[] a, int[] b) {
        assertEquals(a.length, b.length);
        int worst = 0;
        for (int i = 0; i < a.length; i++) {
            for (int sh = 0; sh < 24; sh += 8) worst = Math.max(worst, Math.abs(((a[i] >>> sh) & 0xFF) - ((b[i] >>> sh) & 0xFF)));
        }
        return worst;
    }

    @Test
    void theWindowOpensOnTheCpuAndKeepsItsPixelsWhenTheGpuTakesOver() {
        needsGl();
        try (WindowApp app = new WindowApp(new Win32WindowSystem(), new Clock.Manual())) {
            WindowedView win = open(app, WindowSpec.Render.AUTO);
            Win32Window window = (Win32Window) win.window();
            long handle = window.handle();
            assertEquals(PresentTarget.Kind.SOFTWARE, window.target().kind(), "GPU を待たずに開く");
            while (!app.step()) app.system().waitEvents(20);
            int[] cpu = Win32Capture.client(window, 160, 100);
            assertEquals(0xFF0000, cpu[10 * 160 + 10]);
            untilSettled(app, win);
            assertTrue(TestWindowRenderer.onGpu(win));
            assertEquals(PresentTarget.Kind.GPU, window.target().kind());
            assertEquals(handle, window.handle(), "同じ窓のまま");
            int[] gpu = pixels(win);
            int worst = worst(cpu, gpu);
            assertTrue(worst <= TOLERANCE, "替わる前後の画素の最大差 " + worst);

            WindowedView named = open(app, WindowSpec.Render.GPU);
            app.step();
            assertArrayEquals(pixels(named), gpu, "初めから GPU で開いた窓と同じ画素");
            win.view().invalidate();
            app.step(); // 窓が 2 つでも、それぞれのコンテキストで描く
            assertArrayEquals(pixels(named), pixels(win));
        }
    }

    @Test
    void whatTheUserDoesWhileTheGpuIsPreparedIsKept() {
        needsGl();
        try (WindowApp app = new WindowApp(new Win32WindowSystem(), new Clock.Manual())) {
            WindowedView win = open(app, WindowSpec.Render.AUTO), named = open(app, WindowSpec.Render.GPU);
            int[] clicks = new int[2];
            for (WindowedView w : new WindowedView[]{win, named}) {
                int i = w == win ? 0 : 1;
                w.view().post(() -> w.view().document().getElementById("red").addEventListener("click", e -> clicks[i]++));
                Win32Window window = (Win32Window) w.window();
                long at = Win32Capture.point(10, 10);
                window.post(Win32.WM_MOUSEMOVE, 0, at);
                window.post(Win32.WM_LBUTTONDOWN, 1, at);
                window.post(Win32.WM_LBUTTONUP, 0, at);
                window.post(Win32.WM_SIZE, 0, Win32Capture.point(220, 140));
            }
            app.step();
            for (WindowedView w : new WindowedView[]{win, named}) ((Win32Window) w.window()).send(Win32.WM_MOUSEWHEEL, -120L << 16, 0);
            untilSettled(app, win);
            for (int i = 0; i < 3; i++) app.step();
            assertTrue(TestWindowRenderer.onGpu(win));
            assertEquals(1, clicks[0]);
            assertEquals(1, clicks[1]);
            assertEquals(220, win.view().width());
            assertArrayEquals(pixels(named), pixels(win), "同じ操作をした、初めから GPU の窓と同じ画素（大きさ・スクロールの位置）");
            ((Win32Window) win.window()).post(Win32.WM_SIZE, 0, Win32Capture.point(300, 200)); // 替わった後も追う
            ((Win32Window) named.window()).post(Win32.WM_SIZE, 0, Win32Capture.point(300, 200));
            for (int i = 0; i < 3; i++) app.step();
            assertEquals(300 * 200, pixels(win).length);
            assertArrayEquals(pixels(named), pixels(win));
        }
    }

    /** 用意のどの時点で閉じても、窓・コンテキスト・DC が残らない（数えるのは {@link FaultyWin32}）。 */
    @Test
    void theWindowMayBeClosedAtAnyPointOfThePreparation() {
        for (int polls = 0; polls < 8; polls++) {
            Faults faults = new Faults();
            FaultyWin32 win32 = new FaultyWin32(faults);
            WindowApp app = new WindowApp(new Win32WindowSystem(Win32GlTarget::open, win32), new Clock.Manual());
            WindowedView win = open(app, WindowSpec.Render.AUTO);
            for (int i = 0; i < polls && !TestWindowRenderer.settled(win); i++) {
                if (!app.step()) app.system().waitEvents(15);
            }
            app.close();
            faults.assertNothingLeft(polls + " 歩で閉じる");
            assertEquals(0, win32.heldDCs());
            assertEquals(0L, win32.currentContext());
        }
    }

    @Test
    void aMachineWithoutGlKeepsTheCpu() {
        Win32Window.GpuTargets none = new Win32Window.GpuTargets() {
            @Override
            public PresentTarget open(Win32Window window) {
                throw new AssertionError("AUTO の窓を開くときに GPU を作らない");
            }

            @Override
            public GpuUpgrade later(Win32Handles handles) {
                return new GpuUpgrade() {
                    @Override public void prepare(Consumer<? super GpuSurface> use) { throw new IllegalStateException("GL の無い環境"); }
                    @Override public void attach(PlatformWindow window) { throw new AssertionError(); }
                };
            }
        };
        try (WindowApp app = new WindowApp(new Win32WindowSystem(none), new Clock.Manual())) {
            WindowedView win = open(app, WindowSpec.Render.AUTO);
            untilSettled(app, win);
            assertFalse(TestWindowRenderer.onGpu(win));
            ((Win32Window) win.window()).post(Win32.WM_SIZE, 0, Win32Capture.point(200, 120));
            for (int i = 0; i < 3; i++) app.step();
            assertEquals(0xFF0000, Win32Capture.client((Win32Window) win.window(), 200, 120)[10 * 200 + 10], "CPU の画素が窓に出続ける");
        }
    }
}
