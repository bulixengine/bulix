package io.github.bulixengine.whole_page.scrolling;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

/**
 * 滑らかなスクロールは、論理の側が塞がっている間も描画の側で進む（BX-371 ①）: 確定したフレームが減速の曲線を持ち、描画のスレッドは自分の時刻で引く。
 * その絵は、同じ時刻を呼び手のスレッドで組み直したホストと画素まで同じ。以前は論理の段だけが量を進め、塞がった間（200 ms で 12 枚）は止まっていた。
 */
class ScrollWhileLogicBlockedTest {
    private static final int W = 160, H = 120;

    /** 高さ 20px の行が {@code rows} 本（行ごとに違う色）入った、高さ 100px の箱。 */
    private static String page(int rows) {
        StringBuilder b = new StringBuilder("<style>html,body{margin:0;background:#fff}#sc{width:140px;height:100px;overflow-y:auto}.r{height:20px}</style><div id=sc>");
        for (int i = 0; i < rows; i++) b.append("<div class=r style=\"background:rgb(").append(i * 37 % 256).append(',').append(i * 91 % 256).append(',').append(i % 256).append(")\"></div>");
        return b.append("</div>").toString();
    }

    /** 論理の側がワーカーで動くホストと、同じ操作を呼び手のスレッドで回すホスト。 */
    private static final class Pair implements AutoCloseable {
        final StandaloneHost caller, worker;
        final SoftwareRenderBackend a, b;
        private CountDownLatch gate;

        Pair(String html, float dpr) throws Exception {
            caller = new StandaloneHost(html, W, H, dpr, FontResolver.FALLBACK, new LogicLoop(LogicLoop.CALLER));
            worker = new StandaloneHost(html, W, H, dpr, FontResolver.FALLBACK, LogicLoop.worker("scroll-blocked-test"));
            a = new SoftwareRenderBackend(W, H, dpr);
            b = new SoftwareRenderBackend(W, H, dpr);
            for (StandaloneHost v : new StandaloneHost[] {caller, worker}) v.clock(new Clock.Manual());
        }

        /** 両方で時刻 {@code t} のフレームを組んで描く。 */
        void frame(long t) throws Exception {
            caller.frame(t, a, true);
            worker.requestFrame(t, true);
            settle();
            worker.draw(b, t, false);
        }

        void wheel(double notches) {
            for (StandaloneHost v : new StandaloneHost[] {caller, worker}) {
                v.mouseMove(50, 50);
                v.scroll(0, notches);
            }
        }

        void settle() throws Exception {
            CompletableFuture<Void> done = new CompletableFuture<>();
            worker.post(() -> done.complete(null));
            done.get(20, TimeUnit.SECONDS);
        }

