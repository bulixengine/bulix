package io.github.bulixengine.core.l5_host.native_window;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster.RasterProbe;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.Op;
import io.github.bulixengine.spi.gpu.GpuDevice;
import io.github.bulixengine.spi.gpu.GpuSurface;
import io.github.bulixengine.spi.gpu.GpuTexture;
import io.github.bulixengine.spi.window.GpuUpgrade;
import io.github.bulixengine.spi.window.PlatformWindow;
import io.github.bulixengine.spi.window.PresentTarget;
import io.github.bulixengine.spi.window.WindowSpec;
import io.github.bulixengine.spi.window.WindowState;
import io.github.bulixengine.test_support.FakeWindowSystem;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * 窓を CPU で先に見せ、GPU の用意が済んだら同じ窓を GPU に替える（BX-407C）: 替える回に続けて GPU で描いて出す（間に空白が無い）。用意できない・
 * つなげない・途中で閉じるときは、用意した物を用意のスレッドが片付ける。偽の面は、同時に 2 つのスレッドで使われると落ちる（GL のコンテキストと同じ）。
 * 本物の面の画素は {@code Win32GlTest} と {@code WaylandGpuTest}。
 */
@Timeout(60)
class WindowGpuSwitchTest {
    private static final String PAGE = "<body style='margin:0;background:#0000ff'><div id='tall' style='height:2000px;width:10px;background:#00ff00'></div></body>";

    private final Clock.Manual clock = new Clock.Manual();
    private final FakeWindowSystem system = new FakeWindowSystem(clock);
    private final List<String> events = new CopyOnWriteArrayList<>();
    private Upgrade upgrade;

    WindowGpuSwitchTest() {
        system.upgrade = () -> upgrade = new Upgrade();
        system.onPresent = w -> events.add("CPU");
    }

    /** 1 度に 1 つのスレッドだけが使える、記録だけの面。 */
    private final class Surface implements GpuSurface {
        final RecordingGpuDevice device = new RecordingGpuDevice();
        private Thread user;
        private int depth, closes;

        @Override public GpuDevice device() { return device; }

        @Override
        public synchronized void enter() {
            if (user != null && user != Thread.currentThread()) throw new IllegalStateException("面を " + user + " が使っている");
            user = Thread.currentThread();
            depth++;
        }

        @Override
        public synchronized void exit() {
            if (--depth == 0) user = null;
        }

        @Override public void present(GpuTexture color, int width, int height) { events.add("GPU " + width + "x" + height); }

        @Override
        public synchronized void close() {
            if (closes++ == 0) events.add("面を閉じた" + (Thread.currentThread() == windowThread ? "" : "（用意のスレッド）"));
        }
    }

    private final Thread windowThread = Thread.currentThread();

    /** {@link #mayPrepare} まで待ってから面を渡す口。 */
    private final class Upgrade implements GpuUpgrade {
        final Surface surface = new Surface();
        final CountDownLatch mayPrepare = new CountDownLatch(1), finished = new CountDownLatch(1);
        volatile RuntimeException cannotPrepare, cannotAttach;

        @Override
        public void prepare(Consumer<? super GpuSurface> use) {
            assertNotEquals(windowThread, Thread.currentThread());
            try {
                assertTrue(mayPrepare.await(30, TimeUnit.SECONDS));
                if (cannotPrepare != null) throw cannotPrepare;
                use.accept(surface);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            } finally {
                finished.countDown();
            }
        }

        @Override
        public void attach(PlatformWindow window) {
            assertEquals(windowThread, Thread.currentThread());
            assertEquals(1, finished.getCount(), "用意のスレッドは、窓が受け取るまで待っている");
            if (cannotAttach != null) throw cannotAttach;
            events.add("つないだ");
            ((FakeWindowSystem.FakeWindow) window).drawnBy(new PresentTarget() {
                @Override public Kind kind() { return Kind.GPU; }
                @Override public GpuSurface surface() { return surface; }
                @Override public void close() { surface.close(); }
            });
        }
    }

    private WindowedView open(WindowApp app, WindowSpec.Render render) {
        return app.open(WindowSpec.of("switch", 200, 100).visible(false).render(render), new StandaloneHost(PAGE, 200, 100), null);
    }

    /** GPU の用意が終わった（か失敗した）と知らせるまで回す。 */
    private void prepared(WindowApp app, WindowedView win) {
        int before = system.wakes.get();
        upgrade.mayPrepare.countDown();
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (system.wakes.get() == before) {
            if (System.nanoTime() > end) throw new AssertionError("用意が終わらない");
            Thread.onSpinWait();
        }
    }

