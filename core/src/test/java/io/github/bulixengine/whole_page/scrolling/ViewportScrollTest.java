package io.github.bulixengine.whole_page.scrolling;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.platform.window.KeyCodes;

import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import io.github.bulixengine.test_support.renderer_checks.ViewportScrollScenes;
import io.github.bulixengine.web.HTMLElement;

import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import io.github.bulixengine.test_support.renderer_checks.ViewportScrollScenes;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollLayering;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-356: 窓より長い文書の全体（ビューポート）のスクロール。ルート（無ければ body）の {@code overflow} をビューポートへ伝え（CSS Overflow 3 §3.3）、
 * 文書の根の箱がビューポートの大きさのスクロールコンテナになる。ホイール・キー・アンカー・{@code scrollTo} で動き、{@code position: fixed} は留まり、
 * {@code sticky} はビューポートに貼り付く。CSSOM View のビューポートの口（{@code scrollingElement}・{@code scrollX}/{@code scrollY}・
 * {@code scroll} イベント）を確かめる。以前は {@code overflow: auto | scroll} の箱だけが動き、見本は窓を覆う箱を置いて避けていた。
 */
class ViewportScrollTest {
    private static final int W = 240, H = 200;
    /** 100px の帯を 20 本（色は帯の番号で決まる）。文書の高さは 2,000px。 */
    private static final String BANDS;
    private static final int[] COLORS = {0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFFFFFF00, 0xFF00FFFF, 0xFFFF00FF, 0xFF800000, 0xFF008000,
            0xFF000080, 0xFF808000};

