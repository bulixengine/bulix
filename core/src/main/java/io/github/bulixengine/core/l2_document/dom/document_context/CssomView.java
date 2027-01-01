package io.github.bulixengine.core.l2_document.dom.document_context;

import io.github.bulixengine.api.cssom.ScrollIntoViewOptions;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeDocument;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * {@link Element} のうち CSSOM View（§6〜7: 箱の位置・大きさ・スクロール）の中身。{@link HtmlNode} の同名の公開メソッドが呼ぶ
 * （BX-164B で上位の {@code ElementCssomView} から委譲の部品にした。計画書 §1.4 決定 L）。値はつながっている文書のレイアウトの問い合わせ
 * （{@link LayoutQuery}）から読み、文書に繋がっていない・まだ並べていない要素は 0 か空を返す。
 */
public final class CssomView {

    private CssomView() {}

    @Nullable
    private static LayoutQuery query(HtmlNode el) {
        return el.getOwnerDocument() instanceof DocumentContext doc ? doc.layoutQuery() : null;
    }

    @Nullable
    private static LayoutQuery.BoxMetrics metrics(HtmlNode el) {
        LayoutQuery query = query(el);
        return query != null ? query.metrics(el) : null;
    }

    /** 変形を含めた枠の箱の外接矩形（{@link LayoutQuery#boundingRect}）。並べていなければ空。 */
    public static DOMRect boundingClientRect(HtmlNode el) {
        LayoutQuery query = query(el);
        float[] r = query != null ? query.boundingRect(el) : null;
        return r == null ? new DOMRect() : new DOMRect(r[0], r[1], r[2], r[3]);
    }

    public static List<DOMRect> clientRects(HtmlNode el) {
        LayoutQuery query = query(el);
        float[] r = query != null ? query.boundingRect(el) : null;
        return r == null ? List.of() : List.of(new DOMRect(r[0], r[1], r[2], r[3]));
    }

    /**
     * 文書をスクロールする要素（{@code document.scrollingElement}: 標準モードのルート要素）なら、ビューポートの箱を持つ文書の根（その要素の
     * スクロールの口はビューポートを読み書きする。CSSOM View §7）。そうでなければ null（BX-356）。
     */
    @Nullable
    static HtmlNode viewportOf(HtmlNode el) {
        return el.parent() instanceof NodeDocument doc && doc.getDocumentElement() == el ? doc.asNode() : null;
    }

    /** スクロールの口が読み書きする節（文書をスクロールする要素ならビューポートの箱の節）。 */
    private static HtmlNode scrollTarget(HtmlNode el) {
        HtmlNode vp = viewportOf(el);
        return vp != null ? vp : el;
    }

    /** 箱の寸法の 1 つを丸めて読む（並べていなければ 0）。 */
    public static int metric(HtmlNode el, Metric which) {
        LayoutQuery.BoxMetrics m = metrics(el);
        if (m == null) return 0;
        HtmlNode vp = which.ordinal() >= Metric.CLIENT_WIDTH.ordinal() ? viewportOf(el) : null;
        LayoutQuery.BoxMetrics port = vp != null ? query(el).metrics(vp) : null;
        if (port != null) m = port; // ルート要素の client・scroll はビューポート（CSSOM View §6.3・§7）
        return Math.round(switch (which) {
            case OFFSET_WIDTH -> m.w();
            case OFFSET_HEIGHT -> m.h();
            case CLIENT_WIDTH -> m.clientWidth();
            case CLIENT_HEIGHT -> m.clientHeight();
            case CLIENT_LEFT -> m.bL();
            case CLIENT_TOP -> m.bT();
            case SCROLL_WIDTH -> m.fullScrollWidth();
            case SCROLL_HEIGHT -> m.fullScrollHeight();
        });
    }

    /** {@link #metric} が読む寸法。 */
    public enum Metric { OFFSET_WIDTH, OFFSET_HEIGHT, CLIENT_WIDTH, CLIENT_HEIGHT, CLIENT_LEFT, CLIENT_TOP, SCROLL_WIDTH, SCROLL_HEIGHT }

    /** offsetParent の padding edge（border の内側）から測った位置（offsetParent が無ければ初期包含ブロックから）。 */
    public static int offsetFromParent(HtmlNode el, boolean horizontal) {
        HtmlNode doc = el.getOwnerDocument() instanceof NodeDocument d ? d.asNode() : null;
        LayoutQuery query = query(el);
        LayoutQuery.BoxMetrics m = query != null ? query.metrics(el) : null;
        if (m == null) return 0;
        LayoutQuery.BoxMetrics parent = m.offsetParent() != null ? query.metrics(m.offsetParent()) : null;
        if (parent == null) { // 初期包含ブロックから: ビューポートのスクロールを戻す（BX-356）
            float scrolled = doc == null ? 0 : horizontal ? query.scrollLeft(doc) : query.scrollTop(doc);
            return Math.round((horizontal ? m.x() : m.y()) + scrolled);
        }
        return Math.round(horizontal ? m.x() - parent.x() - parent.bL() : m.y() - parent.y() - parent.bT());
    }

    @Nullable
    public static Element offsetParent(HtmlNode el) {
        LayoutQuery.BoxMetrics m = metrics(el);
        return m != null && m.offsetParent() instanceof Element e ? e : null;
    }

    public static float scroll(HtmlNode el, boolean horizontal) {
        LayoutQuery query = query(el);
        HtmlNode t = scrollTarget(el);
        return query == null ? 0 : horizontal ? query.scrollLeft(t) : query.scrollTop(t);
    }

    /** 片方の軸だけを {@code value} へスクロールする（もう片方は今の位置のまま）。 */
    public static void scrollAxis(HtmlNode el, boolean horizontal, float value) {
        LayoutQuery query = query(el);
        if (query == null) return;
        HtmlNode t = scrollTarget(el);
        if (horizontal) query.scrollTo(t, value, query.scrollTop(t));
        else query.scrollTo(t, query.scrollLeft(t), value);
    }

    public static void scrollTo(HtmlNode el, float x, float y) {
        LayoutQuery query = query(el);
        if (query != null) query.scrollTo(scrollTarget(el), x, y);
    }

    public static void scrollIntoView(HtmlNode el, ScrollIntoViewOptions options) {
        LayoutQuery query = query(el);
        if (query != null) query.scrollIntoView(el, options);
    }

    /** 内容の箱（padding の内側）の、枠の箱の左上からの矩形。並べていなければ null。 */
    @Nullable
    public static DOMRect contentRect(HtmlNode el) {
        LayoutQuery.BoxMetrics m = metrics(el);
        if (m == null) return null;
        float w = Math.max(0, m.w() - m.bL() - m.bR() - m.pL() - m.pR());
        float h = Math.max(0, m.h() - m.bT() - m.bB() - m.pT() - m.pB());
        return new DOMRect(m.pL(), m.pT(), w, h);
    }

    public static DOMRect visibleClientRect(HtmlNode el, @Nullable HtmlNode root) {
        LayoutQuery query = query(el);
        float[] r = query != null ? query.visibleRect(el, root) : null;
        return r == null ? new DOMRect() : new DOMRect(r[0], r[1], r[2], r[3]);
    }
}
