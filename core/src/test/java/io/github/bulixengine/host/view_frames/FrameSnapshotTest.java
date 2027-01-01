package io.github.bulixengine.host.view_frames;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.ElementHandle;
import io.github.bulixengine.host.FrameSnapshot;
import io.github.bulixengine.host.HitResult;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.HTMLElement;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * 確定したフレームと描いたフレームの写し・要素のハンドル・論理と描画の分離した駆動（計画書 §2.5 の BX-362 の完了条件のうち、
 * 描画の時点の行）。公開 API だけを使う。
 */
class FrameSnapshotTest {

    /** 赤い 80×40 のボタン（枠なし）。変形は 1 秒かけて動く。 */
    private static final String MOVING = "<html><body style='margin:0;background:#fff'>"
            + "<button id='b' style='position:absolute;left:0;top:0;width:80px;height:40px;border:0;padding:0;background:rgb(255,0,0);"
            + "transition:transform 1000ms linear'></button></body></html>";

    private static View.Builder moving() {
        return BulixEngine.html(MOVING).size(400, 100).manualTime();
    }

    /** 確定したフレームを今の時刻で描く（分離した駆動の 1 回）。 */
    private static FrameSnapshot stepAndRender(View v, long t) {
        v.stepLogic(t);
        FrameSnapshot c = v.frames().committed().orElseThrow();
        v.render(c, t);
        return c;
    }

    private static int pixel(View v, int x, int y) {
        return v.pixels()[y * v.pixelWidth() + x];
    }

    @Test
    void nothingIsCommittedOrDrawnBeforeTheFirstFrame() {
        try (View v = moving().build()) {
            assertTrue(v.frames().committed().isEmpty(), "まだ確定していない");
            assertTrue(v.frames().drawn().isEmpty(), "まだ描いていない");
            v.stepLogic(0);
            FrameSnapshot c = v.frames().committed().orElseThrow();
            assertTrue(v.frames().drawn().isEmpty(), "確定しただけでは描いたことにならない");
            assertEquals(1, c.frameNumber());
            assertEquals(1, c.documentGeneration());
            assertEquals(List.of(new DOMRect(0, 0, 400, 100)), c.damage(), "まだ描いていないフレームはビュー全体");
            assertTrue(v.render(c, 0));
            FrameSnapshot d = v.frames().drawn().orElseThrow();
            assertEquals(1, d.frameNumber(), "描いたのは確定した 1 番");
            assertEquals(List.of(new DOMRect(0, 0, 400, 100)), d.damage(), "最初の描画は全面");
            assertFalse(v.render(c, 0), "同じフレームは描き直さない");
            assertSame(d, v.frames().drawn().orElseThrow(), "描かなかったら描いたフレームは進まない");
        }
    }

    /**
     * 移動中のボタン: 確定した時刻と描いた時刻をずらすと、描いたフレームの位置・当たり・局所の座標が画素と一致し、確定したフレームの位置とは
     * 違う（補間は描く時刻で引く）。
     */
    @Test
    void aMovingButtonIsFoundWhereItWasDrawnNotWhereItWasCommitted() {
        try (View v = moving().build()) {
            stepAndRender(v, 0);
            ElementHandle b = v.elements().handle(v.window().getDocument().getElementById("b"));
            ((HTMLElement) v.elements().resolve(b).orElseThrow()).getStyle().setProperty("transform", "translateX(200px)");
            v.stepLogic(1000); // 遷移はこの確定から 1 秒かけて 0 → 200 px
            FrameSnapshot committed = v.frames().committed().orElseThrow();
            assertTrue(v.render(committed, 1500), "確定したフレームを半分進んだ時刻で描く");
            FrameSnapshot drawn = v.frames().drawn().orElseThrow();
            assertEquals(committed.frameNumber(), drawn.frameNumber(), "同じ確定したフレーム");
            assertEquals(1500, drawn.timeMs());

            DOMRect at = committed.bounds(b).orElseThrow();
            DOMRect shown = drawn.bounds(b).orElseThrow();
            assertEquals(0, at.getX(), 0.5, "確定した時刻は始めの位置");
            assertEquals(100, shown.getX(), 0.5, "描いた時刻は半分の位置");
            assertEquals(80, shown.getWidth(), 0.5);

            double cx = shown.getX() + 60, cy = 20; // 描いた位置の中で、確定した位置の外
            assertEquals(0xFFFF0000, pixel(v, (int) cx, (int) cy), "描いた位置にボタンの画素");
            assertEquals(0xFFFFFFFF, pixel(v, 10, 20), "確定した位置の左端はもう描いていない");
            assertEquals(b, drawn.hitTest(cx, cy).orElseThrow().element(), "描いたフレームはボタンに当たる");
            assertTrue(committed.hitTest(cx, cy).map(h -> !h.element().equals(b)).orElse(true), "確定したフレームではそこにボタンは無い");
            assertEquals(b, committed.hitTest(10, 20).orElseThrow().element(), "確定したフレームは始めの位置で当たる");
            HitResult local = drawn.localCoords(b, cx, cy).orElseThrow();
            assertEquals(60, local.localX(), 0.5, "局所の座標は描いた変形を戻した値");
            assertEquals(20, local.localY(), 0.5);
        }
    }

