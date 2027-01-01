package io.github.bulixengine.core.l2_document.dom.document_context;

import io.github.bulixengine.core.l2_document.dom.tree_observers.LayoutObservers;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.BoxLayoutQuery;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.api.observer.ResizeObserverEntry;
import io.github.bulixengine.api.observer.IntersectionObserverEntry;
import io.github.bulixengine.api.html.HTMLElement;

import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.observer.IntersectionObserver;
import io.github.bulixengine.api.observer.ResizeObserver;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** CSSOM View（getBoundingClientRect・offset* / client* / scroll*・scrollTo・各 Observer・getComputedStyle・matchMedia）。 */
public class CssomViewTest {

    private static final int W = 640;
    private static final int H = 480;

    /** セッションと同じ配線: レイアウト後に読み口を更新し、スクロールは位置の決め直しで反映する。 */
    private static final class Page {
        final Document doc;
        final HtmlDocument live;
        final InteractionState state = new InteractionState();
        final ScrollState scroll = new ScrollState();
        final BoxLayoutQuery query;
        DisplayScene root;

        Page(String html) {
            doc = DocumentLoader.parseDocument(html, "", W, H);
            live = (HtmlDocument) doc.root;
            live.setInteractionState(state);
            query = new BoxLayoutQuery(scroll, this::reposition, () -> root == null ? null
                    : new BoxLayoutQuery.Frame(root, io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees.of(scroll.offsets(), W, H), doc.sheet,
                            io.github.bulixengine.core.l1_base.scene3d.Scene3DSnapshots.EMPTY), null, null, null);
            live.owner(new io.github.bulixengine.core.l2_document.dom.document_context.DocumentOwner() {
                @Override
                public io.github.bulixengine.core.l2_document.dom.document_context.LayoutQuery layoutQuery() {
                    return query;
                }
            });
            layout();
        }

        void layout() {
            root = FrameRender.document(doc, W, H, Map.of(), scroll, FontResolver.FALLBACK, state).scene();
            LayoutObservers.deliver(live);
        }

        void reposition() {
            layout(); // スクロール量は描画用の木の見え方で足す（組み直しても箱の寸法は同じ）
        }

        Element el(String id) {
            return (Element) live.getElementById(id);
        }
    }

    private static final String BOX_HTML = """
            <html><head><style>
              body { margin: 0; }
              #a { width: 100px; height: 50px; padding: 5px; border: 2px solid #000; margin: 10px; }
              #p { position: relative; left: 20px; top: 30px; width: 300px; height: 200px; border: 3px solid #000; }
              #c { position: absolute; left: 7px; top: 9px; width: 10px; height: 10px; }
            </style></head><body>
              <div id="a"></div>
              <div id="p"><div id="c"></div></div>
            </body></html>
            """;

    @Test
    public void boxGeometry() {
        Page page = new Page(BOX_HTML);
        Element a = page.el("a");
        assertEquals(new DOMRect(10, 10, 114, 64), a.getBoundingClientRect());
        assertEquals(List.of(a.getBoundingClientRect()), a.getClientRects());
        assertEquals(114, ((HTMLElement) a).getOffsetWidth());
        assertEquals(64, ((HTMLElement) a).getOffsetHeight());
        assertEquals(110, a.getClientWidth());
        assertEquals(60, a.getClientHeight());
        assertEquals(2, a.getClientLeft());
        assertEquals(2, a.getClientTop());
        assertEquals(110, a.getScrollWidth());
        assertEquals(60, a.getScrollHeight());
    }

    @Test
    public void offsetParentIsNearestPositionedAncestor() {
        Page page = new Page(BOX_HTML);
        Element c = page.el("c");
        Element p = page.el("p");
        assertSame(p, ((HTMLElement) c).getOffsetParent());
        assertEquals(7, ((HTMLElement) c).getOffsetLeft());
        assertEquals(9, ((HTMLElement) c).getOffsetTop());
        assertNull(((HTMLElement) page.el("a")).getOffsetParent());
        assertEquals(10, ((HTMLElement) page.el("a")).getOffsetLeft());
    }

    @Test
    public void unlaidOutElementsReadZero() {
        Page page = new Page("<html><body><div id=\"n\" style=\"display:none\">x</div></body></html>");
        Element n = page.el("n");
        assertEquals(new DOMRect(), n.getBoundingClientRect());
        assertTrue(n.getClientRects().isEmpty());
        assertEquals(0, ((HTMLElement) n).getOffsetWidth());
        assertEquals(0, n.getScrollHeight());
    }

    private static final String SCROLL_HTML = """
            <html><head><style>
              body { margin: 0; }
              #s { width: 200px; height: 100px; overflow: auto; }
              .row { height: 30px; }
            </style></head><body><div id="s">
              <div class="row" id="r0"></div><div class="row" id="r1"></div><div class="row" id="r2"></div>
              <div class="row" id="r3"></div><div class="row" id="r4"></div><div class="row" id="r5"></div>
              <div class="row" id="r6"></div><div class="row" id="r7"></div><div class="row" id="r8"></div>
              <div class="row" id="r9"></div>
            </div></body></html>
            """;

