package io.github.bulixengine.desktop.wayland;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l5_host.native_window.TestWindowRenderer;
import io.github.bulixengine.core.l5_host.native_window.WindowApp;
import io.github.bulixengine.core.l5_host.native_window.WindowedView;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.spi.window.PresentTarget;
import io.github.bulixengine.spi.window.WindowSpec;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * CPU（{@code wl_shm}）で開いた Wayland の窓が、同じ {@code wl_surface} のまま EGL で描くように替わる（BX-407C）: 替わる前後の画素・題の棒・用意の
 * 間の大きさの変更・途中で閉じる。コンポジタが要る（{@code scripts/continuous-integration/wayland-headless.sh}）。失敗の注入は
 * {@link WaylandFailureInjectionTest}（偽のコンポジタ。どの OS でも動く）。
 */
@Timeout(120)
@EnabledOnOs(OS.LINUX)
class WaylandGlSwitchTest {
    /** CPU と GPU の 1 チャンネルの最大差の許容（{@code GpuBaselineTest} と同じ）。 */
    private static final int TOLERANCE = 8;
    private static final String PAGE = "<html><body style='margin:0;background:#fff'>"
            + "<div style='position:absolute;left:0;top:0;width:40px;height:40px;background:#f00'></div>"
            + "<div style='position:absolute;left:60px;top:10px;width:80px;height:50px;border:3px solid #036;border-radius:12px;"
            + "background:linear-gradient(90deg,#0c6,#fc0);box-shadow:4px 4px 6px rgba(0,0,0,.4)'></div>"
            + "<p style='position:absolute;left:10px;top:80px;margin:0;font:16px sans-serif;opacity:.8;transform:rotate(-4deg)'>"
            + "替わっても同じ Hello</p></body></html>";

    @BeforeEach
    void compositor() {
        assumeTrue(new WaylandWindowSystem().available(), "Wayland のコンポジタが無い（scripts/continuous-integration/wayland-headless.sh で回す）");
    }

    private static WindowApp app() {
        return new WindowApp(new WaylandWindowSystem(null, new Clock.Manual()::nanos), new Clock.Manual());
    }

    private static WindowedView open(WindowApp app, WindowSpec.Render render, boolean decorated) {
        return app.open(WindowSpec.of("wayland-switch", 160, 100).render(render).decorated(decorated), new StandaloneHost(PAGE, 160, 100), null);
    }

    private static int[] pixels(WindowedView win) {
        return TestWindowRenderer.backendOf(win).pixmap().pixels().clone();
    }

    private static void until(WindowApp app, BooleanSupplier done) {
        for (int i = 0; i < 500 && !done.getAsBoolean(); i++) {
            if (!app.step()) app.system().waitEvents(20);
        }
        assertTrue(done.getAsBoolean(), "コンポジタか用意のスレッドが答えない");
    }

    @Test
    void theWindowOpensOnTheCpuAndKeepsItsPixelsWhenTheGpuTakesOver() {
        try (WindowApp app = app()) {
            WindowedView win = open(app, WindowSpec.Render.AUTO, true);
            WaylandWindow w = (WaylandWindow) win.window();
            long surface = w.surface();
            assertEquals(PresentTarget.Kind.SOFTWARE, w.target().kind(), "GPU を待たずに開く");
            int[][] cpu = new int[1][];
            until(app, () -> {
                if (cpu[0] == null && w.target().kind() == PresentTarget.Kind.SOFTWARE && w.lastPixels() != null) cpu[0] = pixels(win);
                return TestWindowRenderer.settled(win);
            });
            assertTrue(TestWindowRenderer.onGpu(win));
            assertEquals(surface, w.surface(), "同じ面のまま");
            until(app, w::frameReady); // コンポジタが GPU の絵を受け取って拍を返す
            assertNotNull(cpu[0]);
            int worst = 0;
            int[] gpu = pixels(win);
            assertEquals(0xFFFF0000, gpu[10 * win.cssWidth() * w.bufferScale() + 10]);
            for (int i = 0; i < gpu.length; i++) {
                for (int sh = 0; sh < 24; sh += 8) worst = Math.max(worst, Math.abs(((gpu[i] >>> sh) & 0xFF) - ((cpu[0][i] >>> sh) & 0xFF)));
            }
            assertTrue(worst <= TOLERANCE, "替わる前後の画素の最大差 " + worst);
            WindowedView named = open(app, WindowSpec.Render.GPU, true);
            until(app, () -> TestWindowRenderer.backendOf(named).pixmap().pixels()[10 * named.cssWidth() * w.bufferScale() + 10] == 0xFFFF0000);
            assertArrayEquals(pixels(named), gpu, "初めから GPU で開いた窓と同じ画素");

            WaylandGpuTarget target = (WaylandGpuTarget) w.target(); // 表へ出す面は、題の棒＋中身
            target.egl().captureNextSwap();
            win.view().invalidate();
            until(app, () -> target.egl().captured() != null);
            int[] shown = target.egl().captured();
            int bw = w.bufferPixelWidth(), top = (w.bufferPixelHeight() - w.pixelHeight()) * bw;
            assertEquals(bw * w.bufferPixelHeight(), shown.length);
            for (int i = 0; i < gpu.length; i++) assertEquals(gpu[i] | 0xFF000000, shown[top + i] | 0xFF000000, "中身は題の棒の下");
            if (!w.serverDecorated()) assertEquals(w.frame().title().pixels()[0] | 0xFF000000, shown[0] | 0xFF000000, "題の棒も GPU の面に出る");
            ((WaylandWindowSystem) app.system()).connection().checkError();
        }
    }

    @Test
    void aWindowMaximizedWhilePreparingSwitchesAtItsNewSize() {
        try (WindowApp app = app()) {
            WindowedView win = open(app, WindowSpec.Render.AUTO, false);
            win.view().windowControls().maximize();
            until(app, () -> TestWindowRenderer.settled(win) && win.cssWidth() > 160);
            assertTrue(TestWindowRenderer.onGpu(win));
            until(app, () -> ((WaylandWindow) win.window()).frameReady());
            WaylandWindow w = (WaylandWindow) win.window();
            assertEquals(w.pixelWidth() * w.pixelHeight(), pixels(win).length);
            assertEquals(0xFFFF0000, pixels(win)[10 * w.pixelWidth() + 10]);
            ((WaylandWindowSystem) app.system()).connection().checkError();
        }
    }

    @Test
    void theWindowMayBeClosedAtAnyPointOfThePreparation() {
        for (int polls = 0; polls < 8; polls++) {
            try (WindowApp app = app()) {
                WindowedView win = open(app, WindowSpec.Render.AUTO, true), other = open(app, WindowSpec.Render.SOFTWARE, true);
                for (int i = 0; i < polls && !TestWindowRenderer.settled(win); i++) {
                    if (!app.step()) app.system().waitEvents(10);
                }
                win.window().perform(io.github.bulixengine.spi.window.PlatformWindow.Command.CLOSE);
                app.step();
                until(app, () -> other.window().frameReady());
                ((WaylandWindowSystem) app.system()).connection().checkError(); // 残った窓の接続は生きている
            }
        }
    }
}