    /** 確定したが描かなかったフレームは捨てられ、描いたフレームは描いたものだけを指す。番号は確定の順。 */
    @Test
    void aSkippedCommittedFrameIsNeverReportedAsDrawn() {
        try (View v = moving().build()) {
            stepAndRender(v, 0);
            FrameSnapshot first = v.frames().drawn().orElseThrow();
            for (String left : new String[] {"100px", "200px"}) {
                v.post(w -> ((HTMLElement) w.getDocument().getElementById("b")).getStyle().setProperty("left", left)).join();
                v.stepLogic(16);
            }
            FrameSnapshot latest = v.frames().committed().orElseThrow();
            assertEquals(first.frameNumber() + 2, latest.frameNumber(), "2 つ確定した");
            assertSame(first, v.frames().drawn().orElseThrow(), "描くまで描いたフレームは前のまま");
            ElementHandle b = v.elements().handle(v.window().getDocument().getElementById("b"));
            assertEquals(0, first.bounds(b).orElseThrow().getX(), 0.5, "描いたフレームは描いた位置を答え続ける");
            assertTrue(v.render(latest, 16));
            assertEquals(latest.frameNumber(), v.frames().drawn().orElseThrow().frameNumber(), "間の 1 つは飛ばして最新だけを描いた");
            assertEquals(200, v.frames().drawn().orElseThrow().bounds(b).orElseThrow().getX(), 0.5);
        }
    }

    /** 小さな箱の色だけを変えると、描き直した範囲はその箱を含み、ビュー全体ではない。 */
    @Test
    void damageCoversWhatChanged() {
        String page = "<html><body style='margin:0'><div id='a' style='position:absolute;left:300px;top:60px;width:20px;height:20px;background:blue'>"
                + "</div></body></html>";
        try (View v = BulixEngine.html(page).size(400, 100).manualTime().build()) {
            stepAndRender(v, 0);
            v.post(w -> ((HTMLElement) w.getDocument().getElementById("a")).getStyle().setProperty("background", "green")).join();
            stepAndRender(v, 16);
            List<DOMRect> damage = v.frames().drawn().orElseThrow().damage();
            assertFalse(damage.isEmpty(), "変えた所は描き直した");
            double area = 0;
            boolean covers = false;
            for (DOMRect r : damage) {
                area += r.getWidth() * r.getHeight();
                covers |= r.getLeft() <= 300 && r.getTop() <= 60 && r.getRight() >= 320 && r.getBottom() >= 80;
            }
            assertTrue(covers, "変えた箱を含む: " + damage);
            assertTrue(area < 400 * 100, "全面ではない: " + damage);
        }
    }

    /** 同じ id の文書を読み込み直すと文書の世代が進み、前のハンドルは何も指さず、新しいハンドルとも等しくない。 */
    @Test
    void reloadingTheSameIdsStartsANewGenerationOfHandles() {
        try (View v = moving().build()) {
            stepAndRender(v, 0);
            ElementHandle old = v.elements().handle(v.window().getDocument().getElementById("b"));
            assertEquals(old, v.elements().handle(v.window().getDocument().getElementById("b")), "同じ要素のハンドルは等しい");
            FrameSnapshot before = v.frames().drawn().orElseThrow();
            v.load(MOVING);
            ElementHandle fresh = v.elements().handle(v.window().getDocument().getElementById("b"));
            assertEquals(2, fresh.documentGeneration());
            assertNotEquals(old, fresh, "作者の id は鍵にしない");
            assertTrue(v.elements().resolve(old).isEmpty(), "前の文書のハンドル");
            assertTrue(v.frames().drawn().orElseThrow().bounds(fresh).isEmpty(), "まだ描いていない文書の要素は描いたフレームに無い");
            assertTrue(before.bounds(old).isPresent(), "前に描いたフレームは前の文書の位置を答え続ける");
            stepAndRender(v, 16);
            FrameSnapshot after = v.frames().drawn().orElseThrow();
            assertEquals(2, after.documentGeneration());
            assertTrue(after.bounds(fresh).isPresent());
            assertTrue(after.bounds(old).isEmpty(), "新しい文書のフレームに前のハンドルの要素は無い");
            assertEquals(fresh, after.hitTest(10, 10).orElseThrow().element());
        }
    }