    @Test
    public void scrollingMovesContentAndClamps() {
        Page page = new Page(SCROLL_HTML);
        Element s = page.el("s");
        assertEquals(300, s.getScrollHeight());
        assertEquals(100, s.getClientHeight());
        assertEquals(0f, s.getScrollTop());
        float rowY = (float) page.el("r2").getBoundingClientRect().getY();

        s.setScrollTop(45.5f);
        assertEquals(45.5f, s.getScrollTop(), "小数のスクロール位置を保つ");
        assertEquals(rowY - 45.5f, page.el("r2").getBoundingClientRect().getY(), 0.001f);

        s.setScrollTop(9999);
        assertEquals(200f, s.getScrollTop(), "最大値に丸める");
        s.scrollTo(0, -5);
        assertEquals(0f, s.getScrollTop(), "負は 0");
        s.scrollBy(0, 60);
        assertEquals(60f, s.getScrollTop());
        s.setScrollLeft(50);
        assertEquals(0f, s.getScrollLeft(), "横に溢れない要素は動かない");
    }

    @Test
    public void nonScrollableElementIgnoresScrollTo() {
        Page page = new Page(BOX_HTML);
        Element a = page.el("a");
        a.setScrollTop(10);
        assertEquals(0f, a.getScrollTop());
    }

    @Test
    public void scrollIntoViewBringsRowToTop() {
        Page page = new Page(SCROLL_HTML);
        page.el("r7").scrollIntoView();
        assertEquals(200f, page.el("s").getScrollTop(), "max に丸められる（210 は範囲外）");
        page.el("s").setScrollTop(0);
        page.el("r3").scrollIntoView();
        assertEquals(90f, page.el("s").getScrollTop());
        assertEquals(page.el("s").getBoundingClientRect().getY(), page.el("r3").getBoundingClientRect().getY(), 0.001f);
    }

    @Test
    public void intersectionObserverFollowsScrolling() {
        Page page = new Page(SCROLL_HTML);
        List<IntersectionObserverEntry> seen = new ArrayList<>();
        IntersectionObserver observer = page.live.window().newIntersectionObserver((entries, o) -> seen.addAll(entries));
        observer.observe(page.el("r0"));
        observer.observe(page.el("r9"));
        page.reposition();
        assertEquals(2, seen.size(), "最初の評価で両方が通知される");
        assertTrue(seen.stream().anyMatch(e -> e.getTarget() == page.el("r0") && e.isIntersecting()));
        assertTrue(seen.stream().anyMatch(e -> e.getTarget() == page.el("r9") && !e.isIntersecting()));

        seen.clear();
        page.el("s").setScrollTop(9999);
        assertEquals(2, seen.size(), "r0 は外へ、r9 は中へ");
        assertTrue(seen.stream().anyMatch(e -> e.getTarget() == page.el("r9") && e.isIntersecting() && e.getIntersectionRatio() == 1));
        assertTrue(seen.stream().anyMatch(e -> e.getTarget() == page.el("r0") && !e.isIntersecting()));

        seen.clear();
        page.reposition();
        assertTrue(seen.isEmpty(), "変化が無ければ通知しない");
        observer.disconnect();
        page.el("s").setScrollTop(0);
        assertTrue(seen.isEmpty());
    }

    @Test
    public void resizeObserverReportsContentBox() {
        Page page = new Page(BOX_HTML);
        List<ResizeObserverEntry> seen = new ArrayList<>();
        ResizeObserver observer = page.live.window().newResizeObserver((entries, o) -> seen.addAll(entries));
        observer.observe(page.el("a"));
        page.layout();
        assertEquals(1, seen.size());
        assertEquals(new DOMRect(5, 5, 100, 50), seen.get(0).getContentRect());

        seen.clear();
        page.layout();
        assertTrue(seen.isEmpty(), "大きさが同じなら通知しない");

        page.el("a").setAttribute("style", "width: 140px");
        page.layout();
        assertEquals(1, seen.size());
        assertEquals(140f, seen.get(0).getContentRect().getWidth());
        observer.disconnect();
    }

    @Test
    public void computedStyleIsReadOnlyAndUsesUsedValues() {
        Page page = new Page(BOX_HTML);
        var style = page.live.getDefaultView().getComputedStyle(page.el("a"));
        assertEquals("100px", style.getPropertyValue("width"));
        assertEquals("50px", style.getPropertyValue("height"));
        assertEquals("5px", style.getPropertyValue("padding-top"));
        assertEquals("10px", style.getPropertyValue("margin-left"));
        assertThrows(DOMException.class, () -> style.setProperty("width", "1px"));
        assertEquals("", style.getPropertyValue("no-such-property"));
    }