        void block() {
            gate = new CountDownLatch(1);
            CountDownLatch g = gate;
            worker.post(() -> {
                try {
                    assertTrue(g.await(20, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            });
        }

        void release() throws Exception {
            gate.countDown();
            gate = null;
            settle();
        }

        void same(String what) {
            assertArrayEquals(a.pixmap().pixels(), b.pixmap().pixels(), what);
        }

        @Override
        public void close() {
            if (gate != null) gate.countDown();
            caller.close();
            worker.close();
            a.close();
            b.close();
        }
    }

    private static float drawnY(StandaloneHost v) {
        RenderFrame f = v.ui().drawnFrame();
        HtmlNode sc = v.root().getNodeById("sc");
        return f.scene().properties().scroll.offsets().getScrollY(sc);
    }

    /** 論理を 200 ms 塞いだ間の 12 枚が全て進み、呼び手のホストと画素まで同じ。塞ぎが終わった後も戻らず、同じ絵に着く。 */
    @Test
    void theScrollGoesOnWhileTheLogicThreadIsBlocked() throws Exception {
        for (float dpr : new float[] {1f, 1.5f, 2f}) {
            try (Pair p = new Pair(page(60), dpr)) {
                p.frame(1000);
                p.wheel(-5);
                p.frame(1016);
                p.same("動き始め");
                RenderFrame committed = p.worker.committedFrame();
                p.block();
                int still = 0;
                List<Float> path = new ArrayList<>(List.of(drawnY(p.worker)));
                for (long t = 1032; t <= 1216; t += 16) {
                    p.caller.frame(t, p.a, true);
                    p.worker.frame(t, p.b, false);
                    assertSame(committed, p.worker.committedFrame(), "塞がれていて次のフレームは確定していない");
                    path.add(drawnY(p.worker));
                    if (path.get(path.size() - 1).equals(path.get(path.size() - 2))) still++;
                }
                assertEquals(0, still, "dpr " + dpr + ": 止まっていたフレームの数（12 枚のうち）。量の列 " + path);
                p.same("dpr " + dpr + ": 塞がれている間の絵が、同じ時刻を組み直した絵と同じ");
                p.release();
                for (long t = 1232; t <= 1600; t += 16) {
                    p.frame(t);
                    p.same("dpr " + dpr + ": 塞ぎが終わった後 " + t);
                }
                assertEquals(200f, drawnY(p.worker), "目標に着く");
                assertFalse(p.worker.draw(p.b, 1616, false), "着いた後は同じフレームを描き直さない");
            }
        }
    }

    /** 塞がれている間、描画だけを {@code from} から {@code to} まで 16 ms おきに進め、量の列を返す（呼び手のホストは毎回組み直す）。 */
    private static List<Float> drawAhead(Pair p, long from, long to, boolean compare, String what) {
        List<Float> path = new ArrayList<>();
        for (long t = from; t <= to; t += 16) {
            p.caller.frame(t, p.a, true);
            p.worker.frame(t, p.b, false);
            path.add(drawnY(p.worker));
            if (compare) p.same(what + " " + t);
        }
        return path;
    }

    private static void ascending(List<Float> path) {
        for (int i = 1; i < path.size(); i++) assertTrue(path.get(i) >= path.get(i - 1), "戻らない: " + path);
    }

    /** 貼り付く箱（スクロールの木が置く）と、箱の中で動く編集の欄のキャレット・選択（重ね描き）も、組み直した絵と同じ位置に描く。 */
    @Test
    void stickyBoxesAndTheCaretMoveWithTheContent() throws Exception {
        String rows = "<div style=\"height:60px;background:#cde\"></div>".repeat(8);
        String css = "<style>html,body{margin:0;background:#fff}#sc{width:140px;height:100px;overflow-y:auto}input,textarea{display:block;box-sizing:border-box;"
                + "width:100px;height:30px;border:0;padding:0;margin:0;background:#fff;outline:none;resize:none}</style>";
        List<String> pages = List.of(
                css + "<div id=sc><div style=\"position:sticky;top:0;height:20px;background:#f80\"></div><input id=f value=abcdef>" + rows + "</div>",
                css + "<div id=sc><div style=\"height:70px;background:#dec\"></div><textarea id=f>abcdef</textarea>" + rows + "</div>",
                css + "<div id=sc><div style=\"height:70px;background:#dec\"></div><div id=f contenteditable style=\"height:30px\">abcdef</div>" + rows + "</div>");
        for (String html : pages) {
            for (boolean select : new boolean[] {false, true}) {
                try (Pair p = new Pair(html, 1f)) {
                    p.frame(1000);
                    for (StandaloneHost v : new StandaloneHost[] {p.caller, p.worker}) {
                        v.post(() -> v.document().getElementById("f").focus());
                        if (select) v.keyDown(io.github.bulixengine.platform.window.KeyCodes.A, io.github.bulixengine.platform.window.KeyCodes.MOD_CONTROL);
                    }
                    p.frame(1016);
                    assertFalse(p.worker.committedFrame().overlays().isEmpty(), "重ね描きがある前提: " + html);
                    p.wheel(-1);
                    p.frame(1032);
                    p.same("動き始め");
                    p.block();
                    List<Float> path = drawAhead(p, 1048, 1240, true, select + " " + html);
                    assertTrue(path.get(path.size() - 1) > path.get(0), "進んだ前提: " + path);
                }
            }
        }
    }

    /** 組んだ窓の端より先は描かずに止まり（空の所を見せない）、論理の側が次の窓を組んだら続きが進む。 */
    @Test
    void theDrawnAmountStopsAtTheBuiltWindow() throws Exception {
        try (Pair p = new Pair(page(600), 1f)) {
            p.frame(1000);
            for (StandaloneHost v : new StandaloneHost[] {p.caller, p.worker}) {
                v.post(() -> v.input().scrolling().key(v.root().getNodeById("sc"), io.github.bulixengine.platform.window.KeyCodes.END, false));
            }
            p.frame(1016);
            p.block();
            List<Float> path = drawAhead(p, 1032, 1532, false, "");
            ascending(path);
            float edge = path.get(path.size() - 1);
            assertTrue(edge < 11900f && edge > drawnY(p.worker) - 1f, "窓の端で止まる: " + path);
            for (int y = 5; y < 100; y += 10) {
                int row = (int) ((edge + y) / 20f);
                assertEquals(0xFF000000 | row * 37 % 256 << 16 | row * 91 % 256 << 8 | row % 256, p.b.pixmap().getStraight(10, y), "組んだ行だけが見える: " + row);
            }
            p.release();
            for (long t = 1548; t <= 1800; t += 16) p.frame(t);
            p.same("次の窓を組んだ後");
            assertEquals(11900f, drawnY(p.worker));
        }
    }

    /** 描いた量が進んだ後の当たり判定・カーソルは、描いた位置で答える（論理の側が塞がれていても、動いていても）。 */
    @Test
    void hitsFollowTheDrawnAmount() throws Exception {
        String html = "<style>html,body{margin:0}#sc{width:140px;height:100px;overflow-y:auto}.r{height:20px}</style><div id=sc>"
                + java.util.stream.IntStream.range(0, 60).mapToObj(i -> "<div class=r id=r" + i + (i >= 10 ? " style=\"cursor:pointer\"" : "") + "></div>")
                .collect(java.util.stream.Collectors.joining()) + "</div>";
        try (Pair p = new Pair(html, 1f)) {
            p.frame(1000);
            p.wheel(-5);
            p.frame(1016);
            p.block();
            assertEquals(io.github.bulixengine.platform.window.CursorShape.DEFAULT, p.worker.cursorAt(50, 5));
            drawAhead(p, 1032, 1400, false, "");
            assertEquals("r10", p.worker.drawnFrame().hit(50, 5).baseId());
            assertEquals(io.github.bulixengine.platform.window.CursorShape.POINTER, p.worker.cursorAt(50, 5));
            p.release();
        }
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK); SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            v.clock(new Clock.Manual());
            v.frame(1000, b, true);
            v.mouseMove(50, 50);
            v.scroll(0, -5);
            v.frame(1016, b, true);
            v.draw(b, 1400, false);
            assertEquals("r10", v.ui().hitTest(50, 5).baseId(), "論理の側の当たりも描いた位置");
        }
    }

