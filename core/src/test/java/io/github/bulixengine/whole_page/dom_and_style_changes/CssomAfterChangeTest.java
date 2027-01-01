package io.github.bulixengine.whole_page.dom_and_style_changes;

import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.observer.ResizeObserverEntry;
import io.github.bulixengine.api.html.HTMLElement;

import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.observer.ResizeObserver;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 変更の直後の CSSOM の問い（BX-352。決定 DP。計画書 §1.8 の 重さ「高」の不具合 の 2 件）: 論理のスレッドの上の問いは、台帳の変更をフレームと同じ経路で組んでから
 * 答え、答えは次のフレームの後の値・最初から組んだ面の値と一致する。変更が無ければ組まない。ほかのスレッドの問いは確定したフレームから答える。
 * 要素の位置は全層の索引を作らずに道で引き、1 件の問いの確保が行の総数に比例しない。
 */
class CssomAfterChangeTest {

    private static final int W = 400;
    private static final int H = 300;

    private static final String DOC = """
            <html><head><style>
              body { margin: 0; }
              #a { height: 20px; background: #00f; }
              #b { height: 30px; }
              #p { width: 200px; height: 40px; }
              #c { width: 10px; height: 10px; margin-left: 15px; }
              #s { height: 100px; overflow-y: auto; }
              #s div { height: 50px; }
              #cols { columns: 3; column-gap: 0; width: 300px; }
              #cols p { margin: 0; height: 20px; }
            </style></head><body>
              <div id="a"></div><div id="b"></div>
              <div id="p"><div id="c"></div></div>
              <div id="s"><div id="s0"></div><div id="s1"></div><div id="s2"></div><div id="s3"></div></div>
              <div id="cols"><p id="k0"></p><p id="k1"></p><p id="k2"></p><p id="k3"></p><p id="k4"></p><p id="k5"></p></div>
            </body></html>
            """;

    /** 時計を止めて 1 枚組んだ面（論理のスレッドは呼び手のスレッド）。 */
    private static final class Page implements AutoCloseable {
        final StandaloneHost view;
        final MutationScenario.NoDraw none = new MutationScenario.NoDraw();
        long t = 10_000L;

        Page(String html) {
            this(new StandaloneHost(html, W, H, FontResolver.FALLBACK));
        }

        Page(StandaloneHost host) {
            view = host;
            view.clock(new Clock.Manual());
            draw();
        }

        void draw() {
            view.frame(t += 16, none, true);
        }

        HTMLElement el(String id) {
            return (HTMLElement) view.document().getElementById(id);
        }

        @Override
        public void close() {
            view.close();
        }
    }

    /** 計画書 §1.8 の再現: 仕事の中で高さを変えて読むと、変更前の値（20 → 70 で 20）だった。今は組んでから答える。 */
    @Test
    void heightChangedInATaskIsReadBackInTheSameTask() {
        try (Page p = new Page(DOC)) {
            double[] got = new double[3];
            p.view.post(() -> {
                Element a = p.el("a");
                a.getStyle().setProperty("height", "70px");
                got[0] = (float) a.getBoundingClientRect().getHeight();
                got[1] = ((HTMLElement) a).getOffsetHeight();
                got[2] = p.el("b").getBoundingClientRect().getY();
            });
            assertEquals(70f, got[0], "変更の直後の境界の矩形");
            assertEquals(70f, got[1], "変更の直後の offsetHeight");
            assertEquals(70f, got[2], "後ろの兄弟も押し下がる");
            p.draw();
            assertEquals(got[0], p.el("a").getBoundingClientRect().getHeight(), "次のフレームの後と同じ");
            assertEquals(got[2], p.el("b").getBoundingClientRect().getY());
        }
    }

