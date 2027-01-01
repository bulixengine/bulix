package io.github.bulixengine.core.l5_host.native_window;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.ViewLifecycleListener;
import io.github.bulixengine.api.WindowOpening;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.input.KeyCodes;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l5_host.EngineRuntime;
import io.github.bulixengine.spi.Extension;
import io.github.bulixengine.spi.window.PlatformWindow;
import io.github.bulixengine.spi.window.WindowEvents;
import io.github.bulixengine.spi.window.WindowSpec;
import io.github.bulixengine.spi.window.WindowState;
import io.github.bulixengine.spi.window.WindowSystem;
import io.github.bulixengine.test_support.FakeWindowSystem;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * 窓とビューを同時に用意する（BX-407B。{@code View.Builder#openWindow}）: 窓はビューを待たずに開いて地の色を出し、待つ間の入力は初期化の後に順に
 * 届く。窓・ビュー・初期化のどれが失敗しても、どちらが先に出来ても、残る物は無く、呼び手へ届く例外は 1 つずつ作っていたときと同じ。
 *
 * <p>ビューの用意は、ビューに入れた拡張（{@link Extension#install}。ビューを作るスレッドで動く）で止める・投げさせる。</p>
 */
@Timeout(60)
class WindowOpensFirstTest {
    private static final String PAGE = "<html><body style='margin:0;background:#00f'><input id='in' style='position:absolute;left:0;top:0;width:80px;height:20px'></body></html>";

    private final FakeWindowSystem system = new FakeWindowSystem(new Clock.Manual());
    /** ビューを作り始めた・作ってよい。 */
    private final CountDownLatch making = new CountDownLatch(1), mayMake = new CountDownLatch(1);
    private final AtomicReference<Thread> maker = new AtomicReference<>();
    private final AtomicInteger closedViews = new AtomicInteger();
    private final List<String> order = new CopyOnWriteArrayList<>();

    /** ビューを作るスレッドを {@link #mayMake} まで止め、続けて {@code then} を行う拡張。 */
    private Extension slow(Runnable then) {
        return ctx -> {
            maker.set(Thread.currentThread());
            making.countDown();
            await(mayMake);
            then.run();
        };
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(30, TimeUnit.SECONDS), "待っていたことが起きない");
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private View.Builder page(Extension extension) {
        return BulixEngine.html(PAGE).size(200, 100).clearColor(0xFF112233).extension(extension).lifecycleListener(new ViewLifecycleListener() {
            @Override
            public void onClosed() {
                closedViews.incrementAndGet();
                order.add("ビューを閉じた");
            }
        });
    }

    private void open(View.Builder builder, Consumer<? super View> setup, WindowSystem windows) {
        WindowOpening.open(builder, setup, (engine, spec, s) -> ViewWindow.open(windows, system.clock, (EngineRuntime) engine, spec, s));
    }

    private FakeWindowSystem.FakeWindow window() {
        return system.opened.get(0);
    }

    @Test
    void theWindowShowsItsBackgroundAndAnswersWhileTheViewIsBeingMade() {
        Thread caller = Thread.currentThread();
        ClassLoader loader = caller.getContextClassLoader();
        List<Integer> colors = new ArrayList<>();
        List<String> keys = new CopyOnWriteArrayList<>();
        AtomicReference<View> view = new AtomicReference<>();
        AtomicInteger waits = new AtomicInteger();
        List<Object> facts = new CopyOnWriteArrayList<>();
        system.onPresent = w -> colors.add(w.pixel(150, 80));
        system.onWait = () -> {
            int n = waits.incrementAndGet();
            if (n == 1) { // 窓は開いていて、ビューはまだ無い
                await(making);
                assertEquals(1, system.opened.size());
                assertEquals(List.of(0x112233), colors, "中身の前は地の色");
                window().resizeTo(240, 120);
                for (int i = 0; i < 5; i++) window().move(i, 10);
                window().click(10, 10);
                window().type("ab");
                window().key(KeyCodes.ENTER, true);
                window().osDisplayState(WindowState.DisplayState.MAXIMIZED);
            } else if (n == 2) {
                assertEquals(List.of(0x112233, 0x112233), colors, "大きさを変えたら、地の色で塗り直す");
                assertEquals(240, window().lastW());
                assertEquals(0, order.size(), "ビューが無い間は何も届かない");
                mayMake.countDown();
            } else if (colors.contains(0x0000FF) && view.get() != null && keys.size() >= 3) {
                window().requestClose();
            }
        };
        open(page(slow(() -> facts.add(Thread.currentThread().getContextClassLoader() == loader))), v -> {
            view.set(v);
            order.add("初期化");
            facts.add(v.window().getDocument().getElementById("in") != null);
            v.window().getDocument().getElementById("in").addEventListener("input", e -> order.add("入力 " + ((HTMLInputElement) e.getTarget()).getValue()));
            v.window().getDocument().getElementById("in").addEventListener("keydown", e -> keys.add("keydown"));
            v.window().getDocument().getElementById("in").addEventListener("click", e -> keys.add("click"));
            v.window().getDocument().getElementById("in").addEventListener("input", e -> keys.add("input"));
        }, system);
        assertNotSame(caller, maker.get(), "ビューは別のスレッドで作る");
        assertEquals(List.of(true, true), facts, "資源は呼んだスレッドのクラスローダーで引き、文書は初期化の前に組んである");
        assertEquals(List.of("初期化", "入力 a", "入力 ab", "ビューを閉じた"), order, "待つ間の入力は、初期化の後に順に届く");
        assertEquals("click", keys.get(0), "押してから打つ: " + keys);
        assertEquals(240, view.get().width(), "待つ間に変わった大きさ");
        assertTrue(window().closed());
    }

    @Test
    void theWindowMayBeSlowerThanTheView() {
        CountDownLatch made = new CountDownLatch(1);
        mayMake.countDown();
        AtomicInteger setups = new AtomicInteger();
        system.onWait = () -> {
            if (window().presents() > 1) window().requestClose();
        };
        open(page(slow(() -> { })), v -> {
            setups.incrementAndGet();
            made.countDown();
        }, new Windows(() -> await(made))); // 窓は、ビューと初期化が済むまで開かない
        assertEquals(1, setups.get());
        assertEquals(List.of("ビューを閉じた"), order);
        assertTrue(window().closed());
    }

    @Test
    void closingTheWindowBeforeTheViewExistsEndsQuietly() {
        AtomicInteger setups = new AtomicInteger();
        system.onWait = () -> {
            await(making);
            window().requestClose();
        };
        Windows windows = new Windows(() -> { });
        windows.onClose = () -> {
            order.add(window().closed() ? "窓を先に閉じた" : "窓が残っている");
            mayMake.countDown();
        };
        open(page(slow(() -> { })), v -> setups.incrementAndGet(), windows);
        assertEquals(List.of("窓を先に閉じた", "ビューを閉じた"), order, "窓はすぐ消え、作りかけのビューは出来てから閉じる");
        assertEquals(1, window().presents(), "地の色だけを出した");
        assertTrue(setups.get() <= 1);
    }

    @Test
    void aFailingWindowClosesTheViewThatIsStillBeingMade() {
        IllegalStateException broken = new IllegalStateException("窓を開けない");
        IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> open(page(slow(() -> { })), v -> { }, new Windows(() -> {
            await(making);
            mayMake.countDown();
            throw broken;
        })));
        assertSame(broken, thrown);
        assertEquals(0, thrown.getSuppressed().length);
        assertEquals(List.of("ビューを閉じた"), order);
        assertTrue(system.opened.isEmpty());
        assertFalse(maker.get().isAlive(), "用意のスレッドは戻る前に終わる");
    }

    @Test
    void aFailingViewClosesTheWindowThatIsAlreadyOpen() {
        IllegalArgumentException broken = new IllegalArgumentException("ビューを作れない");
        system.onWait = mayMake::countDown;
        Throwable thrown = assertThrows(Throwable.class, () -> open(page(slow(() -> { throw broken; })), v -> { }, system));
        Throwable before = assertThrows(Throwable.class, () -> BulixEngine.html(PAGE).extension(ctx -> { throw broken; }).build());
        assertEquals(before.getClass(), thrown.getClass(), "ビューだけを作るときと同じ例外");
        assertEquals(before.getMessage(), thrown.getMessage());
        assertSame(broken, thrown == broken ? thrown : thrown.getCause());
        assertTrue(window().closed());
        assertFalse(maker.get().isAlive());
    }

    @Test
    void whenBothFailTheViewsFailureWinsAndKeepsTheWindows() {
        IllegalArgumentException view = new IllegalArgumentException("ビューを作れない");
        IllegalStateException window = new IllegalStateException("窓を開けない");
        Throwable thrown = assertThrows(Throwable.class, () -> open(page(slow(() -> { throw view; })), v -> { }, new Windows(() -> {
            await(making);
            mayMake.countDown();
            throw window;
        })));
        assertSame(view, thrown == view ? thrown : thrown.getCause(), "前は、ビューを作ってから窓を開いた");
        assertSame(window, thrown.getSuppressed()[0]);
    }

    /** OS が窓の移動の回しを握っている間（拍だけが届く）も、出来た中身を出す。 */
    @Test
    void theViewAppearsEvenWhileTheUserDragsTheWindow() {
        List<Integer> colors = new ArrayList<>();
        system.onPresent = w -> colors.add(w.pixel(150, 80));
        AtomicInteger waits = new AtomicInteger();
        system.onWait = () -> {
            if (waits.incrementAndGet() > 1) {
                window().requestClose();
                return;
            }
            mayMake.countDown();
            WindowEvents modal = modalEvents.get();
            for (int i = 0; i < 100_000 && !colors.contains(0x0000FF); i++) { // OS の回しの中: pollEvents へは戻らない
                modal.pulse();
                Thread.onSpinWait();
                if (i % 64 == 0) java.util.concurrent.locks.LockSupport.parkNanos(1_000_000);
            }
        };
        open(page(slow(() -> { })), v -> { }, new Windows(() -> { }));
        assertTrue(colors.contains(0x0000FF), "拍で中身を出した: " + colors);
        assertEquals(List.of("ビューを閉じた"), order);
    }

    private final AtomicReference<WindowEvents> modalEvents = new AtomicReference<>();

    /** 窓を開く前に {@code beforeOpen} を行う窓の系（中身は {@link FakeWindowSystem}）。 */
    private final class Windows implements WindowSystem {
        private final Runnable beforeOpen;
        Runnable onClose = () -> { };

        Windows(Runnable beforeOpen) {
            this.beforeOpen = beforeOpen;
        }

        @Override public String name() { return "slow"; }
        @Override public boolean available() { return true; }

        @Override
        public PlatformWindow open(WindowSpec spec, WindowEvents events) {
            beforeOpen.run();
            modalEvents.set(events);
            return system.open(spec, events);
        }

        @Override public void pollEvents() { system.pollEvents(); }
        @Override public void waitEvents(long timeoutMs) { system.waitEvents(timeoutMs); }
        @Override public void wakeUp() { system.wakeUp(); }
        @Override public void close() { onClose.run(); }
    }
}