    @Test
    void theWindowIsShownOnTheCpuAndSwitchesWithoutABlankFrame() {
        try (WindowApp app = new WindowApp(system, clock)) {
            WindowedView win = open(app, WindowSpec.Render.AUTO);
            assertEquals(WindowSpec.Render.SOFTWARE, system.opened.get(0).spec.render(), "先に CPU の描画先で開く");
            assertTrue(app.step(), "GPU を待たずに中身が出る");
            assertEquals(List.of("CPU"), events);
            assertFalse(win.settled());
            system.opened.get(0).move(20, 20);
            system.opened.get(0).wheel(0, -3);
            app.step(); // 用意の間も、入力は頁に届いて CPU で描く
            int cpuFrames = events.size();
            prepared(app, win);
            assertEquals(0, win.untilWakeMs(), "用意できたら、静止した頁でもすぐ回る");
            assertTrue(app.step());
            assertEquals(List.of("つないだ", "GPU 200x100"), events.subList(cpuFrames, events.size()), "つないだ回に続けて描いて出す");
            assertTrue(win.settled() && win.onGpu());
            assertFalse(app.step(), "変わらない頁は描き直さない");
            win.view().invalidate();
            app.step();
            assertEquals(0, events.stream().skip(cpuFrames).filter("CPU"::equals).count(), "替えた後に CPU の画素は出さない");
        }
        assertEquals("面を閉じた", events.get(events.size() - 1), "替えた後の面は窓のスレッドで閉じる");
    }

