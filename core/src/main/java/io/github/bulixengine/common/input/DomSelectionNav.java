package io.github.bulixengine.common.input;

import io.github.bulixengine.core.dom.node.EditableDom;
import io.github.bulixengine.core.dom.node.EditingBounds;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlRange;
import io.github.bulixengine.core.dom.node.HtmlSelection;
import io.github.bulixengine.core.dom.node.NodeType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * {@code contenteditable} の編集の根の中の DOM 位置・移動・選択・周辺文字列の計算（M6f-3E）。
 *
 * <p>入力欄の {@link TextEditing} と同じ語・文字の境界の規則を、DOM の木の上で使う。状態は持たない。</p>
 */
final class DomSelectionNav {
    static final int SURROUNDING_LIMIT = 256;

    private static final Set<String> BLOCK_TAGS = Set.of(
            "address", "article", "aside", "blockquote", "dd", "details", "dialog", "div", "dl", "dt",
            "fieldset", "figcaption", "figure", "footer", "form", "h1", "h2", "h3", "h4", "h5", "h6",
            "header", "hgroup", "hr", "li", "main", "nav", "ol", "p", "pre", "section", "table",
            "tbody", "td", "tfoot", "th", "thead", "tr", "ul");

    private DomSelectionNav() {}

    /** DOM の境界点（文字節なら UTF-16 の添字、要素なら子の添字）。 */
    record DomPoint(HtmlNode node, int offset) {}

    static boolean isBlock(@Nullable HtmlNode node) {
        return node != null && node.nodeType == NodeType.ELEMENT && BLOCK_TAGS.contains(node.tag);
    }

    static boolean isBr(@Nullable HtmlNode node) {
        return node != null && node.nodeType == NodeType.ELEMENT && "br".equals(node.tag);
    }

    /** 編集の根の中で、1 つの物として扱う要素か: 編集できない要素（島）・{@code <hr>}・画像ほかの中身の無い行内の要素。 */
    static boolean isAtom(HtmlNode node) {
        if (node.nodeType != NodeType.ELEMENT || isBr(node)) return false;
        return !EditableDom.isContentEditable(node) || "hr".equals(node.tag) || node.children().isEmpty() && !isBlock(node);
    }

    static boolean isAncestor(@Nullable HtmlNode ancestor, @Nullable HtmlNode node) {
        if (ancestor == null || node == null) return false;
        for (HtmlNode cur = node.parent(); cur != null; cur = cur.parent()) {
            if (cur == ancestor) return true;
        }
        return false;
    }

    static boolean isInside(HtmlNode host, @Nullable HtmlNode node) {
        return node == host || isAncestor(host, node);
    }

    /** 編集の根にフォーカスが移ったときの初期キャレット位置。 */
    static DomPoint initialPoint(HtmlNode host) {
        HtmlNode firstText = findFirstText(host);
        return firstText != null ? new DomPoint(firstText, 0) : new DomPoint(host, 0);
    }

    @Nullable
    private static HtmlNode findFirstText(HtmlNode root) {
        for (HtmlNode c : root.children()) {
            if (c.nodeType == NodeType.ELEMENT && !EditableDom.isContentEditable(c)) continue;
            if (c.nodeType == NodeType.TEXT) return c;
            HtmlNode nested = findFirstText(c);
            if (nested != null) return nested;
        }
        return null;
    }

    /** 文書の選択が {@code host} の中にあれば返す（無ければ null）。 */
    @Nullable
    static HtmlSelection selectionInside(HtmlNode host) {
        if (!(host.getOwnerDocument() instanceof HtmlDocument doc)) return null;
        HtmlSelection sel = (HtmlSelection) doc.getSelection();
        if (sel.getRangeCount() == 0) return null;
        HtmlNode a = sel.getAnchorNode() instanceof HtmlNode n ? n : null;
        HtmlNode f = sel.getFocusNode() instanceof HtmlNode n ? n : null;
        if (!isInside(host, a) || !isInside(host, f)) return null;
        return sel;
    }

    /** {@code host} の中の選択の始点・終点（向きに関わらず文書順の始点・終点）。 */
    static DomPoint anchorPoint(HtmlSelection sel) {
        return new DomPoint((HtmlNode) sel.getAnchorNode(), sel.getAnchorOffset());
    }

    static DomPoint focusPoint(HtmlSelection sel) {
        return new DomPoint((HtmlNode) sel.getFocusNode(), sel.getFocusOffset());
    }

    static DomPoint startPoint(HtmlSelection sel) {
        HtmlRange r = (HtmlRange) sel.getRangeAt(0);
        return new DomPoint((HtmlNode) r.getStartContainer(), r.getStartOffset());
    }

    static DomPoint endPoint(HtmlSelection sel) {
        HtmlRange r = (HtmlRange) sel.getRangeAt(0);
        return new DomPoint((HtmlNode) r.getEndContainer(), r.getEndOffset());
    }

    /** {@code node} が編集の根 {@code host} の中の、編集できる所か（島の中は違う）。 */
    static boolean editable(HtmlNode host, HtmlNode node) {
        return EditingBounds.area(node) == host;
    }

    static DomPoint beforeNode(HtmlNode node) {
        HtmlNode p = node.parent();
        return p == null ? new DomPoint(node, 0) : new DomPoint(p, p.children().indexOf(node));
    }

    /** トリプルクリック用のブロック範囲（最も近いブロック要素、無ければ編集の根）。 */
    static DomPoint[] blockRange(HtmlNode host, DomPoint at) {
        HtmlNode block = nearestBlock(host, at.node());
        return new DomPoint[]{new DomPoint(block, 0), new DomPoint(block, block.children().size())};
    }

    /** {@code node} を含む最も近いブロック要素（無ければ {@code host} 自身）。 */
    static HtmlNode nearestBlock(HtmlNode host, @Nullable HtmlNode node) {
        for (HtmlNode cur = node; cur != null && cur != host; cur = cur.parent()) {
            if (isBlock(cur)) return cur;
        }
        return host;
    }

    /** 2 つの境界点の前後関係（DOM 順）。 */
    static int compare(DomPoint a, DomPoint b) {
        if (a.node() == b.node()) return Integer.compare(a.offset(), b.offset());
        return compareNodes(a.node(), a.offset(), b.node(), b.offset());
    }

    private static int compareNodes(HtmlNode a, int offsetA, HtmlNode b, int offsetB) {
        if (isAncestor(a, b)) {
            HtmlNode child = b;
            while (child.parent() != a) child = child.parent();
            return a.children().indexOf(child) < offsetA ? 1 : -1;
        }
        if (isAncestor(b, a)) {
            HtmlNode child = a;
            while (child.parent() != b) child = child.parent();
            return b.children().indexOf(child) < offsetB ? -1 : 1;
        }
        List<HtmlNode> pa = chain(a);
        List<HtmlNode> pb = chain(b);
        int i = 0;
        while (i < pa.size() && i < pb.size() && pa.get(i) == pb.get(i)) i++;
        if (i == 0 || i >= pa.size() || i >= pb.size()) return 0;
        HtmlNode common = pa.get(i - 1);
        return Integer.compare(common.children().indexOf(pa.get(i)), common.children().indexOf(pb.get(i)));
    }

    private static List<HtmlNode> chain(HtmlNode n) {
        List<HtmlNode> out = new ArrayList<>();
        for (HtmlNode cur = n; cur != null; cur = cur.parent()) out.add(0, cur);
        return out;
    }
}
