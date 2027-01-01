package io.github.bulixengine.whole_page.user_input;

import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.input.KeyCodes;

import io.github.bulixengine.api.event.KeyboardEvent;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * BX-338（計画書 §3.6 ③）: 高頻度の入力と重いレイアウトを重ねる。押すたびに 2,000 行の幅が変わる文書へ、窓のスレッドが移動・ボタン・
 * キー・文字・IME を高頻度で入れ、フレームを頼み続ける。ワーカーと呼び手のスレッドで、文書が受けたイベントの列（押下・解放・クリック・
 * キー・入力・フォーカス・IME）が同じ順で、全てが届き、終わった後に滞留が残らない。キューの長さ・待ち時間・処理時間を測って出す（入力を
 * 間引かない。順を保つ）。
 */
class InputBacklogTest {
    private static final String PAGE;

    static {
        StringBuilder b = new StringBuilder("<html><head><style>body{margin:0} .row{width:300px;height:4px;font-size:2px}"
                + " body.wide .row{width:340px;padding-left:3px} #pad{position:absolute;left:0;top:0;width:200px;height:40px;background:#eee}"
                + " #pad:hover{background:#ccc} #toggle{position:absolute;left:210px;top:0;width:80px;height:30px}"
                + " #field{position:absolute;left:210px;top:40px;width:80px;height:20px} #list{position:absolute;left:0;top:70px}</style></head>"
                + "<body><div id='pad'></div><button id='toggle'>t</button><input id='field' type='text'><div id='list'>");
        for (int i = 0; i < 2000; i++) b.append("<div class='row'>row ").append(i).append(" text text</div>");
        PAGE = b.append("</div></body></html>").toString();
    }

    private record Run(List<String> events, LogicLoop.Stats stats, String fieldValue, int frameRequests) {}

    @Test
    void workerAndCallerSeeTheSameEventsInTheSameOrderAndNothingIsLeftBehind() {
        Run caller = drive(false);
        Run worker = drive(true);
        assertFalse(caller.events().isEmpty());
        assertEquals(caller.events(), worker.events(), "ボタン・キー・文字・IME・フォーカスの順はワーカーでも同じ（入力を落とさない・入れ替えない）");
        assertEquals(caller.fieldValue(), worker.fieldValue());
        long clicks = caller.events().stream().filter(e -> e.startsWith("click toggle")).count();
        assertEquals(TOGGLES, clicks, "押した数だけクリックが届く");
        for (Run r : List.of(caller, worker)) {
            assertEquals(0, r.stats().pendingWork(), "終わった後に入力が残らない");
            assertEquals(0, r.stats().queued());
        }
        LogicLoop.Stats w = worker.stats();
        // 入れた仕事（入力と押すたびの切り替え）＋まとまったフレームの頼み 1 つ＋数えの遅れ 1 つ（取り出してから数を減らすので、取り出しの
        // スレッド 1 本ぶん多く見えうる）。フレームの頼みがまとまらなければ、頼んだ 60 回のぶん溢れる。
        assertTrue(w.maxQueued() <= INPUTS + TOGGLES + 1 + 1, "キューの長さは入れた仕事とフレームの頼み 1 つまで（フレームの頼みはまとまる）: " + w);
        System.out.printf("input-backlog worker: inputs=%d frameRequests=%d processed=%d maxQueued=%d maxWait=%.2fms busy=%.1fms%n",
                INPUTS, worker.frameRequests(), w.processed(), w.maxQueued(), w.maxWaitNs() / 1e6, w.busyNs() / 1e6);
        System.out.printf("input-backlog caller: processed=%d busy=%.1fms%n", caller.stats().processed(), caller.stats().busyNs() / 1e6);
    }

    /** 入れた入力の数（移動・ボタン・キー・文字・IME。{@link #drive} の数え）。 */
    private static final int INPUTS = 60 * 10 + 12 * 3 + 9 * (3 + 2 + 2 + 3);

