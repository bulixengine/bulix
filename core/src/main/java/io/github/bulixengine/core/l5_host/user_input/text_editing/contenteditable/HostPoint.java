package io.github.bulixengine.core.l5_host.user_input.text_editing.contenteditable;

import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.TargetEditor;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.HtmlRange;
import org.jetbrains.annotations.Nullable;

/**
 * 編集の根 {@code host} の中の、点から決めた境界点（{@link HostEditor}）。文字の挿入や節の出し入れには、DOM の生きた範囲として付いて動く。始めの節から外れたら、
 * 指していた文字はもう無い。
 */
final class HostPoint implements TargetEditor.Place {
    private final HtmlNode host;
    private final HtmlRange range;
    private HtmlNode start;

    HostPoint(HtmlNode host, DomPoint p) {
        this.host = host;
        this.range = new HtmlRange((HtmlDocument) host.getOwnerDocument());
        move(p);
    }

    /** 境界点 {@code p} へ。 */
    void move(DomPoint p) {
        start = p.node();
        range.setStart(p.node(), p.offset());
        range.collapse(true);
    }

    /** 今の境界点（編集の根から出ていれば null）。 */
    @Nullable
    DomPoint now() {
        HtmlNode n = (HtmlNode) range.getStartContainer();
        return DomSelectionNav.isInside(host, n) ? new DomPoint(n, range.getStartOffset()) : null;
    }

    @Override
    public boolean stands() {
        return range.getStartContainer() == start && now() != null;
    }
}