    /** 途中で目標を置き直しても、描いた位置から続ける（跳ばない・戻らない）。 */
    @Test
    void anotherNotchContinuesFromTheDrawnPosition() throws Exception {
        try (Pair p = new Pair(page(60), 1f)) {
            p.frame(1000);
            p.wheel(-3);
            p.frame(1016);
            p.block();
            List<Float> path = new ArrayList<>(drawAhead(p, 1032, 1080, true, "1 回目"));
            p.wheel(-3);
            p.release();
            for (long t = 1096; t <= 1500; t += 16) {
                p.frame(t);
                p.same("2 回目 " + t);
                path.add(drawnY(p.worker));
            }
            ascending(path);
            assertEquals(240f, path.get(path.size() - 1));
        }
    }

    /** しばらく止まっていた画面でも、最初のフレームで目標の近くまで跳ばない（以前は、止まっていた時間を 100 ms まで数えて 9 割近く進めた）。 */
    @Test
    void theFirstFrameAfterAPauseDoesNotJump() throws Exception {
        try (Pair p = new Pair(page(60), 1f)) {
            p.frame(1000);
            p.wheel(-5);
            p.frame(9000);
            float first = drawnY(p.worker);
            assertTrue(first > 0f && first <= 62f, "1 フレーム分（3 割）だけ進む: " + first);
        }
    }

    /** つまみを動かしたら、前の減速の目標へは戻らない。 */
    @Test
    void draggingTheThumbStopsTheGlide() throws Exception {
        try (Pair p = new Pair(page(60), 1f)) {
            p.frame(1000);
            p.wheel(-5);
            p.frame(1016);
            for (StandaloneHost v : new StandaloneHost[] {p.caller, p.worker}) {
                v.post(() -> assertTrue(v.input().scrolling().drag(v.root().getNodeById("sc"), io.github.bulixengine.core.l5_host.user_input.ScrollInput.SB_V_THUMB, 137, 98)));
            }
            for (long t = 1032; t <= 1400; t += 16) p.frame(t);
            p.same("端のまま");
            assertEquals(1100f, drawnY(p.worker), "つまんだ端のまま");
        }
    }
}
