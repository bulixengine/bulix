package io.github.bulixengine.api.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Window;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.observer.MutationObserverInit;
import io.github.bulixengine.api.observer.MutationRecord;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * タスク・マイクロタスク・{@code MutationObserver}・{@code requestAnimationFrame}・タイマーの順（計画書 §2.5 の BX-361B「非同期」）。
 * 公開 API だけを使い、手動の時計（{@code manualTime}）で時刻と描画の機会を固定する。期待値は HTML §8.1.7（イベントループ）・§8.6
 * （{@code queueMicrotask}・タイマー）・§8.10（{@code requestAnimationFrame}）・DOM §4.3（{@code MutationObserver}）。タイマーと rAF の
 * 無条件の先後は仮定しない（同じフレームで両方が動く場合は、それぞれの中の順だけを見る）。
 */
class TaskOrderContractTest {

    private static final String PAGE = "<html><body style='margin:0'><div id='t'>x</div>"
            + "<button id='b' style='display:block;width:80px;height:30px'>b</button></body></html>";

    private static View view() {
        return BulixEngine.html(PAGE).size(120, 60).manualTime().build();
    }

    // ---- マイクロタスク（HTML §8.1.7.3 perform a microtask checkpoint） ----

    /** マイクロタスクはタスクの中では動かず、タスクの終わりに入れた順で動く。次のタスクより前。 */
    @Test
    void microtasksRunWhenTheTaskEndsBeforeTheNextTask() {
        try (View view = view()) {
            List<String> log = new ArrayList<>();
            view.post(w -> {
                log.add("task1");
                w.queueMicrotask(() -> log.add("micro1a"));
                w.queueMicrotask(() -> {
                    log.add("micro1b");
                    w.queueMicrotask(() -> log.add("micro1c")); // マイクロタスクの中で入れたものも同じ checkpoint で動く
                });
                log.add("task1-end");
            });
            view.post(w -> log.add("task2"));
            assertEquals(List.of("task1", "task1-end", "micro1a", "micro1b", "micro1c", "task2"), log);
        }
    }

    /** マイクロタスクの例外は報告して次のマイクロタスクへ進む（HTML §8.1.7.3 の 2.4: 例外は report the exception）。 */
    @Test
    void aThrowingMicrotaskDoesNotStopTheQueue() {
        try (View view = view()) {
            List<String> log = new ArrayList<>();
            view.post(w -> {
                w.queueMicrotask(() -> { throw new IllegalStateException("期待した例外（テスト）"); });
                w.queueMicrotask(() -> log.add("after"));
            }).join();
            assertEquals(List.of("after"), log);
        }
    }

    // ---- MutationObserver（DOM §4.3.2 queue a mutation observer microtask） ----

    /** 変更の通知はマイクロタスク: タスクの終わりに、ほかのマイクロタスクと入れた順で 1 回にまとめて届く。 */
    @Test
    void mutationRecordsAreDeliveredAsOneMicrotaskInQueueOrder() {
        try (View view = view()) {
            List<String> log = new ArrayList<>();
            view.post(w -> {
                Element t = w.getDocument().getElementById("t");
                w.newMutationObserver((records, obs) -> log.add("mo:" + records.size()))
                        .observe(t, MutationObserverInit.builder().attributes(true).build());
                w.queueMicrotask(() -> log.add("m1"));
                t.setAttribute("a", "1");
                t.setAttribute("b", "2"); // 同じ通知のマイクロタスクに足す（2 つ目は入れない）
                w.queueMicrotask(() -> log.add("m2"));
                log.add("end");
            });
            assertEquals(List.of("end", "m1", "mo:2", "m2"), log);
        }
    }

