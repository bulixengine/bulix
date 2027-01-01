package io.github.bulixengine.core.l2_document.dom.ranges_and_selection;

import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.selection.Range;
import io.github.bulixengine.api.selection.Selection;
import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.TreeOps;
import org.jetbrains.annotations.Nullable;

/**
 * Selection API の {@link Selection}。範囲を 1 つだけ持ち（Chrome と同じ）、その範囲は生きた {@link HtmlRange}。
 * {@code anchor} が範囲の終点側にあるとき（後ろ向きに選んだとき）は {@link #backward}。
 * 範囲が変わると、今の仕事が終わった所（マイクロタスク）で文書へ {@code selectionchange} を送る（続けて変えても 1 回。文字の欄の選択と同じ。{@code TextControls}）。
 * その場では送らないので、選択を置く編集の途中で頁のコードは動かない（BX-387）。
 */
public final class HtmlSelection implements Selection {

    private final DocumentContext document;
    @Nullable
    private HtmlRange range;
    private boolean backward;
    /** {@code selectionchange} を送る仕事を、もう入れたか。 */
    private boolean notifying;

    HtmlSelection(DocumentContext document) {
        this.document = document;
    }

    /** 今の範囲（無ければ null）。 */
    @Nullable
    HtmlRange range() { return range; }

    boolean backward() { return backward; }

    @Nullable
    @Override
    public Node getAnchorNode() {
        if (range == null) return null;
        return backward ? range.endNode : range.startNode;
    }

    @Override
    public int getAnchorOffset() {
        if (range == null) return 0;
        return backward ? range.endOffset : range.startOffset;
    }

    @Nullable
    @Override
    public Node getFocusNode() {
        if (range == null) return null;
        return backward ? range.startNode : range.endNode;
    }

    @Override
    public int getFocusOffset() {
        if (range == null) return 0;
        return backward ? range.startOffset : range.endOffset;
    }

    @Override
    public boolean isCollapsed() {
        return range == null || range.isCollapsed();
    }

    @Override
    public int getRangeCount() {
        return range == null ? 0 : 1;
    }

    @Override
    public String getType() {
        return range == null ? "None" : range.isCollapsed() ? "Caret" : "Range";
    }

    @Override
    public String getDirection() {
        if (range == null || range.isCollapsed()) return "none";
        return backward ? "backward" : "forward";
    }

    @Override
    public Range getRangeAt(int index) {
        if (index != 0 || range == null) throw new DOMException("The index " + index + " is not a valid range index.", "IndexSizeError");
        return range;
    }

    @Override
    public void addRange(Range added) {
        // 文書の中にある範囲だけを、まだ範囲が無いときに限って受け付ける（仕様）
        if (range != null || !(added instanceof HtmlRange r) || !isInDocument(r.startNode)) return;
        range = r;
        backward = false;
        changed();
    }

    @Override
    public void removeRange(Range removed) {
        if (range != removed) throw new DOMException("The given range is not in the selection.", "NotFoundError");
        removeAllRanges();
    }

    @Override
    public void removeAllRanges() {
        if (range == null) return;
        range = null;
        backward = false;
        changed();
    }

    @Override
    public void empty() {
        removeAllRanges();
    }

    @Override
    public void collapse(@Nullable Node node, int offset) {
        if (node == null) {
            removeAllRanges();
            return;
        }
        HtmlNode n = (HtmlNode) node;
        if (offset < 0 || offset > HtmlRange.length(n)) {
            throw new DOMException("The offset " + offset + " is larger than the node's length.", "IndexSizeError");
        }
        if (!isInDocument(n)) return;
        select(n, offset, n, offset, false);
    }

    @Override
    public void collapseToStart() {
        requireRange();
        if (range.isCollapsed()) return;
        range.collapse(true);
        backward = false;
        changed();
    }

    @Override
    public void collapseToEnd() {
        requireRange();
        if (range.isCollapsed()) return;
        range.collapse(false);
        backward = false;
        changed();
    }

