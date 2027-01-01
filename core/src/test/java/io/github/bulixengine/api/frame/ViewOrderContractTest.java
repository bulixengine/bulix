package io.github.bulixengine.api.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.ViewLifecycleListener;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.spi.Extension;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** 公開の {@code View} の実行順と寿命の契約（計画書 §2.5 の BX-374 の A）。公開 API だけで書く。 */
@Timeout(60)
class ViewOrderContractTest {

    private static final String BUTTON = "<body style='margin:0'><button id=a style='position:absolute;left:0;top:0;width:50px;height:50px'>a</button>";

    private static View view(boolean worker, ViewLifecycleListener... listeners) {
        var b = BulixEngine.html(BUTTON).size(100, 100).manualTime();
        if (worker) b.workerThread();
        for (ViewLifecycleListener l : listeners) b.lifecycleListener(l);
        return b.build();
    }

    private static void await(CountDownLatch l) {
        try {
            assertTrue(l.await(30, TimeUnit.SECONDS), "合図が来ない");
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private static ViewLifecycleListener onFrame(Runnable r) {
        return new ViewLifecycleListener() {
            @Override public void onFrame(double nowMs, boolean drew) { r.run(); }
        };
    }

    /** フレームの知らせの途中で別のスレッドが閉じても、{@code close()} が戻った後には何も届かない。 */
    @Test
    void nothingArrivesAfterCloseReturned() throws Exception {
        CountDownLatch inside = new CountDownLatch(1), closing = new CountDownLatch(1), go = new CountDownLatch(1);
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        View v = view(true, onFrame(() -> {
            inside.countDown();
            await(go);
            order.add("first");
        }), onFrame(() -> order.add("second")), new ViewLifecycleListener() {
            @Override public void onClosed() { closing.countDown(); }
        });
        CompletableFuture<Void> frame = CompletableFuture.runAsync(() -> v.frame(1, true));
        await(inside);
        CompletableFuture<Void> close = CompletableFuture.runAsync(v::close).thenRun(() -> order.add("closed"));
        await(closing);
        go.countDown();
        CompletableFuture.allOf(frame, close).get(30, TimeUnit.SECONDS);
        assertEquals(List.of("first", "closed"), order);
    }

    /** フレームの知らせの中から閉じてもよく、後ろの購読には閉じた後の知らせが届かない。 */
    @Test
    void closingInsideAFrameNotificationStopsTheRest() {
        List<String> order = new ArrayList<>();
        View[] v = new View[1];
        v[0] = view(false, onFrame(() -> v[0].close()), onFrame(() -> order.add("late")));
        v[0].frame(1, true);
        assertTrue(v[0].isClosed());
        assertEquals(List.of(), order);
    }

    /** 別のスレッドが閉じている最中に、フレームの知らせの中からも閉じる: 互いを待って止まらない。 */
    @Test
    void closingFromBothSidesDoesNotDeadlock() throws Exception {
        CountDownLatch inside = new CountDownLatch(1), closing = new CountDownLatch(1);
        View[] v = new View[1];
        v[0] = view(true, onFrame(() -> {
            inside.countDown();
            await(closing);
            v[0].close();
        }), new ViewLifecycleListener() {
            @Override public void onClosed() { closing.countDown(); }
        });
        CompletableFuture<Void> frame = CompletableFuture.runAsync(() -> v[0].frame(1, true));
        await(inside);
        CompletableFuture<Void> close = CompletableFuture.runAsync(v[0]::close);
        CompletableFuture.allOf(frame, close).get(30, TimeUnit.SECONDS);
    }

    /** 1 つの購読が投げても後ろの購読へ届き、例外は呼び手へ投げる（文書の通知と同じ扱い）。 */
    @Test
    void aThrowingListenerDoesNotSilenceTheOthers() {
        List<String> seen = new ArrayList<>();
        RuntimeException boom = new RuntimeException("boom");
        try (View v = view(false, new ViewLifecycleListener() {
            @Override public void onFrame(double nowMs, boolean drew) { throw boom; }
            @Override public void onResized(int width, int height) { throw boom; }
        }, new ViewLifecycleListener() {
            @Override public void onFrame(double nowMs, boolean drew) { seen.add("frame"); }
            @Override public void onResized(int width, int height) { seen.add("resized"); }
        })) {
            assertSame(boom, assertThrows(RuntimeException.class, () -> v.frame(1, true)));
            assertSame(boom, assertThrows(RuntimeException.class, () -> v.resize(50, 50)));
            assertEquals(List.of("frame", "resized"), seen);
            assertThrows(NullPointerException.class, () -> v.addLifecycleListener(null));
        }
    }

    /** ワーカー方式で頼みが 1 回にまとまっても、{@code requestAnimationFrame} の時刻とビューの時計は同じフレームの時刻。 */
    @Test
    void mergedStepsShareOneTime() throws Exception {
        try (View v = view(true)) {
            v.stepLogic(1);
            List<String> out = Collections.synchronizedList(new ArrayList<>());
            v.post(w -> {
                w.requestAnimationFrame(t -> {
                    out.add("raf " + t + " " + v.now());
                    w.getDocument().getBody().setAttribute("style", "background:red"); // 確定し直すフレームにする
                });
                w.setTimeout(() -> out.add("timer " + v.now()), 14);
            }).get();
            CountDownLatch inside = new CountDownLatch(1), go = new CountDownLatch(1);
            v.post(w -> {
                inside.countDown();
                await(go);
            });
            await(inside);
            v.stepLogic(10);
            v.stepLogic(20);
            go.countDown();
            v.post(w -> { }).get();
            assertEquals(List.of("raf 20.0 20.0", "timer 20.0"), out);
            assertEquals(20, v.frames().committed().orElseThrow().timeMs());
        }
    }

    /** 入力の結果が出たときには、その入力が変えた状態がどのスレッドからも見える。 */
    @Test
    void theStateOfAnInputIsVisibleOnceItsResultIs() throws Exception {
        try (View v = view(true)) {
            v.stepLogic(1);
            v.input().dispatch(HostInput.pointerMove(10, 10)).toCompletableFuture().get();
            CountDownLatch gate = new CountDownLatch(1), go = new CountDownLatch(1);
            v.post(w -> {
                gate.countDown();
                await(go);
            });
            await(gate);
            var down = v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true)).toCompletableFuture();
            CountDownLatch busy = new CountDownLatch(1), end = new CountDownLatch(1);
            v.post(w -> { // 後の仕事が続く間は、片付け終えたときの公開が来ない
                busy.countDown();
                await(end);
            });
            go.countDown();
            down.get();
            await(busy);
            try {
                assertTrue(v.input().pointerCapture().isPresent(), "押下を握った要素");
                assertTrue(v.input().focus().isPresent(), "フォーカス");
            } finally {
                end.countDown();
            }
        }
    }