    /** 対応しないプロパティを宣言しても、算出値には出ない（以前は書いた文字列がそのまま返り、列挙にも出ていた。BX-214C で発見）。 */
    @Test
    public void computedStyleHidesUnsupportedDeclarations() {
        Page page = new Page("<html><body><div id=\"a\" style=\"no-such-property: 1px; --x: 2px; color: red\">x</div></body></html>");
        var style = page.live.getDefaultView().getComputedStyle(page.el("a"));
        assertEquals("", style.getPropertyValue("no-such-property"));
        assertEquals("2px", style.getPropertyValue("--x").strip());
        assertEquals("rgb(255, 0, 0)", style.getPropertyValue("color"));
        for (int i = 0; i < style.getLength(); i++) assertNotEquals("no-such-property", style.item(i));
        assertFalse(style.getCssText().contains("no-such-property"), style.getCssText());
    }

    /**
     * {@code getBoundingClientRect} は自分と祖先の {@code transform} を含めた外接矩形（CSSOM View §6）。{@code offsetWidth} は含めない。
     * 以前は変形を無視し、BX-384C の前後の比較で、遷移で拡大・回転するカードの位置の層が「違いなし」になって見つけた。
     */
    @Test
    public void boundingRectIncludesOwnAndAncestorTransforms() {
        Page page = new Page("<html><body style=\"margin:0\"><div id=\"p\" style=\"position:absolute;left:0;top:0;width:200px;height:200px;"
                + "transform:scale(2);transform-origin:0 0\"><div id=\"a\" style=\"margin-left:10px;width:100px;height:50px;transform:rotate(90deg)\">"
                + "</div></div></body></html>");
        var a = page.el("a");
        // 箱 (10, 0, 100×50) を中心 (60, 25) で 90° 回すと (35, -25, 50×100)。親が原点 (0, 0) で 2 倍にすると (70, -50, 100×200)
        var r = a.getBoundingClientRect();
        assertEquals(70f, r.getX(), 0.01f);
        assertEquals(-50f, r.getY(), 0.01f);
        assertEquals(100f, r.getWidth(), 0.01f);
        assertEquals(200f, r.getHeight(), 0.01f);
        assertEquals(List.of(r), a.getClientRects());
        assertEquals(100, ((HTMLElement) a).getOffsetWidth(), "offsetWidth は変形を含めない");
        var p = page.el("p").getBoundingClientRect();
        assertEquals(400f, p.getWidth(), 0.01f);
    }

    /**
     * 算出スタイルは宣言の有無に依らない（CSSOM §6.7.2）: 列挙は対応する全部のロングハンドを名前の順に並べ、指定の無いものは初期値
     * （色は {@code rgb()} の表記）、{@code transition-*} は一括指定から求める。以前は宣言したプロパティだけを列挙し、指定の無いものと
     * 一括指定から決まるロングハンドに空文字を返した（BX-384C の前後の比較で、遷移の差が {@code transition} の 1 行にしか出ず見つけた）。
     */
    @Test
    public void computedStyleListsEveryLonghandWithItsValue() {
        Page page = new Page("<html><body><div id=\"a\" style=\"transition: transform 300ms ease, opacity 1s linear 50ms\">x</div></body></html>");
        var style = page.live.getDefaultView().getComputedStyle(page.el("a"));
        java.util.List<String> names = new java.util.ArrayList<>();
        for (int i = 0; i < style.getLength(); i++) if (!style.item(i).startsWith("--")) names.add(style.item(i));
        assertEquals(new java.util.TreeSet<>(io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry.allLonghands()), new java.util.TreeSet<>(names));
        assertEquals(new java.util.ArrayList<>(new java.util.TreeSet<>(names)), names, "名前の順");
        assertEquals("transform, opacity", style.getPropertyValue("transition-property"));
        assertEquals("0.3s, 1s", style.getPropertyValue("transition-duration"));
        assertEquals("0s, 0.05s", style.getPropertyValue("transition-delay"));
        assertEquals("ease, linear", style.getPropertyValue("transition-timing-function"));
        assertEquals("none", style.getPropertyValue("transform"));
        assertEquals("rgb(0, 0, 0)", style.getPropertyValue("color"));
        assertEquals("rgba(0, 0, 0, 0)", style.getPropertyValue("background-color"));
        assertEquals("rgb(0, 0, 0)", style.getPropertyValue("border-top-color"), "currentcolor は color の値");
    }

    @Test
    public void viewportAndMediaQueries() {
        Page page = new Page(BOX_HTML);
        assertEquals(W, page.live.getDefaultView().getInnerWidth());
        assertEquals(H, page.live.getDefaultView().getInnerHeight());
        assertTrue(page.live.getDefaultView().matchMedia("(min-width: 500px)").isMatches());
        assertFalse(page.live.getDefaultView().matchMedia("(max-width: 300px)").isMatches());
        assertEquals("(min-width: 500px)", page.live.getDefaultView().matchMedia("(min-width: 500px)").getMedia());
    }

    @Test
    public void documentWithoutLayoutReadsZero() {
        Document doc = DocumentLoader.parseDocument(BOX_HTML, "", W, H);
        Element a = (Element) ((HtmlDocument) doc.root).getElementById("a");
        assertEquals(0, ((HTMLElement) a).getOffsetWidth());
        assertEquals(new DOMRect(), a.getBoundingClientRect());
        assertEquals(0, ((HtmlDocument) doc.root).window().getInnerWidth());
    }
}
