package io.github.bulixengine.api.view_lifetime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.ViewLifecycleListener;
import io.github.bulixengine.api.dom.Window;
import io.github.bulixengine.api.frame.ResourceUsage;
import io.github.bulixengine.core.l3_layout.LayoutTaskPool;
import io.github.bulixengine.test_support.Inputs;
import io.github.bulixengine.test_support.ThreadWaits;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * 計画書 §2.5 の BX-360: エンジンとビューの寿命・所有と実行順。
 *
 * <ul>
 *   <li>エンジンが作業スレッド・総予算を持ち、ビューは作ったエンジンの池で並列に動く（プロセスの既定の池を変えない）。</li>
 *   <li>エンジンを閉じると子のビューを先に閉じる。{@link BulixEngine#html} のビューは閉じると専用のエンジンも閉じる。どれも 2 度閉じてよく、
 *       予算に残る勘定と使用量は 0（二重解放 0）。</li>
 *   <li>{@link View#load} は前の文書のタイマー・rAF・ハンドラ・{@code @font-face} を終え、新しい {@link Window} にする（遅れた知らせ 0）。</li>
 *   <li>呼び手方式とワーカー方式で、手動の時計の下のイベントの順と時刻・文書の結果が一致する。DOM は論理の側だけ、装置は描画の側だけ。</li>
 *   <li>閉じた後は寿命の通知・タイマー・rAF・ハンドラ・{@link View#post} の仕事が動かない（終了後の通知 0）。</li>
 * </ul>
 */
class ViewOwnershipTest {
    private static final String PAGE = "<html><body style='margin:0;background:#fff'><button id='b' style='width:80px;height:30px'>go</button>"
            + "<div id='out'>-</div></body></html>";
    private static final String AHEM = dataUrl("/wpt/smoke/tree/fonts/Ahem.ttf");

    private static String dataUrl(String resource) {
        try (InputStream in = ViewOwnershipTest.class.getResourceAsStream(resource)) {
            if (in == null) throw new IllegalStateException("試験の書体が無い: " + resource);
            return "data:font/ttf;base64," + Base64.getEncoder().encodeToString(in.readAllBytes());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- エンジンの所有 ----

    @Test
    void engineOwnsItsWorkersAndViewsRunOnThem() {
        int global = LayoutTaskPool.workerCount();
        int mine = global == 3 ? 2 : 3;
        try (BulixEngine engine = BulixEngine.builder().workerThreads(mine).build();
             BulixEngine serial = BulixEngine.builder().workerThreads(1).build()) {
            assertEquals(mine, engine.workerThreads());
            assertEquals(1, serial.workerThreads());
            View a = engine.createView().html(PAGE).size(120, 60).build();
            View b = serial.createView().html(PAGE).size(120, 60).build();
            List<Integer> seen = Collections.synchronizedList(new ArrayList<>());
            a.post(w -> seen.add(LayoutTaskPool.workerCount())).join();
            b.post(w -> seen.add(LayoutTaskPool.workerCount())).join();
            assertEquals(List.of(mine, 1), seen, "論理の側の並列の区間はビューのエンジンの池で動く");
            assertEquals(global, LayoutTaskPool.workerCount(), "プロセスの既定の池は変えない");
            a.frame(0, true);
            b.frame(0, true);
            assertArrayEquals(a.pixels(), b.pixels(), "結果は作業スレッドの数に依らない");
            assertSame(engine, a.engine());
            assertEquals(List.of(a), engine.views());
        }
    }

    @Test
    void closingTheEngineClosesItsViewsFirstAndNothingIsFreedTwice() {
        BulixEngine engine = BulixEngine.builder().build();
        List<String> log = Collections.synchronizedList(new ArrayList<>());
        View a = engine.createView().html(PAGE).size(100, 50).build();
        View b = engine.createView().html(PAGE).size(100, 50).build();
        for (var v : List.of(a, b)) {
            String name = v == a ? "a" : "b";
            v.addLifecycleListener(new ViewLifecycleListener() {
                @Override public void onClosed() { log.add(name + ":closed engine=" + engine.isClosed()); }
            });
            v.frame(0, true);
        }
        assertEquals(2, engine.budget().usage().views());
        assertTrue(engine.budget().usage().cpuBytes() > 0);
        engine.close();
        assertEquals(List.of("a:closed engine=true", "b:closed engine=true"), log, "子のビューを作った順に、エンジンより先に閉じる");
        assertTrue(a.isClosed() && b.isClosed());
        assertEquals(List.of(), engine.views());
        a.close(); // 2 度目は何もしない
        engine.close();
        ResourceUsage end = engine.budget().usage();
        assertEquals(0, end.views(), "勘定は残らない: " + end);
        assertEquals(0, end.cpuBytes() + end.gpuBytes(), "使用量は 0（二重に返して負にならない）: " + end);
        assertEquals(2, log.size(), "閉じた通知は 1 度だけ");
        assertThrows(IllegalStateException.class, engine::createView, "閉じたエンジンにビューは作れない");
    }

    @Test
    void aViewBuiltFromHtmlClosesItsDedicatedEngine() {
        View v = BulixEngine.html(PAGE).size(80, 40).build();
        BulixEngine engine = v.engine();
        assertFalse(engine.isClosed());
        assertEquals(List.of(v), engine.views());
        v.close();
        assertTrue(engine.isClosed(), "専用のエンジンはビューと一緒に閉じる");
        v.close();
        try (BulixEngine shared = BulixEngine.builder().build()) {
            View x = shared.createView().html(PAGE).build();
            x.close();
            assertFalse(shared.isClosed(), "共有のエンジンはビューを閉じても続く");
        }
    }

    // ---- 文書の世代 ----

    @Test
    void loadingEndsTheOldDocumentsTimersHandlersAndFonts() {
        String fontDoc = "<html><head><style>@font-face{font-family:'Gen Face';src:url(" + AHEM + ")}"
                + "#w{font:20px 'Gen Face', monospace;white-space:pre}</style></head><body><span id='w'>XXXX</span>" + PAGE.substring(PAGE.indexOf("<button"));
        String plainDoc = "<html><head><style>#w{font:20px 'Gen Face', monospace;white-space:pre}</style></head><body><span id='w'>XXXX</span>"
                + PAGE.substring(PAGE.indexOf("<button"));
        float plainWidth;
        try (View plain = BulixEngine.html(plainDoc).size(200, 80).manualTime().build()) {
            plain.frame(0, true);
            plainWidth = (float) plain.window().getDocument().getElementById("w").getBoundingClientRect().getWidth();
        }
        List<String> log = new ArrayList<>();
        try (View v = BulixEngine.html(fontDoc).size(200, 80).manualTime().build()) {
            v.state().set("kept", "yes");
            v.frame(0, true);
            Window first = v.window();
            var oldDoc = first.getDocument();
            assertEquals(80f, oldDoc.getElementById("w").getBoundingClientRect().getWidth(), 0.5f, "Ahem は 1 字 1em");
            v.window().setTimeout(() -> log.add("old timeout"), 50);
            v.window().requestAnimationFrame(t -> log.add("old raf"));
            oldDoc.getElementById("b").addEventListener("click", e -> log.add("old click"));

            v.load(plainDoc);
            Window second = v.window();
            assertNotSame(first, second, "文書を替えると新しい Window");
            assertSame(oldDoc, first.getDocument(), "前の Window は前の文書を指したまま");
            assertNotSame(oldDoc, second.getDocument());
            for (long t = 16; t <= 200; t += 16) v.frame(t, true);
            click(v, 40, 35); // 新しい文書のボタン（前の文書のハンドラは前のボタンにある）
            v.frame(216, true);
            assertEquals(List.of(), log, "前の文書のタイマー・rAF・ハンドラは動かない");
            assertEquals(plainWidth, second.getDocument().getElementById("w").getBoundingClientRect().getWidth(), 0.01f,
                    "前の文書の @font-face は次の文書に残らない");
            assertEquals("yes", v.state().get("kept"), "ビューに置いたモデルは残る");
        }
    }

    // ---- 実行順とスレッドの条件 ----

    /** 呼び手方式とワーカー方式で同じ台本を流した記録（イベントの順と時刻・文書の結果）。 */
    private static List<String> script(boolean worker) {
        List<String> log = Collections.synchronizedList(new ArrayList<>());
        View.Builder b = BulixEngine.html(PAGE).size(160, 80).manualTime();
        if (worker) b.workerThread();
        try (View v = b.build()) {
            settle(v.post(w -> {
                var doc = w.getDocument();
                doc.getElementById("b").addEventListener("click", e -> {
                    log.add("click@" + (long) e.getTimeStamp());
                    doc.getElementById("out").setTextContent("clicked");
                });
                v.window().setTimeout(() -> log.add("timeout@" + v.window().getDocument().getElementById("out").getTextContent()), 40);
                v.window().requestAnimationFrame(t -> log.add("raf@" + (long) t));
                int[] n = {0};
                int[] id = {0};
                id[0] = v.window().setInterval(() -> {
                    log.add("interval#" + ++n[0]);
                    if (n[0] == 3) v.window().clearInterval(id[0]);
                }, 30);
            }));
            long t = 0;
            for (int f = 0; f < 8; f++) {
                if (f == 2) click(v, 40, 15);
                v.frame(t, false);
                settle(v.post(w -> { }));
                t += 16;
            }
            settle(v.post(w -> log.add("dom=" + w.getDocument().getElementById("out").getTextContent())));
        }
        return log;
    }

    private static void click(View v, double x, double y) {
        Inputs.move(v, x, y);
        Inputs.button(v, true);
        Inputs.button(v, false);
    }

    private static void settle(CompletableFuture<Void> f) {
        f.join();
    }

    @Test
    void callerAndWorkerModesRunTheSameEventsInTheSameOrderAtTheSameTimes() {
        List<String> caller = script(false);
        List<String> worker = script(true);
        assertTrue(caller.contains("raf@0") && caller.stream().anyMatch(e -> e.startsWith("click@")) && caller.contains("timeout@clicked")
                && caller.contains("interval#3") && caller.contains("dom=clicked"), "台本が本当に動いた: " + caller);
        assertFalse(caller.contains("interval#4"), "止めた interval は動かない");
        assertEquals(caller, worker, "どちらの実行方式でも同じ順と時刻");
    }

    @Test
    void domIsLogicSideOnlyAndDevicesAreRenderSideOnly() {
        try (View v = BulixEngine.html(PAGE).size(100, 50).workerThread().build()) {
            assertThrows(IllegalStateException.class, v::window, "ワーカー方式の DOM は post の中から");
            assertThrows(IllegalStateException.class, () -> v.window().setTimeout(() -> { }, 1));
            assertThrows(IllegalStateException.class, () -> v.window().requestAnimationFrame(t -> { }));
            AtomicReference<String> text = new AtomicReference<>();
            v.post(w -> text.set(w.getDocument().getElementById("b").getTextContent())).join();
            assertEquals("go", text.get(), "post の中は論理の側");
            for (Runnable device : List.<Runnable>of(() -> v.frame(0, true), v::pixels, () -> v.resize(60, 40), v::texture, v::close)) {
                var e = assertThrows(CompletionException.class, () -> v.post(w -> device.run()).join());
                assertInstanceOf(IllegalStateException.class, e.getCause(), "装置は論理の側から触らない");
            }
            assertFalse(v.isClosed(), "論理の側から閉じない");
            v.frame(0, true); // 描画の側（テストのスレッド）からはよい
            v.resize(60, 40);
        }
        try (View v = BulixEngine.html(PAGE).size(100, 50).build()) {
            assertEquals("go", v.window().getDocument().getElementById("b").getTextContent(), "呼び手方式は呼び手が論理の側");
            var e = assertThrows(CompletionException.class, () -> v.post(w -> v.frame(0, true)).join());
            assertInstanceOf(IllegalStateException.class, e.getCause(), "呼び手方式でも論理の側の仕事の中から描かない");
        }
    }

    // ---- 終了後の通知 0 ----

    @Test
    void nothingRunsAfterClose() {
        for (boolean worker : new boolean[]{false, true}) {
            AtomicInteger after = new AtomicInteger();
            AtomicInteger closedNotices = new AtomicInteger();
            View.Builder b = BulixEngine.html(PAGE).size(100, 50).manualTime();
            if (worker) b.workerThread();
            View v = b.build();
            v.addLifecycleListener(new ViewLifecycleListener() {
                @Override public void onFrame(double nowMs, boolean drew) { if (v.isClosed()) after.incrementAndGet(); }
                @Override public void onLoaded() { if (v.isClosed()) after.incrementAndGet(); }
                @Override public void onResized(int w, int h) { if (v.isClosed()) after.incrementAndGet(); }
                @Override public void onClosed() { closedNotices.incrementAndGet(); }
            });
            v.post(w -> {
                w.getDocument().getElementById("b").addEventListener("click", e -> after.incrementAndGet());
                v.window().setTimeout(after::incrementAndGet, 0);
                v.window().setInterval(after::incrementAndGet, 1);
                v.window().requestAnimationFrame(t -> after.incrementAndGet());
            }).join();
            v.close();
            CompletableFuture<Void> late = v.post(w -> after.incrementAndGet());
            assertThrows(CancellationException.class, late::join, "閉じたビューへの仕事は取り消す");
            assertFalse(v.frame(100, true), "閉じたビューは描かない");
            click(v, 40, 15);
            v.load(PAGE);
            v.resize(70, 30);
            v.requestFrame();
            assertFalse((v.untilNextFrameMs() == 0));
            v.close();
            assertEquals(0, after.get(), (worker ? "ワーカー" : "呼び手") + "方式: 閉じた後に動いたもの");
            assertEquals(1, closedNotices.get(), "閉じた通知は 1 度");
            assertTrue(v.engine().isClosed());
            assertThrows(IllegalStateException.class, v::window);
        }
    }

    /**
     * ワーカー方式で、論理のスレッドが止まっている間に頼みのフレームと入力を積んでから閉じる: 閉じる前に積んだ頼みも、閉じた後には
     * タイマー・rAF・ハンドラを動かさない（閉じた印を頼みのフレームと入力の入口で読む）。
     */
    @Test
    void framesAndInputQueuedBeforeCloseDoNotRunHandlersAfterIt() throws Exception {
        AtomicInteger after = new AtomicInteger();
        View v = BulixEngine.html(PAGE).size(100, 50).manualTime().workerThread().build();
        v.frame(0, true);
        v.post(w -> { }).join(); // 最初のフレームを組み終える（クリックの当たり判定の面）
        v.post(w -> { // 次のフレーム（16 ms）で動くものを置く
            w.getDocument().getElementById("b").addEventListener("click", e -> { if (v.isClosed()) after.incrementAndGet(); });
            v.window().setTimeout(() -> { if (v.isClosed()) after.incrementAndGet(); }, 10);
            v.window().requestAnimationFrame(t -> { if (v.isClosed()) after.incrementAndGet(); });
        }).join();
        java.util.concurrent.CountDownLatch hold = new java.util.concurrent.CountDownLatch(1);
        v.post(w -> {
            try {
                hold.await(); // 論理のスレッドを止めて、後ろに頼みと入力を積む
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        assertThrows(IllegalStateException.class, () -> v.window().setTimeout(() -> { }, 0), "論理の側が他のスレッドで動いている間は断る");
        v.frame(16, true);
        click(v, 40, 15);
        Thread release = new Thread(() -> {
            while (!v.isClosed()) Thread.onSpinWait();
            hold.countDown(); // 閉じ始めてから論理のスレッドを放す
        });
        release.start();
        v.close();
        release.join();
        assertEquals(0, after.get(), "閉じる前に積んだ頼みのフレームと入力が、閉じた後にタイマー・rAF・ハンドラを動かした");
    }

    /**
     * 閉じた印が立った直後（{@code onClosed} の知らせの間。文書を外す仕事を入れる前）に論理のスレッドが動き出しても、積んであった頼みのフレームは
     * 何も動かさない（不具合 52。印が 2 つあり、論理の側の印は後から立った）。
     */
    @Test
    void aQueuedFrameThatStartsWhileTheViewIsClosingDoesNothing() {
        AtomicInteger after = new AtomicInteger();
        View v = BulixEngine.html(PAGE).size(100, 50).manualTime().workerThread().build();
        v.frame(0, true);
        v.post(w -> {
            v.window().setTimeout(after::incrementAndGet, 10);
            v.window().requestAnimationFrame(t -> after.incrementAndGet());
        }).join();
        java.util.concurrent.CountDownLatch hold = new java.util.concurrent.CountDownLatch(1);
        v.post(w -> {
            try {
                hold.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        v.frame(16, true);
        CompletableFuture<Void> last = v.post(w -> { }); // 頼みのフレームの後ろの仕事: 済めば、フレームも済んでいる
        v.addLifecycleListener(new ViewLifecycleListener() {
            @Override public void onClosed() {
                hold.countDown();
                assertThrows(CancellationException.class, last::join, "閉じた後に残った仕事は取り消す");
            }
        });
        v.close();
        assertEquals(0, after.get(), "閉じた後に、タイマーか rAF が動いた");
    }

    /**
     * 複数のビューのうち 1 面の論理の側の仕事の中から、自分・親のエンジンを閉じると断り、親と子の状態を何も変えない（BX-367A。前はエンジンが
     * 先に閉じた印を立てて装置を止め、断られた子が一覧に残り、外から呼び直しても何もしなかった）。別のビューは閉じてよい。外から呼び直すと
     * 全てを閉じる。呼び手方式とワーカー方式の両方。
     */
    @Test
    void closingFromALogicTaskIsRefusedWithoutChangingStateAndARetryFromOutsideClosesEverything() {
        for (boolean worker : new boolean[]{false, true}) {
            String mode = worker ? "ワーカー方式: " : "呼び手方式: ";
            BulixEngine engine = BulixEngine.builder().build();
            View a = build(engine.createView().html(PAGE).size(60, 30), worker);
            View b = build(engine.createView().html(PAGE).size(60, 30), worker);
            View c = build(engine.createView().html(PAGE).size(60, 30), worker);
            List<String> refused = Collections.synchronizedList(new ArrayList<>());
            a.post(w -> {
                for (Runnable close : List.<Runnable>of(a::close, engine::close)) {
                    try {
                        close.run();
                    } catch (IllegalStateException e) {
                        refused.add(e.getMessage());
                    }
                }
                c.close(); // 別のビューは閉じてよい（自分の論理の側ではない）
            }).join();
            assertEquals(2, refused.size(), mode + "自分と親の終了を断る: " + refused);
            assertFalse(engine.isClosed(), mode + "親の閉じた印は立てない");
            assertFalse(a.isClosed() || b.isClosed(), mode + "他の子も開いたまま");
            assertTrue(c.isClosed());
            assertEquals(List.of(a, b), engine.views(), mode + "閉じたビューだけが抜ける");
            AtomicReference<String> still = new AtomicReference<>();
            b.post(w -> still.set(w.getDocument().getElementById("b").getTextContent())).join();
            assertEquals("go", still.get(), mode + "断った後も子は動く");
            a.frame(0, true); // 描画の側も使える

            engine.close(); // 論理の側の外から呼び直す
            assertTrue(engine.isClosed() && a.isClosed() && b.isClosed(), mode + "外からは全て閉じる");
            assertEquals(List.of(), engine.views(), mode + "子は一覧に残らない");
            assertThrows(IllegalStateException.class, () -> engine.createView().html(PAGE).build());
            engine.close(); // 閉じ終えた後は何もしない
        }
    }

    /**
     * エンジンの終了が、子の論理の側の仕事を待つ間に割り込まれたら、装置と作業スレッドを止めずに投げ、子は一覧に残る（BX-367A）。仕事が
     * 終わった後に呼び直すと続きを閉じ、文書を外す知らせは 1 度だけ来る。
     */
    @Test
    void anEngineCloseInterruptedWhileAChildIsBusyKeepsItsDevicesAndARetryFinishes() throws Exception {
        BulixEngine engine = BulixEngine.builder().build();
        AtomicInteger detached = new AtomicInteger();
        View v = engine.createView().html(PAGE).size(60, 30).workerThread().lifecycleListener(new ViewLifecycleListener() {
            @Override public void onDocumentDetached(io.github.bulixengine.api.dom.Document d) { detached.incrementAndGet(); }
        }).build();
        java.util.concurrent.CountDownLatch running = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch hold = new java.util.concurrent.CountDownLatch(1);
        CompletableFuture<Void> busy = v.post(w -> {
            running.countDown();
            ThreadWaits.awaitUninterruptibly(hold);
        });
        running.await();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread closer = new Thread(() -> {
            try {
                engine.close();
            } catch (Throwable e) {
                failure.set(e);
            }
        }, "closer");
        closer.start();
        while (!v.isClosed()) Thread.onSpinWait(); // 閉じる要求を出した
        ThreadWaits.waitUntilParked(closer);
        closer.interrupt();
        closer.join();
        assertInstanceOf(IllegalStateException.class, failure.get(), "閉じ終えていないことを投げる");
        assertTrue(engine.isClosed() && v.isClosed(), "閉じた印は立てたまま");
        assertEquals(List.of(v), engine.views(), "閉じ終えていない子は一覧に残る");
        assertEquals(0, detached.get(), "動いている仕事の前に文書を外さない");

        hold.countDown();
        busy.join();
        engine.close();
        assertEquals(List.of(), engine.views(), "呼び直すと子を閉じ終える");
        assertEquals(1, detached.get(), "文書を外す知らせは 1 度");
        engine.close();
        assertEquals(1, detached.get());
    }

    private static View build(View.Builder b, boolean worker) {
        if (worker) b.workerThread();
        return b.build();
    }

    @Test
    void postedWorkRunsInOrderAndReportsFailures() {
        try (View v = BulixEngine.html(PAGE).size(100, 50).workerThread().build()) {
            List<Integer> order = Collections.synchronizedList(new ArrayList<>());
            List<CompletableFuture<Void>> all = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                int n = i;
                all.add(v.post(w -> order.add(n)));
            }
            var failed = v.post(w -> { throw new IllegalArgumentException("boom"); });
            CompletableFuture.allOf(all.toArray(CompletableFuture[]::new)).join();
            List<Integer> expected = new ArrayList<>();
            for (int i = 0; i < 20; i++) expected.add(i);
            assertEquals(expected, order, "入れた順");
            var e = assertThrows(CompletionException.class, failed::join);
            assertInstanceOf(IllegalArgumentException.class, e.getCause());
            AtomicReference<String> after = new AtomicReference<>();
            v.post(w -> after.set("still running")).join();
            assertEquals("still running", after.get(), "仕事の失敗で実行列は止まらない");
            assertNotEquals(Thread.currentThread().getName(), threadOf(v), "ワーカー方式はビューのスレッドで動く");
        }
    }

    /** 検査例外をすり抜けて投げる仕事（Kotlin・@SneakyThrows）でも結果は失敗で終わる（前は結果が出ないまま残った。BX-365I）。 */
    @Test
    void postedWorkThatSneaksACheckedExceptionStillCompletes() {
        try (View v = BulixEngine.html(PAGE).size(100, 50).workerThread().build()) {
            var failed = v.post(w -> sneaky(new java.io.IOException("io")));
            var e = assertThrows(CompletionException.class, () -> failed.orTimeout(10, java.util.concurrent.TimeUnit.SECONDS).join());
            assertInstanceOf(java.io.IOException.class, e.getCause());
            AtomicReference<String> after = new AtomicReference<>();
            v.post(w -> after.set("still running")).join();
            assertEquals("still running", after.get(), "仕事の失敗で実行列は止まらない");
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> void sneaky(Throwable t) throws T {
        throw (T) t;
    }

    private static String threadOf(View v) {
        AtomicReference<String> name = new AtomicReference<>();
        v.post(w -> name.set(Thread.currentThread().getName())).join();
        return name.get();
    }
}