    /** 通知の中の変更は、同じ checkpoint の次のマイクロタスクで届く（次のタスクまで待たない）。 */
    @Test
    void mutationsInsideTheCallbackAreDeliveredInTheSameCheckpoint() {
        try (View view = view()) {
            List<String> log = new ArrayList<>();
            view.post(w -> {
                Element t = w.getDocument().getElementById("t");
                w.newMutationObserver((records, obs) -> {
                    for (MutationRecord r : records) log.add(r.getAttributeName());
                    if (t.getAttribute("second") == null) t.setAttribute("second", "1");
                }).observe(t, MutationObserverInit.builder().attributes(true).build());
                t.setAttribute("first", "1");
            });
            view.post(w -> log.add("next-task"));
            assertEquals(List.of("first", "second", "next-task"), log);
        }
    }

    /** ホストのスレッドから直に（タスクの外で）変えた分は、次のタスク（ここではフレーム）の初めに届く。そのフレームの rAF より前。 */
    @Test
    void changesMadeOutsideATaskAreDeliveredBeforeTheNextFrameCallbacks() {
        try (View view = view()) {
            Window w = view.window();
            Element t = w.getDocument().getElementById("t");
            List<String> log = new ArrayList<>();
            w.newMutationObserver((records, obs) -> log.add("mo")).observe(t, MutationObserverInit.builder().attributes(true).build());
            t.setAttribute("x", "1");
            w.requestAnimationFrame(time -> log.add("raf"));
            assertEquals(List.of(), log, "タスクの外では渡さない");
            view.frame(16, false);
            assertEquals(List.of("mo", "raf"), log);
        }
    }

    // ---- イベントのリスナーと checkpoint（HTML §8.1.4.4 clean up after running script） ----

    /** 入力から来たイベントは、リスナーを 1 つ呼ぶたびに checkpoint がある（呼び出しの外側にスクリプトが無い）。 */
    @Test
    void inputEventListenersEachEndWithACheckpoint() {
        try (View view = view()) {
            Window w = view.window();
            Element b = w.getDocument().getElementById("b");
            List<String> log = new ArrayList<>();
            b.addEventListener("click", e -> { log.add("l1"); w.queueMicrotask(() -> log.add("micro")); });
            b.addEventListener("click", e -> log.add("l2"));
            view.frame(0, true);
            DOMRect r = b.getBoundingClientRect();
            view.input().dispatch(HostInput.pointerMove(r.getLeft() + 5, r.getTop() + 5));
            view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            view.frame(16, false); // 入力はフレームの論理の側で振り分ける
            assertEquals(List.of("l1", "micro", "l2"), log);
        }
    }

    /** タスクの中から {@code dispatchEvent} したイベントは、リスナーの間で checkpoint しない（呼び手のタスクが終わってから）。 */
    @Test
    void dispatchEventFromATaskRunsMicrotasksAfterTheTask() {
        try (View view = view()) {
            List<String> log = new ArrayList<>();
            view.post(w -> {
                Element b = w.getDocument().getElementById("b");
                b.addEventListener("ping", e -> { log.add("l1"); w.queueMicrotask(() -> log.add("micro")); });
                b.addEventListener("ping", e -> log.add("l2"));
                b.dispatchEvent(w.newEvent("ping"));
                log.add("after-dispatch");
            });
            assertEquals(List.of("l1", "l2", "after-dispatch", "micro"), log);
        }
    }

    // ---- requestAnimationFrame（HTML §8.10・§8.1.7.2 update the rendering） ----

    /**
     * rAF は次の描画の機会に、同じフレームの時刻で、頼んだ順に動く。コールバックの中で頼んだ rAF は次のフレーム。コールバックごとに
     * checkpoint がある。
     */
    @Test
    void animationFrameCallbacksRunAtTheNextRenderingOpportunity() {
        try (View view = view()) {
            List<String> log = new ArrayList<>();
            view.post(w -> {
                w.requestAnimationFrame(t -> {
                    log.add("a@" + (long) t);
                    w.queueMicrotask(() -> log.add("micro-a"));
                    w.requestAnimationFrame(t2 -> log.add("c@" + (long) t2));
                });
                int cancelled = w.requestAnimationFrame(t -> log.add("cancelled"));
                w.requestAnimationFrame(t -> log.add("b@" + (long) t));
                w.cancelAnimationFrame(cancelled);
            });
            assertEquals(List.of(), log, "頼んだタスクの中では動かない");
            view.frame(16, false);
            assertEquals(List.of("a@16", "micro-a", "b@16"), log);
            view.frame(32, false);
            assertEquals(List.of("a@16", "micro-a", "b@16", "c@32"), log, "コールバックの中で頼んだ rAF は次のフレーム");
        }
    }