    static {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 20; i++) b.append("<div id=b").append(i).append(" style='height:100px;background:#")
                .append(String.format("%06x", COLORS[i % COLORS.length] & 0xFFFFFF)).append("'></div>");
        BANDS = b.toString();
    }

    /** 1 枚描いたビュー。 */
    private static final class Page implements AutoCloseable {
        final StandaloneHost view;
        final SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f);
        long t = 10_000L;

        Page(String html) {
            view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
            draw();
        }

        void draw() {
            view.frame(t += 16, cpu, true);
        }

        /** 減速して動くスクロールが止まるまで描く。 */
        void settle() {
            for (int i = 0; i < 200 && !view.ui().smoothScrolls().isEmpty(); i++) draw();
            draw();
        }

        int pixel(int x, int y) {
            return cpu.pixmap().pixels()[y * W + x];
        }

        Document doc() {
            return view.document();
        }

        Element el(String id) {
            return view.document().getElementById(id);
        }

        float scrollY() {
            return (float) doc().getDefaultView().getScrollY();
        }

        @Override
        public void close() {
            cpu.close();
            view.close();
        }
    }

    private static int band(float y) {
        return COLORS[((int) y / 100) % COLORS.length];
    }

    /** 宣言の無い長い文書がホイールで動き、画素も動く（ビューポートの visible は auto）。 */
    @Test
    void aLongDocumentScrollsWithTheWheel() {
        try (Page p = new Page("<style>html,body{margin:0}</style>" + BANDS)) {
            assertEquals(band(10), p.pixel(10, 10));
            assertTrue(p.view.input().scrolling().wheel(100, 100, 0, -5), "ビューポートが的になる");
            p.draw();
            assertEquals(150f, p.scrollY(), 0.01f);
            assertEquals(band(160), p.pixel(10, 10), "中身が上へ動いた");
            p.view.mouseMove(100, 100);
            assertTrue(p.view.scroll(0, -2), "窓のホイール（減速）");
            p.settle();
            assertEquals(230f, p.scrollY(), 0.01f);
            assertEquals(band(240), p.pixel(10, 10));
            p.doc().getDefaultView().scrollTo(0, 99_999);
            p.draw();
            assertEquals(1800f, p.scrollY(), 0.01f, "範囲は文書の高さ − ビューポートの高さ");
            assertEquals(band(1990), p.pixel(10, 190));
        }
    }

    /** ルート要素の overflow も body の overflow もビューポートへ伝わり、伝えた要素はスクロールしない（hidden はホイールでは動かない）。 */
    @Test
    void rootAndBodyOverflowPropagateToTheViewport() {
        try (Page p = new Page("<style>html,body{margin:0} html{overflow:auto}</style>" + BANDS)) {
            assertTrue(p.view.input().scrolling().wheel(100, 100, 0, -2));
            assertEquals(60f, p.scrollY(), 0.01f, "html{overflow:auto} はビューポートを動かす");
            assertEquals(0f, p.view.ui().scrollState().getScrollY((HtmlNode) p.doc().getDocumentElement()), 0.01f, "html 自身は動かない");
        }
        try (Page p = new Page("<style>html,body{margin:0} body{overflow:hidden}</style>" + BANDS)) {
            assertFalse(p.view.input().scrolling().wheel(100, 100, 0, -2), "body の hidden はビューポートへ伝わる");
            assertEquals(0f, p.scrollY(), 0.01f);
            p.doc().getDefaultView().scrollTo(0, 300);
            p.draw();
            assertEquals(300f, p.scrollY(), 0.01f, "hidden でもスクリプトからは動く");
            assertEquals(band(310), p.pixel(10, 10));
        }
        // ルート要素が visible でないときは body は伝えず、自分のスクロールコンテナのまま
        try (Page p = new Page("<style>html,body{margin:0;height:100%} html{overflow:hidden} body{overflow:auto}</style>" + BANDS)) {
            assertTrue(p.view.input().scrolling().wheel(100, 100, 0, -2));
            assertEquals(0f, p.scrollY(), 0.01f, "ビューポート（html の hidden）は動かない");
            assertEquals(60f, p.doc().getBody().getScrollTop(), 0.01f, "body が動く");
        }
    }

    /** {@code position: fixed} はビューポートに留まり、{@code sticky} はビューポートに貼り付き、絶対配置は中身と一緒に動く。 */
    @Test
    void fixedStaysStickySticksAndAbsoluteScrolls() {
        String html = "<style>html,body{margin:0}</style>"
                + "<div id=fixed style='position:fixed;left:0;top:0;width:240px;height:20px;background:#000'></div>"
                + "<div id=abs style='position:absolute;left:100px;top:500px;width:40px;height:40px;background:#fff'></div>"
                + "<div style='height:300px;background:#f00'></div>"
                + "<div id=sticky style='position:sticky;top:30px;height:20px;background:#00f'></div>"
                + "<div style='height:1700px;background:#0f0'></div>";
        try (Page p = new Page(html)) {
            p.doc().getDefaultView().scrollTo(0, 470);
            p.draw();
            assertEquals(0xFF000000, p.pixel(5, 5), "fixed は上に留まる");
            assertEquals(0xFF0000FF, p.pixel(5, 35), "sticky はビューポートの上から 30px に貼り付く");
            assertEquals(0xFFFFFFFF, p.pixel(110, 60), "絶対配置は 500 − 470 = 30px へ動く（30〜50px は後に描く sticky の下）");
            assertEquals(0xFF00FF00, p.pixel(110, 80), "絶対配置の下は中身");
            assertEquals(0f, p.el("fixed").getBoundingClientRect().getY(), 0.01f);
            assertEquals(30f, p.el("abs").getBoundingClientRect().getY(), 0.01f);
            assertEquals(30f, p.el("sticky").getBoundingClientRect().getY(), 0.01f);
            assertTrue(p.view.input().scrolling().wheel(100, 5, 0, 1), "fixed の上のホイールもビューポートを動かす");
            assertEquals(440f, p.scrollY(), 0.01f);
            assertEquals("fixed", p.view.ui().hitTest(100.5, 5.5).baseId(), "当たり判定も fixed は留まる");
        }
    }

    /** スクロールのキーは、フォーカスが無ければビューポートを動かす（PageDown・End・Home・Space・矢印）。 */
    @Test
    void keysScrollTheViewport() {
        try (Page p = new Page("<style>html,body{margin:0}</style>" + BANDS)) {
            p.view.keyDown(KeyCodes.PAGE_DOWN, 0);
            p.settle();
            assertEquals(175f, p.scrollY(), 0.01f, "ページ送りはビューポートの 87.5%");
            p.view.keyDown(KeyCodes.DOWN, 0);
            p.settle();
            assertEquals(215f, p.scrollY(), 0.01f, "矢印は 40px");
            p.view.keyDown(KeyCodes.END, 0);
            p.settle();
            assertEquals(1800f, p.scrollY(), 0.01f);
            p.view.keyDown(KeyCodes.SPACE, KeyCodes.MOD_SHIFT);
            p.settle();
            assertEquals(1625f, p.scrollY(), 0.01f, "Shift+Space は上へ 1 ページ");
            p.view.keyDown(KeyCodes.HOME, 0);
            p.settle();
            assertEquals(0f, p.scrollY(), 0.01f);
            assertEquals(band(10), p.pixel(10, 10));
        }
    }

    /** 内側のスクロールの箱の中にフォーカスがあれば、キーはその箱を先に動かす。 */
    @Test
    void keysScrollTheNearestScrollerFirst() {
        String html = "<style>html,body{margin:0}</style><div id=box style='height:100px;overflow:auto'>"
                + "<button id=btn>b</button><div style='height:600px'></div></div>" + BANDS;
        try (Page p = new Page(html)) {
            ((io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement) p.el("btn")).focus();
            p.view.keyDown(KeyCodes.PAGE_DOWN, 0);
            p.settle();
            assertTrue(p.el("box").getScrollTop() > 0f, "内側の箱が動く");
            assertEquals(0f, p.scrollY(), 0.01f);
        }
    }

    /** アンカーへの移動と {@code scrollIntoView} はビューポートを動かす。 */
    @Test
    void anchorsAndScrollIntoViewMoveTheViewport() {
        try (Page p = new Page("<style>html,body{margin:0}</style>" + BANDS)) {
            assertTrue(p.view.router().scrollToAnchor("b7"));
            p.settle();
            assertEquals(700f, p.scrollY(), 0.01f);
            assertEquals(0f, p.el("b7").getBoundingClientRect().getY(), 0.01f);
            p.el("b3").scrollIntoView();
            p.draw();
            assertEquals(300f, p.scrollY(), 0.01f);
        }
    }

    /** CSSOM View のビューポートの口: {@code scrollingElement}・ルート要素の scroll/client・{@code scrollX}/{@code scrollY}・{@code offsetTop}。 */
    @Test
    void cssomViewportApis() {
        try (Page p = new Page("<style>html,body{margin:0}</style>" + BANDS)) {
            Element root = p.doc().getDocumentElement();
            assertSame(root, p.doc().getScrollingElement());
            assertEquals(2000, root.getScrollHeight());
            assertEquals(H, root.getClientHeight(), "ルート要素の clientHeight はビューポート");
            assertEquals(W, root.getClientWidth());
            assertEquals(2000, ((HTMLElement) root).getOffsetHeight(), "offsetHeight はルート要素の箱");
            root.setScrollTop(250);
            p.draw();
            assertEquals(250f, p.scrollY(), 0.01f);
            assertEquals(250f, root.getScrollTop(), 0.01f);
            assertEquals(0f, p.doc().getBody().getScrollTop(), 0.01f, "body はスクロールコンテナでない");
            p.doc().getDefaultView().scrollBy(0, 50);
            p.draw();
            assertEquals(300f, p.scrollY(), 0.01f);
            assertEquals(0f, p.doc().getDefaultView().getScrollX(), 0.01f);
            DOMRect r = p.el("b5").getBoundingClientRect();
            assertEquals(200f, r.getY(), 0.01f, "境界の矩形はビューポートから");
            assertEquals(500, ((HTMLElement) p.el("b5")).getOffsetTop(), "offsetTop は文書から（スクロールに依らない）");
        }
    }

    /** ビューポートが動いたフレームに、文書へ {@code scroll} が 1 回届く（泡立つ）。内側の箱の {@code scroll} は泡立たない。 */
    @Test
    void scrollEventsReachTheDocumentAndElements() {
        String html = "<style>html,body{margin:0}</style><div id=box style='height:100px;overflow:auto'><div style='height:600px'></div></div>" + BANDS;
        try (Page p = new Page(html)) {
            List<String> seen = new ArrayList<>();
            p.doc().addEventListener("scroll", e -> seen.add("doc:" + (e.getTarget() == p.doc() ? "self" : "other")));
            p.el("box").addEventListener("scroll", e -> seen.add("box"));
            p.doc().getDefaultView().scrollTo(0, 120);
            p.draw();
            assertEquals(List.of("doc:self"), seen);
            seen.clear();
            p.el("box").setScrollTop(50);
            p.draw();
            assertEquals(List.of("box"), seen, "要素の scroll は文書へ泡立たない");
            seen.clear();
            p.draw();
            assertEquals(List.of(), seen, "動かないフレームには送らない");
        }
    }

    /**
     * スクロールした後に文書を変えても、最初から作った面と箱が同じ（ビューポートの箱の大きさ・範囲を含む）。オラクルの面はスクロール量を持たない
     * ので、変えた後に戻してから比べる（スクロールは箱の幾何に効かない）。
     */
    @Test
    void scrolledFramesMatchAFreshlyBuiltView() {
        try (Page p = new Page("<style>html,body{margin:0}</style>" + BANDS)) {
            p.doc().getDefaultView().scrollTo(0, 640);
            p.draw();
            p.el("b9").setAttribute("style", "height:300px;background:#123456");
            p.draw();
            assertEquals(640f, p.scrollY(), 0.01f, "中身が伸びてもスクロール量は保つ");
            p.doc().getDefaultView().scrollTo(0, 750);
            p.draw();
            assertEquals(2200, p.doc().getDocumentElement().getScrollHeight());
            assertEquals(0xFF123456, p.pixel(10, 150), "伸びた帯（900〜1,200px）がスクロールした位置（150px〜）に描かれる");
            p.doc().getDefaultView().scrollTo(0, 0);
            p.draw();
            assertNull(FrameOracle.firstDifference(p.view), "増分と最初から作った面");
        }
    }

    /** ホストがビューポートのスクロールバーを消せる（描かない・当てない）。消してもホイールとスクロールの API では動く。 */
    @Test
    void hostCanHideTheViewportScrollbars() {
        try (Page p = new Page("<style>html,body{margin:0}</style>" + BANDS)) {
            int edge = p.pixel(W - 3, 20);
            assertTrue(edge != band(20), "前提: 右の縁にスクロールバーを描く");
            p.view.ui().setViewportScrollbars(false);
            p.draw();
            assertEquals(band(20), p.pixel(W - 3, 20), "消したスクロールバーは描かない");
            assertTrue(p.view.input().scrolling().wheel(100, 100, 0, -2), "ホイールは効く");
            p.draw();
            assertEquals(60f, p.scrollY(), 0.01f);
            assertEquals(band(80), p.pixel(W - 3, 20), "スクロールしても描かない");
            p.view.ui().setViewportScrollbars(true);
            p.draw();
            assertTrue(p.pixel(W - 3, 20) != band(80), "戻せば描く");
        }
    }

    /**
     * 文書全体のスクロールの場面（{@link ViewportScrollScenes}）で、差分で描いた画素が毎フレーム全面で描いた画素と同じ（層を保たない・保つ描画器）。
     * sticky の見出しのある文書は中身を層にできず、スクロールは見える帯の全面を描き直す。層にできる文書（BX-356 ④）は、層を保つ描画器では
     * スクロールしても全面にしない（中身の層をずらし、根の段は留まる帯・スクロールバー・キャンバスだけ）。
     */
    @Test
    void partialRepaintMatchesAFullRepaintWhileTheViewportScrolls() {
        for (boolean retain : new boolean[]{false, true}) {
            List<String> full = PartialRepaintCheck.script(ViewportScrollScenes.html(), ViewportScrollScenes.W, ViewportScrollScenes.H, 1f,
                    ViewportScrollScenes.steps(), (w, h, dpr) -> new SoftwareRenderBackend(w, h, dpr).retainLayers(retain));
            assertTrue(full.contains("document-scroll-or-anchor"), "sticky のある文書のスクロールは全面: " + full);
            List<String> held = PartialRepaintCheck.script(ViewportScrollScenes.retainedHtml(), ViewportScrollScenes.W, ViewportScrollScenes.H, 1f,
                    ViewportScrollScenes.steps(), (w, h, dpr) -> new SoftwareRenderBackend(w, h, dpr).retainLayers(retain));
            assertEquals(List.of(), held, "中身を層にできる文書のスクロールは全面にしない（retain=" + retain + "）");
        }
    }

    /**
     * ビューポートの中身を 1 層にできるか（BX-356 ④。{@link ScrollLayering#eligible}）: 留まる fixed の層が全て、描く順で中身の後に続けて描かれる
     * ときだけ。中身の z-index が上・z-index の無い fixed より後の位置指定の箱・sticky・重ねの文脈の中の fixed・根の後の段のスクロールバーは不可。
     */
    @Test
    void theViewportContentIsOneLayerOnlyWhenPinnedLayersPaintAfterIt() {
        String bar = "<div style='position:fixed;left:0;bottom:0;width:100%;height:16px;background:#222;z-index:5'></div>";
        String rel = "<div style='position:relative;height:30px;background:#0a0'>rel</div>";
        assertTrue(viewportLayer(BANDS), "fixed の無い文書");
        assertTrue(viewportLayer(rel + BANDS + bar), "z-index の大きい fixed の帯");
        assertTrue(viewportLayer(rel + BANDS + bar.replace("z-index:5", "z-index:auto")), "z-index の無い fixed が位置指定の箱の後");
        assertFalse(viewportLayer(bar.replace("z-index:5", "z-index:auto") + rel + BANDS), "z-index の無い fixed の後に位置指定の箱");
        assertFalse(viewportLayer(rel.replace("relative;", "relative;z-index:9;") + BANDS + bar), "中身の z-index が fixed より上");
        assertTrue(viewportLayer(rel.replace("relative;", "relative;z-index:2;") + BANDS + bar), "中身の z-index が fixed より下");
        assertFalse(viewportLayer("<div style='position:sticky;top:0;height:20px'>s</div>" + BANDS), "sticky");
        assertFalse(viewportLayer("<div style='position:relative;z-index:1'>" + bar + "</div>" + BANDS), "重ねの文脈の中の fixed");
        assertTrue(viewportLayer("<div style='transform:translateX(1px)'>" + bar + "</div>" + BANDS), "変形した箱が包含ブロックの fixed は中身");
        String inner = "<div style='height:60px;overflow:auto'>" + BANDS + "</div>";
        assertTrue(viewportLayer(inner + BANDS), "内側のスクロールの箱（fixed が無い）");
        assertFalse(viewportLayer(inner + BANDS + bar), "根の後の段に描くスクロールバーと fixed");
        assertTrue(viewportLayer(inner.replace("overflow:auto", "overflow:auto;position:relative;z-index:0") + BANDS + bar), "重ねの文脈の内側の箱と fixed");
    }

    private static boolean viewportLayer(String body) {
        try (Page p = new Page("<style>html,body{margin:0}</style>" + body)) {
            return ScrollLayering.eligible(p.view.ui().scene().root);
        }
    }

    /**
     * スクロールした後に留まる fixed の帯の中だけが変わったフレーム（BX-356 ④）: 中身をスクロール 0 で組む根の走査は、帯とその子孫をスクロールを
     * 引かない描く範囲で見る（中身の子と同じくスクロール量だけずらした範囲を帯の子へ渡すと、描き直す範囲に掛かった帯の字を飛ばして古い色が残る）。
     * 層を保たない描画器でも保つ描画器でも、毎フレーム全面で描いた絵と同じ。
     */
    /**
     * 文書の最後の fixed の帯（根の子に置かれる）は、遠くまでスクロールしても描かれ、押せる（BX-356 ④ で見つけた: 走査・描き直す範囲・当たり判定が
     * 根の子をスクロール量を引いた位置でカリングし、窓の高さより下へスクロールすると帯が消えて押せなかった。一から描いた面でも消えるので、差分と
     * 全面の比較では見えない）。
     */
    @Test
    void aFixedBarLastInTheDocumentStaysVisibleAndClickableWhenScrolledFar() {
        // z-index の無い帯は位置指定の段で当たり判定する（z-index のある帯は z-index の段で、カリングしない並びから引く）
        String bar = "<div id=bar style='position:fixed;left:0;bottom:0;width:100%;height:16px;background:#222'></div>";
        try (Page p = new Page("<style>html,body{margin:0}</style><div style='height:2000px;background:#08f'>x</div>" + bar)) {
            int[] clicks = {0};
            p.el("bar").addEventListener("click", e -> clicks[0]++);
            p.doc().getDefaultView().scrollTo(0, 900);
            p.draw();
            assertEquals(0xFF222222, p.pixel(W / 2, H - 6), "留まる帯が描かれる");
            p.view.mouseMove(W / 2.0, H - 6);
            p.view.mouseButton(true, 0);
            p.view.mouseButton(false, 0);
            p.draw();
            assertEquals(1, clicks[0], "留まる帯を押せる");
            p.doc().getDefaultView().scrollTo(0, 0); // オラクルの面はスクロール量を持たない
            p.draw();
            assertNull(FrameOracle.firstDifference(p.view), "増分と最初から作った面");
        }
    }

    @Test
    void aFixedBarChangedAfterScrollingIsRepainted() {
        String bar = "<div style='position:fixed;left:0;bottom:0;width:100%;height:16px;background:#222;z-index:5'>"
                + "<span id=label style='color:#fff'>status</span></div>";
        List<java.util.function.Consumer<StandaloneHost>> steps = List.of(
                h -> h.document().getDefaultView().scrollTo(0, 900),
                h -> h.document().getElementById("label").setAttribute("style", "color:#f44"));
        for (boolean retain : new boolean[]{false, true}) {
            // 1 つの長い箱の後の帯は根の子に置かれる（帯の多い BANDS の後では body に基準を付けて置かれる）
            List<String> full = PartialRepaintCheck.script("<style>html,body{margin:0}</style><div style='height:2000px;background:#08f'>x</div>" + bar,
                    W, H, 1f, steps,
                    (w, h, dpr) -> new SoftwareRenderBackend(w, h, dpr).retainLayers(retain));
            assertEquals(List.of(), full, "retain=" + retain + ": 帯の中の変化は範囲で描く");
        }
    }

    /**
     * 文書の途中の fixed の帯（位置の基準だけを付けて body の下に置く。アンカーに合わせない）があっても、内側の箱のスクロールは全面にしない
     * （BX-356 ④ で見つけた: 根の印 anchoredBelow は位置の基準だけの層でも立ち、アンカーの追従ありと見て全てのスクロールを全面にした）。
     */
    @Test
    void aFixedBarInTheMiddleDoesNotMakeScrollingFull() {
        String html = "<style>html,body{margin:0}#box{height:80px;overflow:auto}#box div{height:30px;border-bottom:1px solid #888}</style>"
                + "<div style='position:fixed;left:0;bottom:0;width:100%;height:16px;background:#222'></div>"
                + "<div id=box>" + "<div>row</div>".repeat(20) + "</div>" + "<p>tail</p>".repeat(5);
        List<java.util.function.Consumer<StandaloneHost>> steps = List.of(
                h -> h.document().getElementById("box").setScrollTop(45),
                h -> h.document().getElementById("box").setScrollTop(130));
        for (boolean retain : new boolean[]{false, true}) {
            List<String> full = PartialRepaintCheck.script(html, W, H, 1f, steps,
                    (w, h, dpr) -> new SoftwareRenderBackend(w, h, dpr).retainLayers(retain));
            assertEquals(List.of(), full, "retain=" + retain + ": 内側の箱のスクロールは範囲で描く");
        }
    }

    /** キャンバスの背景（根の要素から伝えた背景）は中身と一緒にスクロールする（画像の位置の基準は根の要素）。 */
    @Test
    void theCanvasBackgroundScrollsWithTheDocument() {
        try (Page p = new Page("<style>html{margin:0;background:#fff linear-gradient(#f00,#f00) no-repeat 0 0/60px 60px}"
                + "body{margin:0;height:2000px}</style>")) {
            assertEquals(0xFFFF0000, p.pixel(10, 10), "前提: 根の要素の左上の赤い正方形");
            p.doc().getDefaultView().scrollTo(0, 100);
            p.draw();
            assertEquals(0xFFFFFFFF, p.pixel(10, 10), "正方形は上へ出た");
            p.doc().getDefaultView().scrollTo(0, 30);
            p.draw();
            assertEquals(0xFFFF0000, p.pixel(10, 10), "30px だけ動いた正方形");
            assertEquals(0xFFFFFFFF, p.pixel(10, 40));
        }
    }


    /** ビューポートのスクロールバーは要素のスクロールバーと同じ部品: つまみを引けば動き、溝を押せばつまみがその点へ来る。 */
    @Test
    void theViewportScrollbarCanBeDragged() {
        try (Page p = new Page("<style>html,body{margin:0}</style>" + BANDS)) {
            p.view.mouseMove(W - 3, 8);
            p.view.mouseButton(true, 0);
            p.view.mouseMove(W - 3, 98);
            p.draw();
            p.view.mouseButton(false, 0);
            p.draw();
            assertTrue(p.scrollY() > 600f, "つまみを引いて下へ: " + p.scrollY());
            assertEquals(band(p.scrollY() + 10), p.pixel(10, 10));
            float y = p.scrollY();
            p.view.mouseMove(W - 3, 5);
            p.view.mouseButton(true, 0);
            p.view.mouseButton(false, 0);
            p.draw();
            assertTrue(p.scrollY() < y, "溝の上を押せば上へ: " + p.scrollY());
        }
    }

}