    /**
     * 不具合: 論理の側がまだ 1 度も確定していない間に、地の色だけの 1 枚を中身として出した。起動の計測（{@code first-frame}）がそれを中身の時刻と数え、
     * CPU で先に描く窓の遅れが見えなかった。
     */
    @Test
    void theClearColourIsNotTakenForTheContent() {
        CountDownLatch building = new CountDownLatch(1);
        try (WindowApp app = new WindowApp(system, clock)) {
            StandaloneHost view = new StandaloneHost(PAGE, 200, 100, SystemFonts.system(), LogicLoop.worker("window-content"));
            view.post(() -> {
                try {
                    assertTrue(building.await(30, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            });
            WindowedView win = app.open(WindowSpec.of("switch", 200, 100).visible(false).render(WindowSpec.Render.SOFTWARE), view, null);
            assertFalse(app.step(), "まだ組めていない中身は、描いたことにしない");
            assertEquals(List.of(), events);
            system.opened.get(0).resizeTo(240, 120);
            app.step();
            assertEquals(List.of("CPU"), events, "大きさが変われば、地の色を新しい大きさで出す");
            assertEquals(0xFFFFFFFF, win.renderer().backend().pixmap().pixels()[0]);
            building.countDown();
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
            while (!app.step()) assertTrue(System.nanoTime() < end, "中身が出ない");
            assertEquals(0xFF00FF00, win.renderer().backend().pixmap().pixels()[0]);
        }
    }

    /** GPU の用意は窓を開くのと同時に始まる（窓が開くのを待つと、重い頁の中身が前の版より遅れた）。 */
    @Test
    void theGpuIsPreparedWhileTheWindowOpens() {
        boolean[] started = new boolean[1];
        system.onOpen = () -> started[0] = upgrade != null;
        try (WindowApp app = new WindowApp(system, clock)) {
            open(app, WindowSpec.Render.AUTO);
            assertTrue(started[0]);
        }
    }

    @Test
    void aGpuReadyBeforeTheContentDrawsItFirst() {
        try (WindowApp app = new WindowApp(system, clock)) {
            WindowedView win = open(app, WindowSpec.Render.AUTO);
            prepared(app, win);
            assertTrue(app.step());
            assertEquals(List.of("つないだ", "GPU 200x100"), events, "CPU で 1 枚描いてからにしない");
        }
    }

    /** CPU が中身の最初の画素の命令を受けたところで、GPU の用意を終わらせる。CPU が受けた命令の数を返し続ける。 */
    private AtomicInteger preparedWhileTheCpuDraws(WindowApp app, WindowedView win) {
        AtomicInteger ops = new AtomicInteger();
        ((SoftwareRenderBackend) win.renderer().backend()).probe().attach(new RasterProbe.Sink() {
            @Override
            public void op(Op op) {
                ops.incrementAndGet();
                if (upgrade.mayPrepare.getCount() > 0) prepared(app, win);
            }

            @Override public void layer(RasterProbe.Layer kind, int[] region) { }
        });
        return ops;
    }

    /** 描いている間に GPU の用意が失敗しても、CPU の 1 枚はやめずに描き終える（初めから描き直さない）。 */
    @Test
    void aFailedGpuDoesNotInterruptTheCpuFrame() {
        try (WindowApp app = new WindowApp(system, clock)) {
            WindowedView win = open(app, WindowSpec.Render.AUTO);
            upgrade.cannotPrepare = new IllegalStateException("GL の無い環境");
            AtomicInteger ops = preparedWhileTheCpuDraws(app, win);
            assertTrue(app.step());
            assertEquals(List.of("CPU"), events);
            int once = ops.get();
            win.view().targetReplaced();
            ((SoftwareRenderBackend) win.renderer().backend()).invalidate();
            win.view().invalidate();
            assertTrue(app.step());
            assertEquals(once, ops.get() - once, "全面を 1 度描く分の命令だけを受けた");
            assertTrue(win.settled());
            assertFalse(win.onGpu());
        }
    }

    /**
     * 不具合: 一度描き始めた CPU の 1 枚は最後まで描いた。起動した直後の CPU の 1 枚は重い頁で数百 ms かかり、その間に GPU の用意が済んでも替われず、
     * 中身が出るのが GPU で開いていた前の版より遅れた（最大で 1129 ms 対 587 ms）。
     */
    @Test
    void aCpuFrameInProgressIsGivenUpWhenTheGpuIsReady() {
        try (WindowApp app = new WindowApp(system, clock)) {
            WindowedView win = open(app, WindowSpec.Render.AUTO);
            preparedWhileTheCpuDraws(app, win);
            assertTrue(app.step());
            assertEquals(List.of("つないだ", "GPU 200x100"), events, "描きかけの CPU の画素は出さず、同じ回に GPU で出す");
            assertTrue(win.onGpu());
        }
    }

    /** やめたのに GPU につなげなければ、CPU で初めから描き直す（描きかけの画素を残さない）。 */
    @Test
    void aGivenUpFrameIsDrawnAgainWhenTheGpuCannotBeAttached() {
        try (WindowApp app = new WindowApp(system, clock)) {
            WindowedView win = open(app, WindowSpec.Render.AUTO);
            upgrade.cannotAttach = new IllegalStateException("画素の形を決められない");
            preparedWhileTheCpuDraws(app, win);
            assertTrue(app.step());
            assertEquals("CPU", events.get(events.size() - 1));
            assertFalse(win.onGpu());
            int[] px = win.renderer().backend().pixmap().pixels();
            assertEquals(0xFF00FF00, px[0], "中身");
            assertEquals(0xFF0000FF, px[px.length - 1], "頁の地");
        }
    }

    @Test
    void aGpuThatCannotBePreparedLeavesTheWindowOnTheCpu() {
        try (WindowApp app = new WindowApp(system, clock)) {
            WindowedView win = open(app, WindowSpec.Render.AUTO);
            app.step();
            upgrade.cannotPrepare = new IllegalStateException("GL の無い環境");
            prepared(app, win);
            app.step();
            assertTrue(win.settled());
            assertFalse(win.onGpu());
            system.opened.get(0).resizeTo(300, 150);
            app.step();
            assertEquals(300, system.opened.get(0).lastW(), "CPU で描き続ける");
        }
        assertFalse(events.contains("つないだ"));
    }

    /** 面を渡さずに戻る口（契約の違反）でも、窓は待ち続けない。 */
    @Test
    void anUpgradeThatHandsNothingOverLeavesTheWindowOnTheCpu() {
        int[] woken = new int[1];
        system.upgrade = () -> new GpuUpgrade() {
            @Override public void prepare(Consumer<? super GpuSurface> use) { }
            @Override public void attach(PlatformWindow window) { throw new AssertionError(); }
        };
        try (WindowApp app = new WindowApp(system, clock)) {
            WindowedView win = open(app, WindowSpec.Render.AUTO);
            while (system.wakes.get() == woken[0]) Thread.onSpinWait();
            app.step();
            app.step();
            assertTrue(win.settled());
            assertFalse(win.onGpu());
        }
    }

    @Test
    void aGpuThatCannotBeAttachedIsGivenBackToTheThreadThatMadeIt() throws Exception {
        try (WindowApp app = new WindowApp(system, clock)) {
            WindowedView win = open(app, WindowSpec.Render.AUTO);
            app.step();
            upgrade.cannotAttach = new IllegalStateException("画素の形を決められない");
            prepared(app, win);
            app.step();
            assertTrue(upgrade.finished.await(30, TimeUnit.SECONDS));
            assertTrue(events.contains("面を閉じた（用意のスレッド）"), events.toString());
            assertFalse(win.onGpu());
            win.view().invalidate();
            system.opened.get(0).resizeTo(300, 150);
            app.step();
            assertEquals("CPU", events.get(events.size() - 1));
        }
    }

    @Test
    void closingWhileTheGpuIsPreparedClosesTheWindowFirst() {
        system.onPresent = w -> { };
        WindowApp app = new WindowApp(system, clock);
        open(app, WindowSpec.Render.AUTO);
        app.step();
        FakeWindowSystem.FakeWindow window = system.opened.get(0);
        Thread release = new Thread(() -> { // 窓が消えてから、用意を終わらせる
            while (!window.closed()) Thread.onSpinWait();
            events.add("窓が消えた");
            upgrade.mayPrepare.countDown();
        });
        release.start();
        window.requestClose();
        app.step();
        assertTrue(app.windows().isEmpty());
        assertEquals(List.of("窓が消えた", "面を閉じた（用意のスレッド）"), events);
        assertEquals(0, upgrade.finished.getCount(), "用意が終わるのを待って戻る");
        app.close();
    }

    @Test
    void aWindowResizedWhilePreparingSwitchesAtItsCurrentSize() {
        try (WindowApp app = new WindowApp(system, clock)) {
            WindowedView win = open(app, WindowSpec.Render.AUTO);
            app.step();
            system.opened.get(0).moveToScreen(1.5f);
            app.step();
            system.opened.get(0).resizeTo(480, 240);
            app.step();
            prepared(app, win);
            app.step();
            assertEquals("GPU 480x240", events.get(events.size() - 1));
            assertEquals(1.5f, win.renderer().backend().devicePixelRatio());
            system.opened.get(0).resizeTo(600, 300); // 替えた後も追う
            app.step();
            assertTrue(events.contains("GPU 600x300"), events.toString());
        }
    }

    @Test
    void aMinimizedWindowSwitchesWhenItIsShownAgain() {
        try (WindowApp app = new WindowApp(system, clock)) {
            WindowedView win = open(app, WindowSpec.Render.AUTO);
            app.step();
            system.opened.get(0).osDisplayState(WindowState.DisplayState.MINIMIZED);
            app.step();
            prepared(app, win);
            app.step();
            assertFalse(win.onGpu());
            system.opened.get(0).osDisplayState(WindowState.DisplayState.NORMAL);
            app.step();
            assertTrue(win.onGpu());
        }
    }

    /** OS が窓の大きさの変更の回しを握っている間（拍だけが届く）も替わる。 */
    @Test
    void theSwitchHappensInsideTheModalLoopOfTheOs() {
        try (WindowApp app = new WindowApp(system, clock)) {
            WindowedView win = open(app, WindowSpec.Render.AUTO);
            app.step();
            prepared(app, win);
            system.opened.get(0).osPulse();
            system.pollEvents();
            assertTrue(win.onGpu());
            assertEquals("GPU 200x100", events.get(events.size() - 1));
        }
    }

    @Test
    void windowsThatNameTheirRendererAreNotSwitched() {
        for (WindowSpec.Render render : List.of(WindowSpec.Render.SOFTWARE, WindowSpec.Render.GPU, WindowSpec.Render.VULKAN)) {
            upgrade = null;
            try (WindowApp app = new WindowApp(system, clock)) {
                WindowedView win = open(app, render);
                assertEquals(render, system.opened.get(system.opened.size() - 1).spec.render());
                assertTrue(win.settled());
                assertEquals(null, upgrade, render + ": 替える口を聞かない");
            }
        }
        system.upgrade = null; // 替えられない系（GLFW）には、AUTO のまま渡す
        try (WindowApp app = new WindowApp(system, clock)) {
            assertTrue(open(app, WindowSpec.Render.AUTO).settled());
            assertEquals(WindowSpec.Render.AUTO, system.opened.get(system.opened.size() - 1).spec.render());
        }
    }

    /** 起動の計測と訓練（{@code --close-after}）は、GPU に替わってから数える。 */
    @Test
    void theStartTimerCountsFromTheSwitch() {
        WindowApp app = new WindowApp(system, clock);
        open(app, WindowSpec.Render.AUTO);
        int[] waits = new int[1];
        system.onWait = () -> {
            if (++waits[0] == 3) prepared(app, app.windows().get(0));
        };
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        StandaloneViewer.runThenClose(app, clock, 20, new java.io.PrintStream(out, true));
        List<String> lines = out.toString().lines().map(l -> l.split(" ")[0]).toList();
        assertEquals(List.of("first-frame", "gpu-frame"), lines);
        app.close();
    }

    @Test
    void theRendererOfTheSwitchedWindowIsTheOnePreparedElsewhere() {
        try (WindowApp app = new WindowApp(system, clock)) {
            WindowedView win = open(app, WindowSpec.Render.AUTO);
            app.step();
            prepared(app, win);
            app.step();
            assertTrue(((GpuRenderBackend) win.renderer().backend()).surface() == upgrade.surface);
        }
    }
}