    /** ハンドルの作り方と戻し方の条件（他のビュー・作っただけの要素・外した要素・スレッド）。 */
    @Test
    void handlesBelongToOneViewAndOneConnectedElement() {
        try (View v = moving().build(); View other = moving().build()) {
            stepAndRender(v, 0);
            stepAndRender(other, 0);
            var doc = v.window().getDocument();
            Element foreign = other.window().getDocument().getElementById("b");
            assertThrows(IllegalArgumentException.class, () -> v.elements().handle(foreign), "他のビューの要素");
            assertThrows(IllegalArgumentException.class, () -> v.elements().handle(doc.createElement("div")), "作っただけの要素");
            ElementHandle otherB = other.elements().handle(foreign);
            assertTrue(v.elements().resolve(otherB).isEmpty(), "他のビューのハンドル");
            assertTrue(v.frames().drawn().orElseThrow().bounds(otherB).isEmpty(), "他のビューのハンドルは照会でも空");
            assertThrows(IllegalArgumentException.class, () -> v.render(other.frames().committed().orElseThrow(), 0), "他のビューのフレーム");

            Element b = doc.getElementById("b");
            ElementHandle h = v.elements().handle(b);
            assertSame(b, v.elements().resolve(h).orElseThrow());
            b.remove();
            assertTrue(v.elements().resolve(h).isEmpty(), "外した要素");
            stepAndRender(v, 16);
            assertTrue(v.frames().drawn().orElseThrow().bounds(h).isEmpty(), "外した後に描いたフレームに無い");
            assertTrue(v.frames().drawn().orElseThrow().hitTest(10, 10).isEmpty());
        }
    }

    /** 文字・疑似要素に当たると、それを持つ要素のハンドル。スクロールの的は手前から、最後はビューポート（文書の根の要素）。 */
    @Test
    void hitsReportTheElementThatOwnsTheTextAndScrollTargetsEndAtTheViewport() {
        String page = "<html><head><style>#q::before{content:'PRE';font-size:40px}</style></head>"
                + "<body style='margin:0;font-size:40px;height:2000px'>"
                + "<p id='p' style='margin:0'>Hello <b id='b'>world</b></p><div id='q'></div>"
                + "<div id='s' style='overflow:auto;width:200px;height:50px'><div style='height:500px'>x</div></div></body></html>";
        try (View v = BulixEngine.html(page).size(400, 300).manualTime().build()) {
            stepAndRender(v, 0);
            var doc = v.window().getDocument();
            FrameSnapshot d = v.frames().drawn().orElseThrow();
            ElementHandle p = v.elements().handle(doc.getElementById("p"));
            ElementHandle b = v.elements().handle(doc.getElementById("b"));
            ElementHandle q = v.elements().handle(doc.getElementById("q"));
            ElementHandle s = v.elements().handle(doc.getElementById("s"));
            DOMRect br = d.bounds(b).orElseThrow();
            assertEquals(b, d.hitTest(br.getX() + 5, br.getY() + br.getHeight() / 2).orElseThrow().element(), "b の中の文字");
            assertEquals(p, d.hitTest(5, br.getY() + br.getHeight() / 2).orElseThrow().element(), "p の直下の文字");
            DOMRect qr = d.bounds(q).orElseThrow();
            assertEquals(q, d.hitTest(qr.getX() + 5, qr.getY() + qr.getHeight() / 2).orElseThrow().element(), "::before の文字は持ち主の要素");
            DOMRect sr = d.bounds(s).orElseThrow();
            List<HitResult> scrollers = d.scrollContainersAt(sr.getX() + 10, sr.getY() + 10);
            ElementHandle root = v.elements().handle(doc.getDocumentElement());
            assertEquals(List.of(s, root), scrollers.stream().map(HitResult::element).toList(), "手前の箱からビューポートへ");
        }
    }

    /** 座標は CSS px で、DPR に依らず同じ位置と当たり（画素だけが DPR 倍）。 */
    @Test
    void coordinatesAreCssPixelsAtAnyDevicePixelRatio() {
        try (View one = moving().build(); View two = moving().devicePixelRatio(2).build()) {
            for (View v : List.of(one, two)) stepAndRender(v, 0);
            assertEquals(2 * one.pixelWidth(), two.pixelWidth());
            for (View v : List.of(one, two)) {
                FrameSnapshot d = v.frames().drawn().orElseThrow();
                ElementHandle b = v.elements().handle(v.window().getDocument().getElementById("b"));
                assertEquals(new DOMRect(0, 0, 80, 40), d.bounds(b).orElseThrow());
                assertEquals(b, d.hitTest(79, 39).orElseThrow().element());
                assertTrue(d.hitTest(81, 20).isEmpty());
            }
        }
    }

