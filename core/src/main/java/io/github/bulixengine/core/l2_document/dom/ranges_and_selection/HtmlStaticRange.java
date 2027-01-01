package io.github.bulixengine.core.l2_document.dom.ranges_and_selection;

import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.selection.StaticRange;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import java.util.Objects;

/**
 * WHATWG DOM Standard §5.4 {@link StaticRange} の不変の実装。DOM の変更に追従しない。
 */
public record HtmlStaticRange(HtmlNode startNode, int startOffset, HtmlNode endNode, int endOffset) implements StaticRange {

    public HtmlStaticRange {
        Objects.requireNonNull(startNode, "startNode");
        Objects.requireNonNull(endNode, "endNode");
    }

    @Override
    public Node getStartContainer() {
        return startNode;
    }

    @Override
    public int getStartOffset() {
        return startOffset;
    }

    @Override
    public Node getEndContainer() {
        return endNode;
    }

    @Override
    public int getEndOffset() {
        return endOffset;
    }

    @Override
    public boolean isCollapsed() {
        return startNode == endNode && startOffset == endOffset;
    }
}
