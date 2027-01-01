package io.github.bulixengine.core.l5_host.native_window;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.test_support.FakeWindowSystem;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l5_host.EngineRuntime;
import io.github.bulixengine.core.l5_host.view_surface.ViewInternals;
import io.github.bulixengine.spi.image.SurfaceImage;
import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.frame.PixelSink;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.ViewLifecycleListener;
import io.github.bulixengine.api.WindowOpening;
import io.github.bulixengine.api.dom.Element;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * 公開の {@link View} を窓に出す（{@code View.Builder#openWindow(Consumer)}。BX-365I）: 初期化は最初の表示と入力の前に論理の側で 1 度だけ動き、
 * 窓の入力・大きさの変更・文書の差し替えは同じビューに届き、窓を閉じる・初期化が投げると作ったものを全て閉じる。窓の系は試験の窓
 * （{@link FakeWindowSystem}。時計は {@link Clock.Manual}）で、ビューの組み立てと拒否は公開の口と同じ道を通る。
 */
class ViewWindowTest {

    private static final String PAGE = "<html><body style='margin:0;background:#fff'>"
            + "<div id='box' style='position:absolute;left:0;top:0;width:60px;height:40px;background:#00f'></div>"
            + "<p id='msg' data-i18n='hello' style='position:absolute;left:0;top:50px'>?</p>"
            + "<img id='pic' src='red.png' style='position:absolute;left:100px;top:0;width:20px;height:20px'>"
            + "</body></html>";

    private final FakeWindowSystem system = new FakeWindowSystem(new Clock.Manual());

    /** 窓を開いて閉じるまで回す（{@code script} は窓が眠るたびに、論理の側を落ち着かせてから呼ぶ。窓を閉じたいときは偽を返す）。 */
    private void open(View.Builder builder, Consumer<? super View> setup, Script script) {
        AtomicReference<View> shown = new AtomicReference<>();
        java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
        AtomicInteger waits = new AtomicInteger();
        system.onWait = () -> {
            if (waits.incrementAndGet() > 2_000) throw new AssertionError("窓の筋書きが終わらない: view=" + shown.get() + " windows=" + system.opened.size() + (system.opened.isEmpty() ? "" : " presents=" + current().presents() + " closeReq=" + current().closeRequested()) + dump());
            await(started);
            View v = shown.get();
            if (v == null || v.isClosed()) return;
            settle(v);
            FakeWindowSystem.FakeWindow w = current();
            if (w.presents() > 1 && !w.closeRequested() && !script.step(v, w)) w.requestClose(); // 1 度目は、ビューを待つ間の地の色（BX-407B）
        };
        WindowOpening.open(builder, v -> {
            shown.set(v);
            started.countDown();
            setup.accept(v);
        }, (engine, spec, s) -> ViewWindow.open(system, system.clock, (EngineRuntime) engine, spec, s));
    }

    /** 今開いている（最後に開いた）試験の窓。 */
    private FakeWindowSystem.FakeWindow current() {
        return system.opened.get(system.opened.size() - 1);
    }

    private static String dump() {
        StringBuilder b = new StringBuilder();
        Thread.getAllStackTraces().forEach((t, st) -> {
            if (!t.getName().startsWith("bulix")) return;
            b.append(" || ").append(t.getName()).append(' ').append(t.getState());
            for (int i = 0; i < Math.min(12, st.length); i++) b.append(" <- ").append(st[i]);
        });
        return b.toString();
    }

    @FunctionalInterface
    private interface Script {
        /** 1 歩進める。偽で窓を閉じる。 */
        boolean step(View view, FakeWindowSystem.FakeWindow window);
    }

    /** 初期化が動き始めるまで待つ（最初の文書の構築は実時間がかかる。実時間で眠らず、来るまで待つ）。 */
    private static void await(java.util.concurrent.CountDownLatch started) {
        try {
            if (!started.await(30, TimeUnit.SECONDS)) throw new AssertionError("初期化が呼ばれない" + dump());
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    /** 論理の側の仕事を片付けるまで待つ（窓のスレッドから。論理はワーカー）。 */
    private static void settle(View v) {
        try {
            v.post(w -> { }).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    /** 論理の側で {@code q} を答える（窓のスレッドから DOM を読まない）。 */
    private static boolean onLogic(View v, java.util.function.BooleanSupplier q) {
        java.util.concurrent.atomic.AtomicBoolean out = new java.util.concurrent.atomic.AtomicBoolean();
        try {
            v.post(w -> out.set(q.getAsBoolean())).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        return out.get();
    }

    private static Element byId(View v, String id) {
        return v.window().getDocument().getElementById(id);
    }

    /**
     * 窓に出したビューの寿命の購読にも、窓が描いた回ごとに {@link ViewLifecycleListener#onFrame} が届く（BX-367F。外部利用例の実窓で、
     * 窓のビューには {@code View#frame} が無いので 1 度も届かなかった）。描いた回（{@code drew}）の数は窓が出した回の数と同じで、窓の
     * スレッドで知らせ、閉じた後は知らせない。
     */
    @Test
    void theWindowReportsEachFrameItDrawsToTheLifecycleListeners() {
        AtomicInteger drawn = new AtomicInteger();
        AtomicInteger presentsAtClose = new AtomicInteger(-1);
        AtomicInteger afterClose = new AtomicInteger();
        List<String> threads = new java.util.concurrent.CopyOnWriteArrayList<>();
        open(BulixEngine.html(PAGE).size(200, 100).lifecycleListener(new ViewLifecycleListener() {
            @Override
            public void onFrame(double nowMs, boolean drew) {
                if (presentsAtClose.get() >= 0) afterClose.incrementAndGet();
                if (drew) drawn.incrementAndGet();
                threads.add(Thread.currentThread().getName());
            }

            @Override
            public void onClosed() {
                presentsAtClose.set(current().presents());
            }
        }), v -> { }, (v, w) -> false); // 最初に描いた後の眠りで閉じる
        assertTrue(drawn.get() > 0, "窓が描いた回が届く");
        assertEquals(current().presents() - 1, drawn.get(), "描いた回の数は、窓が出した回から、ビューを待つ間の地の色の 1 回を引いた数");
        assertEquals(0, afterClose.get(), "閉じた後は知らせない");
        assertEquals(1, threads.stream().distinct().count(), "窓のスレッドで知らせる: " + threads.stream().distinct().toList());
    }

    /**
     * 初期化は最初の文書の後・最初の表示の前に、論理の側で 1 度だけ動き、その変更が最初に描いた文書に出る（文書を確定する前に窓が出すのは
     * 地の色〈白〉だけ。初期化の前の文書〈青い箱〉は 1 度も出さない）。
     */
    @Test
    void setupRunsOnceOnTheLogicSideBeforeTheFirstFrameAndItsChangesAreInTheFirstPixels() {
        List<String> seen = new ArrayList<>();
        java.util.concurrent.atomic.AtomicBoolean setupDone = new java.util.concurrent.atomic.AtomicBoolean();
        List<String> shown = new ArrayList<>();
        system.onPresent = w -> {
            int px = w.pixel(10, 10);
            if (px != 0xFFFFFF) shown.add(String.format("%06x", px) + (setupDone.get() ? "" : " 初期化の前")); // 白は文書の前の地の色
        };
        open(BulixEngine.html(PAGE).size(200, 100), v -> {
            seen.add(Thread.currentThread().getName());
            assertNotNull(byId(v, "box"), "最初の文書は初期化の前に組んである");
            byId(v, "box").setAttribute("style", "position:absolute;left:0;top:0;width:60px;height:40px;background:#f00");
            setupDone.set(true);
        }, (v, w) -> shown.isEmpty() && w.presents() < 50); // 文書を描くまで回す
        assertEquals(1, seen.size(), "初期化は 1 度だけ");
        assertTrue(seen.get(0).startsWith("bulix-view-logic"), "論理の側（ワーカー）で呼ぶ: " + seen);
        assertFalse(shown.isEmpty(), "文書を描いた");
        assertEquals(List.of("ff0000"), shown.stream().distinct().toList(), "描いた文書は全て初期化の後のもの");
        assertTrue(current().closed(), "窓を閉じた");
    }

    /** 窓の入力は同じビューの DOM に届き、押すたびに 1 度ずつ数え、ビューの書体・画像・翻訳の設定が窓の表示に出る。 */
    @Test
    void windowInputReachesTheSameViewAndTheBuilderResourcesAreUsed() {
        AtomicInteger clicks = new AtomicInteger();
        AtomicInteger steps = new AtomicInteger(), pressed = new AtomicInteger();
        int[] red = new int[16];
        java.util.Arrays.fill(red, 0xFFFF0000);
        AtomicReference<String> text = new AtomicReference<>();
        open(BulixEngine.html(PAGE).size(200, 100)
                        .images(src -> src.equals("red.png") ? SurfaceImage.of(4, 4, red) : null)
                        .i18n(key -> key.equals("hello") ? "こんにちは" : key),
                v -> {
                    text.set(byId(v, "msg").getTextContent());
                    byId(v, "box").addEventListener("click", e -> clicks.incrementAndGet());
                },
                (v, w) -> {
                    boolean waiting = steps.incrementAndGet() < 200;
                    if (pressed.get() < 2 && pressed.get() == clicks.get()) { // 前のクリックが届いてから次を押す
                        pressed.incrementAndGet();
                        w.click(10, 10);
                        return true;
                    }
                    boolean painted = w.pixel(110, 10) == 0xFF0000;
                    if (!painted) ViewInternals.awaitLocalImages(v); // 画像は背景で写し、届いたら次の歩で描き直す（BX-396）。歩の数で写しの速さを測らない
                    assertTrue(waiting || painted, "ビューの画像の読み方で描く: " + Integer.toHexString(w.pixel(110, 10)));
                    return waiting && !(painted && clicks.get() >= 2);
                });
        assertEquals("こんにちは", text.get(), "翻訳は初期化の前の文書に当ててある");
        assertEquals(2, clicks.get(), "1 回押すごとに 1 度");
    }

    /** ビューに入れた拡張の書体（字形をホストが描く）も窓の描画器が描く（窓の描画器はビューの書体の解決を使う）。 */
    @Test
    void anExtensionFontIsDrawnByTheWindow() {
        int ink = 0xFF00C000;
        io.github.bulixengine.spi.font.HostFont box = new io.github.bulixengine.spi.font.HostFont() {
            @Override public float unitsPerEm() { return 10f; }
            @Override public float ascent() { return 8f; }
            @Override public float descent() { return 2f; }
            @Override public float advance(String text, boolean bold) { return text.length() * 6f; }

            @Override
            public io.github.bulixengine.spi.element.HostDrawing draw(io.github.bulixengine.spi.font.HostTextRun run) {
                int[] px = new int[run.pixelWidth() * run.pixelHeight()];
                java.util.Arrays.fill(px, ink);
                return io.github.bulixengine.spi.element.HostDrawing.pixels(SurfaceImage.of(run.pixelWidth(), run.pixelHeight(), px));
            }
        };
        AtomicInteger step = new AtomicInteger();
        List<String> seen = new ArrayList<>();
        open(BulixEngine.html("<html><body style='margin:0;background:#fff'>"
                        + "<span style='position:absolute;left:0;top:0;font-family:box;font-size:20px;line-height:20px'>MMMM</span></body></html>")
                        .size(200, 100)
                        .extension(ctx -> ctx.resources().fonts(name -> name.equals("box") ? box : null)),
                v -> { },
                (v, w) -> {
                    seen.add(Integer.toHexString(w.pixel(20, 10)));
                    return w.pixel(20, 10) != (ink & 0xFFFFFF) && step.incrementAndGet() < 50;
                });
        assertEquals(Integer.toHexString(ink & 0xFFFFFF), seen.get(seen.size() - 1), "拡張の書体の字形を窓に描いた: " + seen);
    }

    /** 公開 API だけの見本（電源のボタン・空の文書の Signals のカウンター）が窓の入力で動く。 */
    @Test
    void thePublicApiSamplesRespondToWindowClicks() {
        List<String> power = new ArrayList<>();
        clickTwice(BulixEngine.html(io.github.bulixengine.demo.public_api_examples.WindowSamples.POWER_PAGE).size(400, 300),
                io.github.bulixengine.demo.public_api_examples.WindowSamples::power, "power", v -> {
                    Element b = byId(v, "power");
                    power.add(b.getTextContent() + (b.getClassList().contains("active") ? "+active" : ""));
                });
        assertEquals(List.of("OFF", "ON+active", "OFF"), power, "押すたびに入れ替わる");

        List<String> counter = new ArrayList<>();
        clickTwice(BulixEngine.empty().size(320, 200), io.github.bulixengine.demo.public_api_examples.WindowSamples::counter, "increment",
                v -> counter.add(byId(v, "count").getTextContent()));
        assertEquals(List.of("Count: 0", "Count: 1", "Count: 2"), counter, "押すたびに 1 増える");
    }

    /** 窓を開き、要素 {@code target} の中ほどを 2 回押す（押す前と押した後ごとに論理の側で {@code record} を呼ぶ）。 */
    private void clickTwice(View.Builder builder, Consumer<View> setup, String target, Consumer<View> record) {
        AtomicInteger recorded = new AtomicInteger();
        open(builder, setup, (v, w) -> {
            int n = recorded.get();
            if (n == 3) return false;
            AtomicReference<io.github.bulixengine.api.dom.DOMRect> r = new AtomicReference<>();
            int before = n;
            onLogic(v, () -> {
                record.accept(v);
                r.set(byId(v, target).getBoundingClientRect());
                return true;
            });
            recorded.incrementAndGet();
            if (before < 2) w.click(r.get().getX() + r.get().getWidth() / 2, r.get().getY() + r.get().getHeight() / 2);
            return true;
        });
    }

    /** 窓は後ろを透かさない: 地の色（既定は透明）は白の上に重ねる。何も塗らない頁は白地で出る（透明のままだと黒く出た）。 */
    @Test
    void theWindowBackgroundIsTheClearColorOverWhite() {
        assertEquals(0xFFFFFFFF, ViewWindow.overWhite(0x00000000));
        assertEquals(0xFF123456, ViewWindow.overWhite(0xFF123456));
        assertEquals(0xFF7F7F7F, ViewWindow.overWhite(0x80000000), "半ば透けた黒は灰");
        List<Integer> seen = new ArrayList<>();
        open(BulixEngine.html("<html><body style='margin:0'><div id='box' style='width:20px;height:20px;background:#00f'></div></body></html>")
                .size(100, 60), v -> { }, (v, w) -> {
                    seen.add(w.pixel(80, 40));
                    return w.pixel(5, 5) != 0x0000FF && seen.size() < 50;
                });
        assertEquals(0xFFFFFF, seen.get(seen.size() - 1), "何も塗らない所は白");
    }

    /** 利用者が窓の大きさを変えると、ビューの大きさと寿命の通知が窓に従う。ビューから大きさを変える・描く口は断る。 */
    @Test
    void windowResizeDrivesTheViewAndTheDrawingEntryPointsAreRefused() {
        List<String> resized = new ArrayList<>();
        List<String> refused = new ArrayList<>();
        AtomicInteger step = new AtomicInteger();
        open(BulixEngine.html(PAGE).size(200, 100), v -> v.addLifecycleListener(new ViewLifecycleListener() {
            @Override
            public void onResized(int width, int height) {
                resized.add(width + "x" + height);
            }
        }), (v, w) -> {
            switch (step.getAndIncrement()) {
                case 0 -> {
                    assertEquals(200, v.width());
                    for (Runnable r : List.<Runnable>of(() -> v.resize(10, 10), () -> v.frame(0, true), v::pixels,
                            () -> v.stepLogic(0), () -> v.openOutput(1f))) {
                        refused.add(assertThrows(IllegalStateException.class, r::run).getMessage());
                    }
                    w.resizeTo(320, 180);
                    return true;
                }
                default -> {
                    return v.width() != 320 && step.get() < 50;
                }
            }
        });
        assertEquals(List.of("320x180"), resized, "窓の大きさの変更は 1 度だけ知らせる");
        assertEquals(5, refused.size());
        assertTrue(refused.stream().allMatch(m -> m.contains("openWindow")), refused.toString());
    }

    /** 文書を替えても初期化は呼び直さず、差し替えた文書の登録は onLoaded で行う。 */
    @Test
    void loadingAnotherDocumentDoesNotRunSetupAgainAndOnLoadedReRegisters() {
        AtomicInteger setups = new AtomicInteger(), clicks = new AtomicInteger(), loaded = new AtomicInteger();
        AtomicInteger step = new AtomicInteger();
        open(BulixEngine.html(PAGE).size(200, 100), v -> {
            setups.incrementAndGet();
            v.addLifecycleListener(new ViewLifecycleListener() {
                @Override
                public void onLoaded() {
                    loaded.incrementAndGet();
                    Element b = byId(v, "box2");
                    if (b != null) b.addEventListener("click", e -> clicks.incrementAndGet());
                }
            });
        }, (v, w) -> {
            int s = step.getAndIncrement();
            if (s == 0) {
                v.post(win -> v.load("<html><body style='margin:0'><div id='box2' style='width:50px;height:50px;background:#0f0'></div>"
                        + "</body></html>"));
                return true;
            }
            if (!onLogic(v, () -> byId(v, "box2") != null) || loaded.get() == 0) return s < 50;
            if (clicks.get() == 0) {
                if (s % 4 == 1) w.click(10, 10);
                return s < 50;
            }
            return false;
        });
        assertEquals(1, setups.get(), "初期化は最初の文書の 1 度だけ");
        assertTrue(loaded.get() >= 1, "差し替えを知らせた");
        assertEquals(1, clicks.get(), "差し替えた文書の登録に入力が届く");
    }

    /** 初期化の例外はそのまま投げ、窓・ビュー・専用のエンジンを閉じる。検査例外は IllegalStateException で包む。 */
    @Test
    void aFailingSetupClosesEverythingAndRethrows() {
        IllegalArgumentException boom = new IllegalArgumentException("boom");
        AtomicReference<View> shown = new AtomicReference<>();
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () -> open(BulixEngine.html(PAGE), v -> {
            shown.set(v);
            throw boom;
        }, (v, w) -> true));
        assertSame(boom, thrown);
        assertTrue(shown.get().isClosed(), "ビューを閉じた");
        assertTrue(shown.get().engine().isClosed(), "専用のエンジンを閉じた");
        assertTrue(system.opened.isEmpty() || current().closed(), "窓を閉じた");

        IllegalStateException wrapped = assertThrows(IllegalStateException.class,
                () -> open(BulixEngine.html(PAGE), v -> sneaky(new java.io.IOException("io")), (v, w) -> true));
        assertTrue(wrapped.getCause() instanceof java.io.IOException, String.valueOf(wrapped.getCause()));
    }

    /**
     * 初期化が投げた {@link java.util.concurrent.CancellationException} も呼び手へ返す（BX-367A。前はビューを閉じて取り消した仕事と
     * 区別できず、openWindow が正常に戻った）。初期化の前に窓を閉じた取り消しは、これまでどおり例外にしない。
     */
    @Test
    void aCancellationThrownBySetupReachesTheCallerAndIsNotMistakenForClosing() {
        java.util.concurrent.CancellationException stop = new java.util.concurrent.CancellationException("stop");
        AtomicReference<View> shown = new AtomicReference<>();
        var thrown = assertThrows(java.util.concurrent.CancellationException.class, () -> open(BulixEngine.html(PAGE), v -> {
            shown.set(v);
            throw stop;
        }, (v, w) -> true));
        assertSame(stop, thrown, "利用者の初期化が投げた取り消しはそのまま");
        assertTrue(shown.get().isClosed(), "ビューを閉じた");
        assertTrue(shown.get().engine().isClosed(), "専用のエンジンを閉じた");

        AtomicInteger setups = new AtomicInteger();
        open(BulixEngine.html(PAGE), v -> setups.incrementAndGet(), (v, w) -> false); // 窓を閉じて終わる: 例外にしない
        assertEquals(1, setups.get());
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> void sneaky(Throwable t) throws T {
        throw (T) t;
    }

    /** 渡したエンジンは窓を閉じても残り、その他のビューも使える。同じエンジンで窓を開き直せ、閉じた後は知らせない。 */
    @Test
    void aSharedEngineSurvivesAndCanOpenTheWindowAgain() {
        try (BulixEngine engine = BulixEngine.builder().build(); View other = engine.createView().html(PAGE).manualTime().build()) {
            List<String> events = new ArrayList<>();
            for (int round = 0; round < 2; round++) {
                int r = round;
                AtomicReference<View> shown = new AtomicReference<>();
                open(engine.createView().html(PAGE).size(200, 100), v -> {
                    shown.set(v);
                    v.addLifecycleListener(new ViewLifecycleListener() {
                        @Override
                        public void onFrame(double nowMs, boolean drew) {
                            events.add("frame" + r);
                        }

                        @Override
                        public void onClosed() {
                            events.add("closed" + r);
                        }
                    });
                }, (v, w) -> false);
                assertTrue(shown.get().isClosed(), "窓のビューは閉じた");
                int after = events.size();
                shown.get().requestFrame();
                assertEquals(after, events.size(), "閉じた後は知らせない");
                assertEquals("closed" + r, events.get(events.size() - 1));
            }
            assertFalse(engine.isClosed(), "渡したエンジンは残す");
            assertEquals(List.of(other), engine.views(), "窓のビューはエンジンの一覧から抜けた");
            assertTrue(other.frame(0, true), "その他のビューは使える");
        }
    }

    /** 窓と併用できない指定は、窓を開く前に理由つきで断る（専用のエンジンも残さない）。 */
    @Test
    void optionsTheWindowDecidesAreRejectedBeforeOpening() {
        AtomicInteger opened = new AtomicInteger();
        WindowOpening.Opener opener = (engine, spec, s) -> opened.incrementAndGet();
        PixelSink sink = (argb, width, height) -> { };
        for (View.Builder b : List.of(BulixEngine.html(PAGE).manualTime(), BulixEngine.html(PAGE).sink(sink))) {
            IllegalStateException e = assertThrows(IllegalStateException.class, () -> WindowOpening.open(b, v -> { }, opener));
            assertTrue(e.getMessage().contains("openWindow"), e.getMessage());
        }
        assertThrows(NullPointerException.class, () -> WindowOpening.open(BulixEngine.html(PAGE), null, opener));
        assertEquals(0, opened.get(), "窓を開いていない");
    }
}
