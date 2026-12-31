package io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text;

import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.EditableDom;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.EditingBounds;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.HtmlRange;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.HtmlSelection;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import org.jetbrains.annotations.Nullable;

/**
 * DOM の境界点と、編集の根の中の選択の読み方（BX-361E）。編集の位置の計算（移動・行・削除の範囲）は {@link EditText} が持つ。状態は持たない。
 */
public final class DomSelectionNav {
    private DomSelectionNav() {}

    /** DOM の境界点（文字節なら UTF-16 の添字、要素なら子の添字）。 */
    public record DomPoint(HtmlNode node, int offset) {}

    public static boolean isAncestor(@Nullable HtmlNode ancestor, @Nullable HtmlNode node) {
        if (ancestor == null || node == null) return false;
        for (HtmlNode cur = node.parent(); cur != null; cur = cur.parent()) {
            if (cur == ancestor) return true;
        }
        return false;
    }

    public static boolean isInside(HtmlNode host, @Nullable HtmlNode node) {
        return node == host || isAncestor(host, node);
    }

    /** 編集の根にフォーカスが移ったときの初期キャレット位置。 */
    public static DomPoint initialPoint(HtmlNode host) {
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
    public static HtmlSelection selectionInside(HtmlNode host) {
        if (!(host.getOwnerDocument() instanceof HtmlDocument doc)) return null;
        HtmlSelection sel = (HtmlSelection) doc.getSelection();
        if (sel.getRangeCount() == 0) return null;
        HtmlNode a = sel.getAnchorNode() instanceof HtmlNode n ? n : null;
        HtmlNode f = sel.getFocusNode() instanceof HtmlNode n ? n : null;
        if (!isInside(host, a) || !isInside(host, f)) return null;
        return sel;
    }

    /** {@code host} の中の選択の始点・終点（向きに関わらず文書順の始点・終点）。 */
    public static DomPoint anchorPoint(HtmlSelection sel) {
        return new DomPoint((HtmlNode) sel.getAnchorNode(), sel.getAnchorOffset());
    }

    public static DomPoint focusPoint(HtmlSelection sel) {
        return new DomPoint((HtmlNode) sel.getFocusNode(), sel.getFocusOffset());
    }

    public static DomPoint startPoint(HtmlSelection sel) {
        HtmlRange r = (HtmlRange) sel.getRangeAt(0);
        return new DomPoint((HtmlNode) r.getStartContainer(), r.getStartOffset());
    }

    public static DomPoint endPoint(HtmlSelection sel) {
        HtmlRange r = (HtmlRange) sel.getRangeAt(0);
        return new DomPoint((HtmlNode) r.getEndContainer(), r.getEndOffset());
    }

    /** 節の境界点の、最後の位置（文字の数か、子の数）。 */
    public static int size(HtmlNode node) {
        return node instanceof HtmlText t ? t.getLength() : node.children().size();
    }

    /** {@code node} が編集の根 {@code host} の中の、編集できる所か（島の中は違う）。 */
    static boolean editable(HtmlNode host, HtmlNode node) {
        return EditingBounds.area(node) == host;
    }

    public static DomPoint beforeNode(HtmlNode node) {
        HtmlNode p = node.parent();
        return p == null ? new DomPoint(node, 0) : new DomPoint(p, node.indexInParent());
    }

    public static DomPoint afterNode(HtmlNode node) {
        DomPoint before = beforeNode(node);
        return new DomPoint(before.node(), before.offset() + 1);
    }

    /** 文書の順の次の節（{@code inside} なら、子があれば最初の子）。 */
    @Nullable
    public static HtmlNode following(HtmlNode n, boolean inside) {
        if (inside && !n.children().isEmpty()) return n.children().getFirst();
        for (HtmlNode up = n; up != null; up = up.parent()) if (up.getNextSibling() != null) return (HtmlNode) up.getNextSibling();
        return null;
    }

    /** 境界点 {@code p} のすぐ後ろの節（文字の節の中なら、その次の節。無ければ null）。 */
    @Nullable
    public static HtmlNode following(DomPoint p) {
        return p.offset() < p.node().children().size() ? p.node().children().get(p.offset()) : following(p.node(), false);
    }

    /** 2 つの境界点の前後関係（DOM 順）。 */
    public static int compare(DomPoint a, DomPoint b) {
        if (a.node() == b.node()) return Integer.compare(a.offset(), b.offset());
        return compareNodes(a.node(), a.offset(), b.node(), b.offset());
    }

    private static int compareNodes(HtmlNode a, int offsetA, HtmlNode b, int offsetB) {
        if (isAncestor(a, b)) {
            HtmlNode child = b;
            while (child.parent() != a) child = child.parent();
            return child.indexInParent() < offsetA ? 1 : -1;
        }
        if (isAncestor(b, a)) {
            HtmlNode child = a;
            while (child.parent() != b) child = child.parent();
            return child.indexInParent() < offsetB ? -1 : 1;
        }
        HtmlNode x = a, y = b; // 共通の祖先のすぐ下の節
        int dx = depth(a), dy = depth(b);
        for (; dx > dy; dx--) x = x.parent();
        for (; dy > dx; dy--) y = y.parent();
        while (x.parent() != y.parent()) {
            x = x.parent();
            y = y.parent();
        }
        return x.parent() == null ? 0 : Integer.compare(x.indexInParent(), y.indexInParent());
    }

    private static int depth(HtmlNode n) {
        int d = 0;
        for (HtmlNode p = n.parent(); p != null; p = p.parent()) d++;
        return d;
    }
}