    /** 足したばかりの要素は 0 だった。外したばかりの要素は残っていた。今はどちらも次のフレームの後と同じ値。 */
    @Test
    void addedAndRemovedElementsAreAnsweredAtOnce() {
        try (Page p = new Page(DOC)) {
            DOMRect[] got = new DOMRect[3];
            p.view.post(() -> {
                Element a = p.el("a");
                a.remove();
                got[1] = a.getBoundingClientRect();
                got[2] = p.el("b").getBoundingClientRect();
                Element n = p.view.document().createElement("div");
                n.setAttribute("id", "n");
                n.setAttribute("style", "height: 12px; width: 34px");
                p.el("p").appendChild(n);
                got[0] = n.getBoundingClientRect();
            });
            assertEquals(34f, got[0].getWidth(), "足したばかりの要素の幅");
            assertEquals(12f, got[0].getHeight(), "足したばかりの要素の高さ");
            assertEquals(40f, got[0].getY(), "#a を外した後の #b（30）と #p の中の #c（10）の下");
            assertEquals(new DOMRect(), got[1], "外したばかりの要素は並んでいない");
            assertEquals(0f, got[2].getY(), "#a を外すと #b が上へ詰まる");
            p.draw();
            assertEquals(got[0], p.el("n").getBoundingClientRect(), "次のフレームの後と同じ");
            assertEquals(got[2], p.el("b").getBoundingClientRect());
        }
    }

    /** offsetParent・offset* は位置指定の変化の直後から新しい包含ブロックで答える。変形は境界の矩形に入る。 */
    @Test
    void offsetParentAndTransformFollowTheChangeAtOnce() {
        try (Page p = new Page(DOC)) {
            Object[] got = new Object[4];
            p.view.post(() -> {
                Element c = p.el("c");
                assertNull(((HTMLElement) c).getOffsetParent(), "位置指定の祖先が無い（body は offsetParent を返さない規則の外: 根まで無い）");
                p.el("p").getStyle().setProperty("position", "relative");
                got[0] = ((HTMLElement) c).getOffsetParent();
                got[1] = ((HTMLElement) c).getOffsetLeft();
                c.getStyle().setProperty("transform", "translateX(30px)");
                got[2] = c.getBoundingClientRect();
                got[3] = ((HTMLElement) c).getOffsetLeft();
            });
            assertSame(p.el("p"), got[0], "position: relative を付けた直後の offsetParent");
            assertEquals(15, got[1], "包含ブロックの padding の縁から");
            assertEquals(45f, ((DOMRect) got[2]).getX(), "変形を足した直後の境界の矩形");
            assertEquals(15, got[3], "offset* は変形を含めない");
            p.draw();
            assertSame(got[0], ((HTMLElement) p.el("c")).getOffsetParent());
            assertEquals(got[2], p.el("c").getBoundingClientRect(), "次のフレームの後と同じ");
        }
    }

    /** スクロールの口の直後の位置（中身の節の移動は次のフレーム）と、段組の列に分かれた要素。 */
    @Test
    void scrollAndColumnsMatchTheNextFrame() {
        try (Page p = new Page(DOC)) {
            Object[] got = new Object[5];
            p.view.post(() -> {
                Element s = p.el("s");
                double before = p.el("s2").getBoundingClientRect().getY();
                s.setScrollTop(60);
                got[0] = s.getScrollTop();
                got[1] = p.el("s2").getBoundingClientRect().getY() - before;
                p.el("s").appendChild(p.view.document().createElement("div")); // 中身を足すと scrollHeight が伸びる
                got[2] = s.getScrollHeight();
                p.el("k1").getStyle().setProperty("height", "45px");
                got[3] = p.el("cols").getBoundingClientRect();
                got[4] = p.el("k5").getBoundingClientRect();
            });
            assertEquals(60.0, got[0]);
            assertEquals(-60.0, (double) got[1], 0.001, "スクロールの直後に中身が上へ動く");
            assertEquals(250, got[2], "足した中身を含む scrollHeight");
            p.draw();
            assertEquals(60.0, p.el("s").getScrollTop());
            assertEquals(got[2], p.el("s").getScrollHeight());
            assertEquals(got[3], p.el("cols").getBoundingClientRect(), "段組の容器");
            assertEquals(got[4], p.el("k5").getBoundingClientRect(), "最後の列の要素");
        }
    }

