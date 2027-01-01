package io.github.bulixengine.api.view_lifetime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.ScriptHost;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.ViewLifecycleListener;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Window;
import io.github.bulixengine.test_support.ThreadWaits;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * 文書の寿命の知らせ（計画書 §2.5 の BX-366D。公開 API だけ）: {@code View.Builder#lifecycleListener} で登録した知らせは、最初の文書から
 * 最初の {@code <script>} より前に {@code onDocumentAttached} を受け、読み直すたびに前の文書の {@code onDocumentDetached} → 次の文書の
 * {@code onDocumentAttached} → {@code onLoaded} の順に 1 度ずつ受ける。閉じるときは {@code onClosed} の後に 1 度だけ外し、閉じた後は何も来ない。
 * 呼び手方式とワーカー方式で同じ列になる。MOD のセッションがサーバーの木・入力・束縛を文書ごとに結ぶ口（以前の内部の橋 {@code HostedViews}）。
 */
class DocumentLifecycleContractTest {

    private static final String PAGE = "<html><body><script>first</script><p id='a'>one</p></body></html>";

    /** 知らせを文書の印（{@code body} の最初の子の id か、まだ無ければ「空」）で書き留める。 */
    private static final class Log implements ViewLifecycleListener {
        final List<String> events = Collections.synchronizedList(new ArrayList<>());
        final List<Document> attached = Collections.synchronizedList(new ArrayList<>());
        final List<Document> detached = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void onDocumentAttached(Document document) {
            attached.add(document);
            events.add("attached:" + mark(document));
        }

        @Override
        public void onDocumentDetached(Document document) {
            detached.add(document);
            events.add("detached");
        }

        @Override public void onLoaded() { events.add("loaded"); }

        @Override public void onClosed() { events.add("closed"); }

        private static String mark(Document d) {
            var first = d.getElementById("a");
            return first == null ? "empty" : first.getTextContent();
        }
    }

    /** 動かしたスクリプトの本文を同じ列に書き留める。 */
    private static ScriptHost scripts(Log log) {
        return (Window window, ScriptHost.Script script) -> log.events.add("script:" + script.text());
    }

    @Test
    void callerMode() {
        eachDocumentIsAttachedBeforeItsFirstScriptAndDetachedOnceInOrder(false);
    }

    @Test
    void workerMode() {
        eachDocumentIsAttachedBeforeItsFirstScriptAndDetachedOnceInOrder(true);
    }

    private static void eachDocumentIsAttachedBeforeItsFirstScriptAndDetachedOnceInOrder(boolean worker) {
        Log log = new Log();
        View.Builder b = BulixEngine.html(PAGE).size(100, 60).scripts(scripts(log)).lifecycleListener(log);
        if (worker) b.workerThread();
        View v = b.build();
        try {
            v.post(w -> { }).join(); // 最初の文書を読み終えるまで
            v.load(PAGE.replace("first", "second").replace("one", "uno"));
            v.load(PAGE.replace("first", "third").replace("one", "eins"));
            v.post(w -> { }).join();
            assertEquals(List.of(
                    "attached:empty", "script:first",               // 最初の文書: スクリプトの時点では後続の要素がまだ無い
                    "detached", "attached:empty", "script:second", "loaded",
                    "detached", "attached:empty", "script:third", "loaded"), List.copyOf(log.events));
            assertEquals(3, log.attached.size());
            assertNotSame(log.attached.get(0), log.attached.get(1), "読み直すたびに新しい文書");
            for (int i = 0; i < 2; i++) assertSame(log.attached.get(i), log.detached.get(i), "外すのは結んだのと同じ文書");
        } finally {
            v.close();
        }
        List<String> tail = List.copyOf(log.events.subList(log.events.size() - 2, log.events.size()));
        assertEquals(List.of("closed", "detached"), tail, "閉じると onClosed の後に今の文書を 1 度だけ外す");
        assertEquals(3, log.detached.size(), "結んだ数と外した数が同じ（重複 0）");
        assertSame(log.attached.get(2), log.detached.get(2));
        int before = log.events.size();
        v.load(PAGE);       // 閉じた後の頼みは何もしない
        v.frame(16, true);
        v.close();          // 2 度目の close も知らせない
        assertEquals(before, log.events.size(), "閉じた後は知らせない");
    }

    @Test
    void theDocumentIsAttachedOnTheLogicSideWithItsWindowAlreadyUsable() {
        List<String> seen = new ArrayList<>();
        View v = BulixEngine.html("<html><body><p id='a'>x</p></body></html>").size(80, 40).workerThread()
                .lifecycleListener(new ViewLifecycleListener() {
                    @Override
                    public void onDocumentAttached(Document document) {
                        // 結んだ時点で文書にリスナーを付けられる（後で送るイベントが届く）
                        document.addEventListener("ping", e -> seen.add("ping:" + Thread.currentThread().getName()));
                        seen.add("attached:" + Thread.currentThread().getName());
                    }
                })
                .build();
        try {
            v.post(w -> w.getDocument().dispatchEvent(w.newEvent("ping", new io.github.bulixengine.api.event.EventInit()))).join();
        } finally {
            v.close();
        }
        assertEquals(2, seen.size(), seen.toString());
        String logic = seen.get(0).substring("attached:".length());
        assertEquals("ping:" + logic, seen.get(1), "結ぶ知らせはビューの論理の側で来る（DOM を触ってよい）");
    }

    @Test
    void aListenerAddedAfterBuildDoesNotSeeTheFirstDocumentButSeesLaterOnes() {
        Log log = new Log();
        try (View v = BulixEngine.html("<html><body><p id='a'>one</p></body></html>").size(80, 40).build()) {
            v.post(w -> { }).join();
            v.addLifecycleListener(log);
            v.load("<html><body><p id='a'>two</p></body></html>");
            v.post(w -> { }).join();
            v.removeLifecycleListener(log);
            v.load("<html><body><p id='a'>three</p></body></html>");
            v.post(w -> { }).join();
        }
        assertEquals(List.of("detached", "attached:two", "loaded"), List.copyOf(log.events));
        assertTrue(log.detached.get(0) != null);
    }

    // ---- 終了と並行する仕事・通知の失敗（BX-367A） ----

    /** 呼び手方式・ワーカー方式のビュー（{@code engine} の子）。 */
    private static View view(BulixEngine engine, boolean worker, ViewLifecycleListener... listeners) {
        View.Builder b = engine.createView().html(PAGE).size(100, 60);
        for (ViewLifecycleListener l : listeners) b.lifecycleListener(l);
        if (worker) b.workerThread();
        View v = b.build();
        v.post(w -> { }).join();
        return v;
    }

    /** 論理の側で {@code hold} まで止まる仕事を別のスレッドから入れる（呼び手方式ではそのスレッドが論理の側になって止まる）。 */
    private static Thread busy(View v, CountDownLatch hold, List<String> events) throws InterruptedException {
        CountDownLatch running = new CountDownLatch(1);
        Thread t = new Thread(() -> v.post(w -> {
            running.countDown();
            ThreadWaits.awaitUninterruptibly(hold);
            events.add("task-end");
        }).join(), "busy");
        t.start();
        running.await();
        return t;
    }

    /** {@code v} を閉じるスレッド（戻ったら {@code returned} を書き留め、投げた例外を {@code failure} に残す）。 */
    private static Thread closer(View v, List<String> events, String returned, AtomicReference<Throwable> failure) {
        Thread t = new Thread(() -> {
            try {
                v.close();
                events.add(returned);
            } catch (Throwable e) {
                failure.set(e);
            }
        }, "closer-" + returned);
        t.start();
        return t;
    }

    /**
     * 論理の側の仕事が動いている間に別のスレッドから閉じると、close はその仕事が終わるまで待ち、onClosed → 仕事の終わり → onDocumentDetached
     * → close 復帰の順になる（前は close が先に戻り、文書を外す知らせが購読を消した後に動いて届かなかった）。2 本のスレッドから同時に閉じても
     * 知らせは各 1 度で、どちらも外し終えてから戻る。
     */
    @Test
    void closingWhileATaskRunsWaitsForItAndDetachesBeforeReturning() throws Exception {
        for (boolean worker : new boolean[]{false, true}) {
            String mode = worker ? "ワーカー方式: " : "呼び手方式: ";
            List<String> events = Collections.synchronizedList(new ArrayList<>());
            ViewLifecycleListener log = new ViewLifecycleListener() {
                @Override public void onClosed() { events.add("closed"); }
                @Override public void onDocumentDetached(Document d) { events.add("detached"); }
            };
            try (BulixEngine engine = BulixEngine.builder().build()) {
                View v = view(engine, worker, log);
                CountDownLatch hold = new CountDownLatch(1);
                Thread task = busy(v, hold, events);
                AtomicReference<Throwable> failure = new AtomicReference<>();
                Thread first = closer(v, events, "returned-1", failure);
                while (!v.isClosed()) Thread.onSpinWait();
                ThreadWaits.waitUntilParked(first);
                Thread second = closer(v, events, "returned-2", failure);
                ThreadWaits.waitUntilParked(second);
                assertEquals(List.of("closed"), List.copyOf(events), mode + "仕事が終わるまで外さず、戻らない");
                hold.countDown();
                first.join();
                second.join();
                task.join();
                assertEquals(null, failure.get(), mode + "閉じるのに失敗した");
                assertEquals(List.of("closed", "task-end", "detached"), List.copyOf(events.subList(0, 3)), mode + "順");
                assertTrue(events.containsAll(List.of("returned-1", "returned-2")) && events.size() == 5, mode + events);
                assertEquals(List.of(), engine.views(), mode + "一覧から抜けた");
            }
        }
    }

    /**
     * 通知先が投げても後続の通知先には各 1 度届き、資源の解放と一覧からの登録解除は止まらない。close は全て終えた後に最初の失敗へ後続を添えて
     * 投げ、呼び直しても何もしない（前は onDocumentDetached の最初の失敗で後続へ届かなかった）。
     */
    @Test
    void aThrowingListenerDoesNotStopTheOthersAndCloseStillReleasesEverything() {
        for (boolean worker : new boolean[]{false, true}) {
            String mode = worker ? "ワーカー方式: " : "呼び手方式: ";
            RuntimeException onClosed = new IllegalStateException("closed-boom");
            RuntimeException onDetached = new IllegalArgumentException("detached-boom");
            ViewLifecycleListener bad = new ViewLifecycleListener() {
                @Override public void onClosed() { throw onClosed; }
                @Override public void onDocumentDetached(Document d) { throw onDetached; }
            };
            Log good = new Log();
            try (BulixEngine engine = BulixEngine.builder().build()) {
                View v = view(engine, worker, bad, good);
                good.events.clear();
                RuntimeException thrown = assertThrows(RuntimeException.class, v::close);
                assertSame(onClosed, thrown, mode + "最初の失敗");
                assertEquals(List.of(onDetached), List.of(thrown.getSuppressed()), mode + "後続の失敗を添える");
                assertEquals(List.of("closed", "detached"), List.copyOf(good.events), mode + "後続の通知先へ各 1 度");
                assertTrue(v.isClosed());
                assertEquals(List.of(), engine.views(), mode + "通知の失敗でも一覧から抜ける");
                v.close(); // 解放を終えた後は何もしない（投げ直さない）
                assertEquals(2, good.events.size());
            }
        }
    }

    /**
     * 文書を替えるときに通知先が投げても、後続の通知先へ届き、文書は替わる。失敗は替え終えた後に load の仕事へ投げる（呼び手方式では
     * 呼び手）。最初の文書で投げたら、呼び手方式の build は結んだ文書を外してビューを閉じてから投げる（ビューを残さない）。
     */
    @Test
    void aThrowingListenerDoesNotStopADocumentSwap() {
        RuntimeException boom = new IllegalStateException("attached-boom");
        ViewLifecycleListener bad = new ViewLifecycleListener() {
            @Override public void onDocumentAttached(Document d) { throw boom; }
            @Override public void onLoaded() { throw new IllegalArgumentException("loaded-boom"); }
        };
        try (BulixEngine engine = BulixEngine.builder().build()) {
            Log first = new Log();
            assertSame(boom, assertThrows(RuntimeException.class, () -> view(engine, false, bad, first)), "最初の文書の失敗は build へ");
            assertEquals(List.of("attached", "closed", "detached"), kinds(first), "後続の通知先へ届き、閉じて外す");
            assertEquals(List.of(), engine.views(), "ビューを残さない");

            Log good = new Log();
            View v = view(engine, false);
            v.addLifecycleListener(bad);
            v.addLifecycleListener(good);
            RuntimeException thrown = assertThrows(RuntimeException.class, () -> v.load(PAGE.replace("one", "two")));
            assertSame(boom, thrown, "替え終えた後に投げる");
            assertEquals(1, thrown.getSuppressed().length, "onLoaded の失敗を添える");
            assertEquals(List.of("detached", "attached", "loaded"), kinds(good), "後続の通知先へ届く");
            AtomicReference<String> text = new AtomicReference<>();
            v.post(w -> text.set(w.getDocument().getElementById("a").getTextContent())).join();
            assertEquals("two", text.get(), "文書は替わった");
            v.removeLifecycleListener(bad);
        }
    }

    /** 知らせの種類の列（文書の印を除く。スクリプトの口が無い文書は結ぶ時点で解析を終えている）。 */
    private static List<String> kinds(Log log) {
        return log.events.stream().map(e -> e.contains(":") ? e.substring(0, e.indexOf(':')) : e).toList();
    }

    /**
     * 閉じる待ちが割り込まれたら、資源を解放せずに投げ（閉じた印は立てたまま）、仕事が終わった後に呼び直すと続きを待って解放する。文書を
     * 外す知らせは 1 度だけ。
     */
    @Test
    void anInterruptedCloseReleasesNothingAndARetryFinishes() throws Exception {
        for (boolean worker : new boolean[]{false, true}) {
            String mode = worker ? "ワーカー方式: " : "呼び手方式: ";
            List<String> events = Collections.synchronizedList(new ArrayList<>());
            ViewLifecycleListener log = new ViewLifecycleListener() {
                @Override public void onClosed() { events.add("closed"); }
                @Override public void onDocumentDetached(Document d) { events.add("detached"); }
            };
            try (BulixEngine engine = BulixEngine.builder().build()) {
                View v = view(engine, worker, log);
                CountDownLatch hold = new CountDownLatch(1);
                Thread task = busy(v, hold, events);
                AtomicReference<Throwable> failure = new AtomicReference<>();
                Thread closer = closer(v, events, "returned", failure);
                while (!v.isClosed()) Thread.onSpinWait();
                ThreadWaits.waitUntilParked(closer);
                closer.interrupt();
                closer.join();
                assertInstanceOf(IllegalStateException.class, failure.get(), mode + "未完了を投げる");
                assertInstanceOf(InterruptedException.class, failure.get().getCause());
                assertTrue(v.isClosed(), mode + "閉じた印は立てたまま");
                assertEquals(List.of(v), engine.views(), mode + "解放していないので一覧に残る");
                assertEquals(List.of("closed"), List.copyOf(events));
                assertFalse(v.post(w -> events.add("late")).isDone() && events.contains("late"), mode + "新しい仕事は動かない");

                hold.countDown();
                task.join();
                v.close();
                assertEquals(List.of("closed", "task-end", "detached"), List.copyOf(events), mode + "通知は各 1 度");
                assertEquals(List.of(), engine.views(), mode + "呼び直すと解放を終える");
            }
        }
    }
}