    @Override
    public void extend(Node node, int offset) {
        requireRange();
        HtmlNode n = (HtmlNode) node;
        if (offset < 0 || offset > HtmlRange.length(n)) {
            throw new DOMException("The offset " + offset + " is larger than the node's length.", "IndexSizeError");
        }
        // anchor は動かさず、focus を新しい位置へ（向きは anchor との前後で決まる）
        Node anchorNode = getAnchorNode();
        int anchorOffset = getAnchorOffset();
        setBaseAndExtent(anchorNode, anchorOffset, node, offset);
    }

    @Override
    public void setBaseAndExtent(Node anchorNode, int anchorOffset, Node focusNode, int focusOffset) {
        HtmlNode a = (HtmlNode) anchorNode;
        HtmlNode f = (HtmlNode) focusNode;
        if (anchorOffset < 0 || anchorOffset > HtmlRange.length(a) || focusOffset < 0 || focusOffset > HtmlRange.length(f)) {
            throw new DOMException("The offset is larger than the node's length.", "IndexSizeError");
        }
        if (!isInDocument(a) || !isInDocument(f)) return;
        if (HtmlRange.compare(a, anchorOffset, f, focusOffset) <= 0) select(a, anchorOffset, f, focusOffset, false);
        else select(f, focusOffset, a, anchorOffset, true);
    }

    @Override
    public void selectAllChildren(Node node) {
        HtmlNode n = (HtmlNode) node;
        if (!isInDocument(n)) return;
        select(n, 0, n, HtmlRange.length(n), false);
    }

    @Override
    public void deleteFromDocument() {
        if (range == null) return;
        range.deleteContents();
        changed();
    }

    @Override
    public boolean containsNode(Node node, boolean allowPartialContainment) {
        if (range == null) return false;
        HtmlNode n = (HtmlNode) node;
        if (allowPartialContainment) return range.intersectsNode(n);
        HtmlNode parent = n.parent();
        if (parent == null) return false;
        int index = parent.children().indexOf(n);
        return HtmlRange.compare(n, 0, range.startNode, range.startOffset) > 0
                && HtmlRange.compare(n, HtmlRange.length(n), range.endNode, range.endOffset) < 0
                || (parent == range.startNode && parent == range.endNode && index >= range.startOffset && index < range.endOffset);
    }

    @Override
    public String toString() {
        if (range == null) return "";
        EditingBounds.Point[] v = EditingBounds.visible(range, backward);
        if (v[0].node() == range.startNode && v[0].offset() == range.startOffset && v[1].node() == range.endNode && v[1].offset() == range.endOffset) {
            return SelectedText.of(document, range);
        }
        HtmlRange shown = new HtmlRange(document);
        shown.setStart(v[0].node(), v[0].offset());
        shown.setEnd(v[1].node(), v[1].offset());
        return SelectedText.of(document, shown);
    }

    private void requireRange() {
        if (range == null) throw new DOMException("This Selection object doesn't have any Ranges.", "InvalidStateError");
    }

    private boolean isInDocument(HtmlNode node) {
        return TreeOps.root(node) == document.asNode();
    }

    /** 新しい範囲を選ぶ。今と同じ所なら {@code selectionchange} は送らない（受け手が選択を同じ所へ置き直しても、知らせが続かない。Chrome と同じ）。 */
    private void select(HtmlNode start, int from, HtmlNode end, int to, boolean back) {
        HtmlRange was = range, r = new HtmlRange(document);
        r.startNode = start;
        r.startOffset = from;
        r.endNode = end;
        r.endOffset = to;
        boolean same = was != null && backward == back && was.startNode == start && was.startOffset == from && was.endNode == end && was.endOffset == to;
        range = r;
        backward = back;
        if (same) document.selectionChanged(); // 同じ境界点でも、キャレットの行は変わる（描き直す）
        else changed();
    }

    private void changed() {
        document.selectionChanged();
        if (notifying) return;
        notifying = true;
        document.microtasks().queue(() -> {
            notifying = false;
            document.events().tell(document.asNode(), CoreEvent.trusted("selectionchange", false, false));
        });
    }
}