    /** 続けて読む問いは組まない（再スタイル・整形・シーンの組み直しが 0）。読むだけの問いは台帳を進めない。 */
    @Test
    void readsWithoutChangesDoNoWork() {
        try (Page p = new Page(DOC)) {
            EngineView ui = p.view.ui();
            p.el("a").getStyle().setProperty("height", "33px");
            assertEquals(33f, p.el("a").getBoundingClientRect().getHeight());
            DisplayScene scene = ui.scene();
            long restyled = ui.restyledNodes(), laidOut = ui.laidOutBoxes();
            for (int i = 0; i < 20; i++) {
                p.el("b").getBoundingClientRect();
                ((HTMLElement) p.el("c")).getOffsetTop();
                p.el("s").getScrollHeight();
            }
            assertSame(scene, ui.scene(), "シーンを組み直さない");
            assertEquals(restyled, ui.restyledNodes(), "解き直さない");
            assertEquals(laidOut, ui.laidOutBoxes(), "整形し直さない");
            p.el("s").setScrollTop(20); // スクロール量だけの変化も組まない（位置は今のスクロール量の木で読む）
            assertEquals(30f, p.el("s1").getBoundingClientRect().getY() - p.el("s").getBoundingClientRect().getY(), 0.001f);
            assertSame(scene, ui.scene(), "スクロールの口の後の問いでもシーンは同じ");
        }
    }

    /**
     * 問いの前に組んでも、観測者への知らせ・確定はフレームに残す: ResizeObserver は仕事の中で呼ばれず、次のフレームで 1 度だけ呼ばれる。ホストは
     * 組んだ結果を出すフレームを求める（{@link StandaloneHost#needsFrame}）。
     */
    @Test
    void observersAndCommitStayInTheFrame() {
        try (Page p = new Page(DOC)) {
            List<ResizeObserverEntry> seen = new ArrayList<>();
            ResizeObserver ro = p.view.document().getDefaultView().newResizeObserver((entries, o) -> seen.addAll(entries));
            ro.observe(p.el("a"));
            p.draw();
            seen.clear();
            var committed = p.view.committedFrame();
            p.view.post(() -> {
                p.el("a").getStyle().setProperty("height", "55px");
                assertEquals(55f, p.el("a").getBoundingClientRect().getHeight());
            });
            assertTrue(seen.isEmpty(), "問いの前の組み立ては観測者へ知らせない");
            assertSame(committed, p.view.committedFrame(), "問いは確定しない");
            assertTrue(p.view.needsFrame(), "組んだ結果を出すフレームが要る");
            p.draw();
            assertEquals(1, seen.size(), "次のフレームで 1 度だけ知らせる");
            assertEquals(55f, seen.get(0).getContentRect().getHeight());
            assertFalse(p.view.committedFrame() == committed, "次のフレームが確定する");
            assertEquals(55f, p.el("a").getBoundingClientRect().getHeight());
            p.draw();
            assertEquals(1, seen.size(), "2 度知らせない");
            ro.disconnect();
        }
    }

    /** 遷移する寸法: 問いの前の組み立てが始めた遷移は次のフレームの時刻に 1 度だけ始まり、問いの値は次のフレームの後の値と同じ。 */
    @Test
    void transitionStartedByAQueryStartsOnceAtTheNextFrame() {
        String html = "<html><head><style>body{margin:0} #t{width:100px;height:10px;transition:width 1000ms linear}</style></head>"
                + "<body><div id='t'></div></body></html>";
        try (Page p = new Page(html)) {
            int[] got = new int[1];
            p.view.post(() -> {
                p.el("t").getStyle().setProperty("width", "200px");
                got[0] = ((HTMLElement) p.el("t")).getOffsetWidth();
            });
            p.draw();
            assertEquals(got[0], ((HTMLElement) p.el("t")).getOffsetWidth(), "問いの値は次のフレームの後と同じ（遷移の始め）");
            assertEquals(100, got[0], "遷移は前の値から始まる");
            p.t += 484; // 次のフレームは始めてから 500 ms
            p.draw();
            assertEquals(150f, ((HTMLElement) p.el("t")).getOffsetWidth(), 2f, "次のフレームの時刻に 1 度だけ始めた遷移の途中");
        }
    }