    /** {@code post} の結果が出たときには、その仕事が変えた状態と「フレームが要るか」が見える。 */
    @Test
    void theStateOfATaskIsVisibleOnceItIsDone() throws Exception {
        try (View v = view(true)) {
            v.frame(1, true);
            v.post(w -> { }).get();
            CountDownLatch gate = new CountDownLatch(1), go = new CountDownLatch(1);
            v.post(w -> {
                gate.countDown();
                await(go);
            });
            await(gate);
            var focused = v.post(w -> ((io.github.bulixengine.api.html.HTMLElement) w.getDocument().getElementById("a")).focus());
            CountDownLatch busy = new CountDownLatch(1), end = new CountDownLatch(1);
            v.post(w -> {
                busy.countDown();
                await(end);
            });
            go.countDown();
            focused.get();
            await(busy);
            try {
                assertTrue(v.input().focus().isPresent());
            } finally {
                end.countDown();
            }
        }
    }

    /** {@code post}・{@code dispatch} の結果を受け取った所からは、その仕事は済んでいる（まだ片付けていない仕事としてフレームを求めない）。 */
    @Test
    void aFinishedTaskOrInputDoesNotAskForAFrame() throws Exception {
        for (boolean worker : new boolean[] {true, false}) {
            try (View v = view(worker)) {
                v.frame(1, true);
                v.setVisible(false); // 描く側の事情では起きない
                CompletableFuture<Double> task = new CompletableFuture<>(), input = new CompletableFuture<>();
                // 仕事の中から入れると、結果の受け手は仕事が動く前に必ず付いている
                v.post(w -> v.post(x -> { }).thenRun(() -> task.complete(v.untilNextFrameMs())));
                assertEquals(Double.POSITIVE_INFINITY, task.get(30, TimeUnit.SECONDS), "post worker=" + worker);
                v.post(w -> v.input().dispatch(HostInput.pointerMove(10, 10)).thenAccept(r -> input.complete(v.untilNextFrameMs())));
                assertEquals(Double.POSITIVE_INFINITY, input.get(30, TimeUnit.SECONDS), "dispatch worker=" + worker);
            }
        }
    }

    /** 拡張は自分の資源を、入れた逆の順に、文書を外した後・{@code close()} が戻る前に 1 度だけ放す。 */
    @Test
    void extensionsReleaseTheirResourcesOnClose() {
        List<String> order = new ArrayList<>();
        Extension one = ctx -> {
            ctx.onClose(() -> order.add("one"));
            ctx.onClose(() -> {
                order.add("one b");
                throw new IllegalStateException("片付けの失敗");
            });
        };
        Extension two = ctx -> ctx.onClose(() -> order.add("two"));
        View v = BulixEngine.html("<p>").size(10, 10).extension(one).extension(two).lifecycleListener(new ViewLifecycleListener() {
            @Override public void onDocumentDetached(io.github.bulixengine.api.dom.Document d) { order.add("detached"); }
        }).build();
        assertEquals(List.of(), order);
        assertThrows(IllegalStateException.class, v::close);
        assertEquals(List.of("detached", "two", "one b", "one"), order);
        v.close();
        assertEquals(4, order.size());
    }

    /** 後の拡張が失敗してビューを作れなければ、先に入れた拡張の資源を放す。 */
    @Test
    void extensionsReleaseTheirResourcesWhenTheViewIsNotBuilt() {
        List<String> order = new ArrayList<>();
        Extension good = ctx -> ctx.onClose(() -> order.add("released"));
        Extension bad = ctx -> { throw new UnsupportedOperationException("入らない"); };
        assertThrows(UnsupportedOperationException.class, () -> BulixEngine.html("<p>").size(10, 10).extension(good).extension(bad).build());
        assertEquals(List.of("released"), order);
        assertFalse(order.isEmpty());
    }
}