    /**
     * 先のコールバックが取り消した同じフレームの後のコールバックは呼ばない（HTML §8.10 の cancelled）。番号がどこから始まっても頼んだ順
     * （登録簿の表の並びに依らない）。
     */
    @Test
    void anAnimationFrameCancelledByAnEarlierCallbackOfTheSameFrameDoesNotRun() {
        try (View view = view()) {
            for (int k = 0; k < 20; k++) {
                List<String> log = new ArrayList<>();
                view.post(w -> {
                    int[] later = new int[1];
                    w.requestAnimationFrame(t -> { log.add("first"); w.cancelAnimationFrame(later[0]); });
                    later[0] = w.requestAnimationFrame(t -> log.add("later"));
                    w.requestAnimationFrame(t -> log.add("third"));
                });
                view.frame(16L * (k + 1), false);
                assertEquals(List.of("first", "third"), log, "番号を " + k + " 回進めた後");
            }
        }
    }

    // ---- タイマー（HTML §8.6 timer initialization steps） ----

    /** 期限を迎えたタイマーは期限の早い順（同じ期限は登録の順）に動き、1 つずつのタスクとして終わりに checkpoint がある。 */
    @Test
    void dueTimersRunInDeadlineOrderEachAsATask() {
        try (View view = view()) {
            List<String> log = new ArrayList<>();
            view.post(w -> {
                w.setTimeout(() -> log.add("t20"), 20);
                w.setTimeout(() -> { log.add("t10a"); w.queueMicrotask(() -> log.add("micro-10a")); }, 10);
                w.setTimeout(() -> log.add("t10b"), 10);
                w.setTimeout(() -> log.add("t0"), 0);
                log.add("registered");
            });
            assertEquals(List.of("registered"), log, "0 ミリ秒でもその場では動かない");
            view.frame(5, false);
            assertEquals(List.of("registered", "t0"), log);
            view.frame(30, false);
            assertEquals(List.of("registered", "t0", "t10a", "micro-10a", "t10b", "t20"), log);
        }
    }

    /** 先に動いたタイマーが消したタイマーは、同じフレームで期限を迎えていても動かない（HTML §8.6 の clearTimeout は一覧から外す）。 */
    @Test
    void aTimerClearedByAnEarlierTimerDoesNotRun() {
        try (View view = view()) {
            List<String> log = new ArrayList<>();
            view.post(w -> {
                int[] second = new int[1];
                w.setTimeout(() -> { log.add("first"); w.clearTimeout(second[0]); }, 10);
                second[0] = w.setTimeout(() -> log.add("second"), 10);
                int[] interval = new int[1];
                interval[0] = w.setInterval(() -> {
                    log.add("tick");
                    if (log.stream().filter("tick"::equals).count() == 2) w.clearInterval(interval[0]);
                }, 10);
            });
            view.frame(10, false);
            view.frame(20, false);
            view.frame(30, false);
            view.frame(40, false);
            assertEquals(List.of("first", "tick", "tick"), log);
        }
    }

    /** 閉じたビューのタイマー・rAF・マイクロタスクは動かない。 */
    @Test
    void nothingRunsAfterClose() {
        List<String> log = new ArrayList<>();
        View view = view();
        Window w = view.window();
        w.setTimeout(() -> log.add("timer"), 0);
        w.requestAnimationFrame(t -> log.add("raf"));
        w.queueMicrotask(() -> log.add("micro"));
        view.close();
        view.frame(16, false);
        assertTrue(log.isEmpty(), log.toString());
    }
}