    /** ほかのスレッドからの問いは、論理のスレッドの変更を組まずに確定したフレームから答える（論理のスレッドの状態に触らない）。 */
    @Test
    void otherThreadsAreAnsweredFromTheCommittedFrame() throws InterruptedException {
        try (Page p = new Page(new StandaloneHost(DOC, W, H, FontResolver.FALLBACK, LogicLoop.worker("m8-21-logic")))) {
            await(p.view);
            float[] inTask = new float[1];
            p.view.post(() -> {
                p.el("a").getStyle().setProperty("height", "70px");
                inTask[0] = (float) p.el("a").getBoundingClientRect().getHeight();
            });
            await(p.view);
            assertEquals(70f, inTask[0], "論理のスレッドの上の問いは組んでから答える");
            assertEquals(20f, p.el("a").getBoundingClientRect().getHeight(), "ほかのスレッドは確定したフレーム（変更の前）");
            p.draw();
            await(p.view);
            assertEquals(70f, p.el("a").getBoundingClientRect().getHeight(), "確定した後は新しい値");
        }
    }

    /** 論理のスレッドに入れた仕事が全部済むまで待つ。 */
    private static void await(StandaloneHost host) throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        host.post(done::countDown);
        assertTrue(done.await(30, TimeUnit.SECONDS), "論理のスレッドが止まった");
    }

    /**
     * 読みと書きを交互に並べる: 書くたびに読んだ値（境界の矩形・offset*・offsetParent）は、同じ DOM を最初から組んだ独立の面（{@link FrameOracle}）
     * の値と同じ。最後のフレームの後の箱の木も最初から組んだ面と同じ。
     */
    @Test
    void interleavedReadsAndWritesMatchAFreshBuild() {
        StringBuilder html = new StringBuilder("<html><head><style>body{margin:0} .r{height:14px} .big{height:31px} .hide{display:none}"
                + " .pos{position:relative;left:3px} .mv{transform:translate(7px,5px)} .wide{width:120px}</style></head><body>");
        int n = 12;
        for (int i = 0; i < n; i++) html.append("<div class='r' id='e").append(i).append("'><span id='s").append(i).append("'>x</span></div>");
        html.append("</body></html>");
        String[] classes = {"big", "hide", "pos", "mv", "wide"};
        Random rnd = new Random(821);
        try (Page p = new Page(html.toString())) {
            int added = 0;
            for (int step = 0; step < 40; step++) {
                switch (rnd.nextInt(4)) {
                    case 0, 1 -> {
                        Element e = p.el("e" + rnd.nextInt(n));
                        if (e != null) e.setAttribute("class", "r " + classes[rnd.nextInt(classes.length)]);
                    }
                    case 2 -> {
                        Element e = p.el("e" + rnd.nextInt(n));
                        if (e != null) {
                            Element add = p.view.document().createElement("div");
                            add.setAttribute("id", "x" + added++);
                            add.setAttribute("style", "height:" + (5 + rnd.nextInt(20)) + "px");
                            e.appendChild(add);
                        }
                    }
                    default -> {
                        Element e = p.el("e" + rnd.nextInt(n));
                        if (e != null) e.setAttribute("class", "r");
                    }
                }
                String id = rnd.nextBoolean() ? "e" + rnd.nextInt(n) : "s" + rnd.nextInt(n);
                Element live = p.el(id);
                String now = describe(live);
                try (StandaloneHost fresh = FrameOracle.freshCopy(p.view)) {
                    fresh.frame(p.t, new MutationScenario.NoDraw(), true);
                    assertEquals(describe(fresh.document().getElementById(id)), now, "手 " + step + " #" + id + " の直後の値");
                }
                if (rnd.nextInt(5) == 0) p.draw();
            }
            p.draw();
            assertNull(FrameOracle.firstDifference(p.view), "最後のフレームの後の箱の木");
        }
    }

    private static String describe(Element e) {
        if (e == null) return "null";
        Element op = ((HTMLElement) e).getOffsetParent();
        return e.getBoundingClientRect() + " off=" + ((HTMLElement) e).getOffsetLeft() + "," + ((HTMLElement) e).getOffsetTop() + "," + ((HTMLElement) e).getOffsetWidth() + "x" + ((HTMLElement) e).getOffsetHeight()
                + " parent=" + (op != null ? op.getId() : "-");
    }

    /**
     * 1 件の問いの費用が行の総数に比例しない（計画書 §1.8: 16,000 行の表で {@code setScrollTop} 1 回と 1 フレームが 6.7 MB。全層の索引を
     * シーンの更新・スクロールのたびに作り直した）。1,000 行と 16,000 行の表で、スクロールの口・境界の矩形・offset* とフレームの 1 回の確保を比べる。
     */
    @Test
    void oneQueryDoesNotScaleWithTheRowCount() {
        long small = allocationPerRound(1_000), large = allocationPerRound(16_000);
        assertTrue(large < small * 2 + 16_384, "16,000 行 " + large + " B / 回、1,000 行 " + small + " B / 回");
    }

    private static long allocationPerRound(int rows) {
        StringBuilder html = new StringBuilder("<html><head><style>body{margin:0} #box{height:280px;overflow-y:auto} td{height:18px;padding:0}</style></head>"
                + "<body><div id='box'><table id='t' cellspacing='0'>");
        for (int i = 0; i < rows; i++) html.append("<tr><td id='r").append(i).append("'>row ").append(i).append("</td></tr>");
        html.append("</table></div></body></html>");
        var mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long tid = Thread.currentThread().getId();
        try (Page p = new Page(html.toString())) {
            Element box = p.el("box"), target = p.el("r20");
            int rounds = 40;
            long start = 0;
            double y0 = target.getBoundingClientRect().getY();
            for (int i = 0; i < rounds * 2; i++) {
                if (i == rounds) start = mx.getThreadAllocatedBytes(tid);
                box.setScrollTop(i % 2 == 0 ? 120 : 140);
                DOMRect r = target.getBoundingClientRect();
                assertNotNull(r);
                assertEquals(y0 - (i % 2 == 0 ? 120 : 140), r.getY(), 0.01f, rows + " 行の #r20 の位置（スクロールの口の直後）");
                ((HTMLElement) target).getOffsetTop();
                p.draw();
            }
            return (mx.getThreadAllocatedBytes(tid) - start) / rounds;
        }
    }

    /**
     * 選んだ範囲の文字列（コピーと変換の始まり）は、画面の外の段落の層を組まない（BX-355。以前は {@code display} を読むだけで寸法を求め、2,000 段落で
     * 0.45〜0.9 秒掛かった）。初めて読むときの確保を、段落 1 つあたりで見る。寸法と補間の途中の値は、読めば今までどおり答える。
     */
    @Test
    void theSelectedTextDoesNotBuildOffscreenLayers() {
        int rows = 2_000;
        StringBuilder html = new StringBuilder("<html><head><style>p{margin:4px 0;padding:0 3px}</style></head><body><div id='box'>"), want = new StringBuilder();
        for (int i = 0; i < rows; i++) {
            html.append("<p id='p").append(i).append("'>row <b>").append(i).append("</b> text</p>");
            want.append(i == 0 ? "" : "\n\n").append("row ").append(i).append(" text");
        }
        var mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long tid = Thread.currentThread().getId();
        try (Page p = new Page(html.append("</div></body></html>").toString())) {
            var doc = p.el("box").getOwnerDocument();
            doc.getSelection().selectAllChildren(p.el("box"));
            p.draw();
            long start = mx.getThreadAllocatedBytes(tid);
            assertEquals(want.toString(), doc.getSelection().toString());
            long perRow = (mx.getThreadAllocatedBytes(tid) - start) / rows;
            assertTrue(perRow < 4_096, "段落 1 つの確保 " + perRow + " B");
            var far = doc.getDefaultView().getComputedStyle(p.el("p1900"));
            assertEquals("3px", far.getPropertyValue("padding-left"));
            p.el("box").setAttribute("style", "width:200px");
            assertEquals("194px", far.getPropertyValue("width"), "変更の直後の使用値");
        }
    }
}