    /** 試験が論理のスレッドへ入れた切り替えの仕事の数（押すたびに 1 つ）。 */
    private static final int TOGGLES = 12;

    private static Run drive(boolean worker) {
        LogicLoop loop = worker ? LogicLoop.worker("input-backlog") : new LogicLoop(LogicLoop.CALLER);
        StandaloneHost h = new StandaloneHost(PAGE, 320, 240, FontResolver.FALLBACK, loop);
        List<String> events = Collections.synchronizedList(new ArrayList<>());
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(320, 240)) {
            long t = 1000;
            h.frame(t, be, true);
            settle(h);
            h.post(() -> {
                var doc = h.document();
                for (String type : List.of("mousedown", "mouseup", "click", "keydown", "keyup", "input", "focusin", "compositionstart",
                        "compositionend")) {
                    doc.addEventListener(type, e -> events.add(type + " " + id(e)));
                }
            });
            settle(h);
            int requests = 0;
            int inputs = 0;
            for (int r = 0; r < 60; r++) {
                for (int i = 0; i < 10; i++) { // 移動を高頻度で（パッドの上を往復）
                    h.mouseMove(5 + (r * 10 + i) % 190, 10 + i);
                    inputs++;
                }
                if (r % 5 == 0) { // 押す: 2,000 行の幅が変わる（重いレイアウト）
                    h.mouseMove(240, 10);
                    h.mouseButton(true, 0);
                    h.mouseButton(false, 0);
                    inputs += 3;
                    h.post(() -> h.root().getNodeById("toggle").getOwnerDocument().getBody().getClassList().toggle("wide"));
                }
                if (r % 7 == 0) { // 欄を押して、キー・文字・IME
                    h.mouseMove(240, 50);
                    h.mouseButton(true, 0);
                    h.mouseButton(false, 0);
                    h.keyDown(KeyCodes.A, 0);
                    h.keyUp(KeyCodes.A, 0);
                    h.charTyped('a');
                    h.charTyped('b');
                    h.compositionStart();
                    h.compositionUpdate("か", 1);
                    h.compositionEnd("か");
                    inputs += 3 + 2 + 2 + 3;
                }
                h.frame(t += 16, be, false); // 窓の拍ごとにフレームを頼む（論理の側が重い間はまとまる）
                requests++;
            }
            assertEquals(INPUTS, inputs);
            for (int i = 0; i < 40 && (h.needsFrame() || loop.busy()); i++) {
                settle(h);
                h.frame(t += 16, be, false);
            }
            settle(h);
            CompletableFuture<String> value = new CompletableFuture<>();
            h.post(() -> {
                HtmlNode f = h.root().getNodeById("field");
                value.complete(f.getAttribute("value"));
            });
            String v = value.orTimeout(10, TimeUnit.SECONDS).join();
            settle(h);
            idle(loop);
            return new Run(List.copyOf(events), loop.stats(), v, requests);
        } finally {
            h.close();
        }
    }

    private static String id(io.github.bulixengine.api.event.Event e) {
        String key = e instanceof KeyboardEvent k ? " " + k.getKey() : "";
        return (e.getTarget() instanceof io.github.bulixengine.api.dom.Element el ? el.getId() : "?") + key;
    }

    private static void settle(StandaloneHost h) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        h.post(() -> done.complete(null));
        done.orTimeout(30, TimeUnit.SECONDS).join();
    }

    /**
     * 論理のスレッドが片付け終えるのを待つ。{@link #settle} の仕事は中で知らせを完了させ、数（{@code pendingWork}）は仕事が戻った後に
     * 減るので、知らせの直後に読む数には動いている最中の自分が残りうる（{@link LogicLoop#busy} は数を減らした後に下りる）。
     */
    private static void idle(LogicLoop loop) {
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (loop.busy() && System.nanoTime() < deadline) Thread.onSpinWait();
        assertFalse(loop.busy(), "論理のスレッドが片付け終えた");
    }
}