    /** ワーカー方式: 論理の側が止まっている間も、描いたフレームはすぐ答える。要素とハンドルの行き来は論理の側だけ。 */
    @Test
    void theDrawnFrameAnswersWhileTheLogicThreadIsBlocked() throws Exception {
        try (View v = moving().workerThread().build()) {
            AtomicReference<ElementHandle> b = new AtomicReference<>();
            v.post(w -> b.set(v.elements().handle(w.getDocument().getElementById("b")))).join();
            v.stepLogic(0);
            v.post(w -> { }).join(); // 頼んだフレームを確定させる
            assertTrue(v.render(v.frames().committed().orElseThrow(), 0));
            assertThrows(IllegalStateException.class, v::elements, "ワーカー方式の要素の行き来は post の中から");

            CountDownLatch hold = new CountDownLatch(1), holding = new CountDownLatch(1);
            var blocked = v.post(w -> {
                holding.countDown();
                try {
                    hold.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(holding.await(10, TimeUnit.SECONDS));
            try {
                v.stepLogic(16); // 論理の側は止まっているので確定しない
                FrameSnapshot d = v.frames().drawn().orElseThrow();
                assertEquals(b.get(), d.hitTest(40, 20).orElseThrow().element(), "止まっている間もすぐ答える");
                assertEquals(new DOMRect(0, 0, 80, 40), d.bounds(b.get()).orElseThrow());
            } finally {
                hold.countDown();
            }
            blocked.join();
            var e = assertThrows(CompletionException.class, () -> v.post(w -> v.render(v.frames().committed().orElseThrow(), 0)).join());
            assertInstanceOf(IllegalStateException.class, e.getCause(), "描くのは描画の側");
        }
    }

    /** 簡易の {@code frame} と、論理と描画を分けた駆動は同じ経路: 同じ時刻の列で同じ画素・同じ番号・同じ位置の写し。 */
    @Test
    void theSimpleFrameAndTheSplitDrivingDrawTheSameThing() {
        try (View simple = moving().build(); View split = moving().build()) {
            for (View v : List.of(simple, split)) {
                v.post(w -> ((HTMLElement) w.getDocument().getElementById("b")).getStyle().setProperty("transform", "translateX(200px)"));
            }
            for (long t = 0; t <= 1200; t += 300) {
                assertTrue(simple.frame(t, false) | t > 1000, "動いている間は毎回描く");
                stepAndRender(split, t);
                FrameSnapshot a = simple.frames().drawn().orElseThrow(), b = split.frames().drawn().orElseThrow();
                assertEquals(a.frameNumber(), b.frameNumber(), "t=" + t);
                assertEquals(a.timeMs(), b.timeMs(), "t=" + t);
                ElementHandle ha = simple.elements().handle(simple.window().getDocument().getElementById("b"));
                ElementHandle hb = split.elements().handle(split.window().getDocument().getElementById("b"));
                assertEquals(a.bounds(ha).orElseThrow(), b.bounds(hb).orElseThrow(), "t=" + t);
                assertTrue(java.util.Arrays.equals(simple.pixels(), split.pixels()), "t=" + t);
            }
        }
    }

    /** 閉じたビューは写しを返さない。 */
    @Test
    void theSameCommittedFrameIsOneSnapshotUntilTheNextCommit() {
        try (View v = moving().build()) {
            v.stepLogic(0);
            FrameSnapshot a = v.frames().committed().orElseThrow();
            assertSame(a, v.frames().committed().orElseThrow(), "同じフレームを何度問うても同じ写し（毎回作り直さない。BX-365C）");
            v.render(a, 0);
            v.elements().resolve(a.hitTest(10, 10).orElseThrow().element()).orElseThrow().setAttribute("title", "x");
            v.stepLogic(16);
            FrameSnapshot b = v.frames().committed().orElseThrow();
            assertNotEquals(a.frameNumber(), b.frameNumber(), "次に確定したフレームは新しい写し");
            assertSame(b, v.frames().committed().orElseThrow());
        }
    }

    @Test
    void aClosedViewHasNoFrames() {
        View v = moving().build();
        stepAndRender(v, 0);
        FrameSnapshot c = v.frames().committed().orElseThrow();
        v.close();
        assertTrue(v.frames().committed().isEmpty());
        assertTrue(v.frames().drawn().isEmpty());
        assertFalse(v.render(c, 16));
    }
}
