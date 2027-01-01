package io.github.bulixengine.whole_page.motion;

import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.platform.window.CursorShape;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * BX-329 ⑥: 当たり判定は描いた時刻の変形で答える（決定 DN。計画書 §1.8 の実測の再現）。描画の側は確定したフレームを自分の時刻で描き進めるので
 * （BX-287）、論理の側が次のフレームを確定しない間も、描いた画素・カーソル・窓の問いの当たり・入力の的が同じ位置を答える。
 *
 * <p>直す前は、{@code RenderFrame#at} が描く時刻だけを替えて変形の木（{@code TransformTree}）の時刻を替えず、論理の側の当たり判定も確定した
 * 時刻の変形を読んだので、描画だけを 250 ms 進めると画素は x = 50..100、当たりとカーソルは x = 0..50 のままだった（次の確定で直った）。</p>
 */
class DrawnTimeHitTest {
    private static final int W = 400, H = 100;
    private static final String DOC = "<html><head><style>"
            + "body{margin:0}"
            + "@keyframes slide{from{transform:translateX(0)}to{transform:translateX(200px)}}"
            + "#m{position:absolute;left:0;top:0;width:50px;height:50px;border:0;padding:0;background:#c33;cursor:pointer;"
            + "animation:slide 1000ms linear infinite}"
            + "</style></head><body><button id='m'></button></body></html>";
    private static final long T0 = 10_000L;

    /** ワーカーが今入っている仕事を全て片付けるまで待つ（仕事の終わりの知らせを待つだけ。実時間を眠らない）。 */
    private static void settle(StandaloneHost v) throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        v.post(() -> done.complete(null));
        done.get(20, TimeUnit.SECONDS);
    }

    private static String logicHit(StandaloneHost v, double x, double y) throws Exception {
        CompletableFuture<String> r = new CompletableFuture<>();
        v.post(() -> {
            SceneHit h = v.ui().hitTest(x, y);
            r.complete(h != null ? h.baseId() : "");
        });
        return r.get(20, TimeUnit.SECONDS);
    }

    private static boolean red(SoftwareRenderBackend b, int x, int y) {
        return b.pixmap().getStraight(x, y) == 0xFFCC3333;
    }

    /** 論理の側を進めずに描画だけを 250 ms 進めた（呼び手のスレッドのホスト）: 論理の側の当たり判定も描いた位置で当てる。 */
    @Test
    void drawingAheadOfTheLogicMovesTheHitsWithThePixels() throws Exception {
        try (StandaloneHost v = new StandaloneHost(DOC, W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            v.clock(new Clock.Manual());
            v.frame(T0, b, true);
            assertTrue(v.draw(b, T0 + 250, false), "確定したフレームの補間を描画の側の時刻で描く");
            assertTrue(red(b, 80, 25), "1/4 周: 箱は x = 50..100");
            assertFalse(red(b, 20, 25));
            assertEquals("m", logicHit(v, 80, 25), "論理の側の当たりも描いた位置");
            assertEquals("", logicHit(v, 20, 25));
            assertEquals(CursorShape.POINTER, v.cursorAt(80, 25), "カーソルも描いた位置");
            assertEquals(CursorShape.DEFAULT, v.cursorAt(20, 25));
            assertEquals("m", v.drawnFrame().hit(80, 25).baseId(), "描いたフレームの当たり");
        }
    }

    /**
     * 論理のワーカーが塞がっている間に描画が進む: 窓の問い（カーソル・UI の上か・ホイールの的）は描いたフレームから答え、塞いでいる間に押した
     * クリックは、ワーカーが動き出すと描いた位置の要素に届く。
     */
    @Test
    void whileTheWorkerIsBlockedTheDrawnFrameAnswersAndTheClickReachesWhatWasDrawn() throws Exception {
        StandaloneHost v = new StandaloneHost(DOC, W, H, FontResolver.FALLBACK, LogicLoop.worker("drawn-hit-test"));
        try (SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            v.clock(new Clock.Manual());
            AtomicInteger clicks = new AtomicInteger();
            v.post(() -> ((HtmlElement) v.root().getNodeById("m")).addEventListener("click", e -> clicks.incrementAndGet()));
            v.requestFrame(T0, true);
            settle(v);
            assertTrue(v.draw(b, T0, false));

            CountDownLatch gate = new CountDownLatch(1);
            v.post(() -> {
                try {
                    assertTrue(gate.await(20, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            });
            assertTrue(v.draw(b, T0 + 250, false), "ワーカーを待たずに描き進める");
            assertTrue(red(b, 80, 25));
            assertFalse(red(b, 20, 25));
            assertEquals(CursorShape.POINTER, v.cursorAt(80, 25));
            assertEquals(CursorShape.DEFAULT, v.cursorAt(20, 25));
            assertTrue(v.isPointerOverUi(80, 25), "ワーカーが答えられないので描いたフレームから答える");
            assertFalse(v.isPointerOverUi(20, 25));
            v.mouseMove(80, 25);
            v.mouseButton(true, 0);
            v.mouseButton(false, 0);

            gate.countDown();
            settle(v);
            assertEquals(1, clicks.get(), "塞いでいる間に押したクリックは描いた位置の要素に届く");
            assertEquals("m", logicHit(v, 80, 25));
            assertTrue(v.isPointerOverUi(80, 25), "論理の側の答えも同じ");
            assertFalse(v.isPointerOverUi(20, 25));
        } finally {
            v.close();
        }
    }
}
