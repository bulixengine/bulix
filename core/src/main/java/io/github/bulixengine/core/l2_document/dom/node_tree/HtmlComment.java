package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.api.dom.Comment;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import org.jetbrains.annotations.Nullable;

/**
 * WHATWG DOM Standard の {@link Comment} インターフェースを実装したクラス。
 */
public class HtmlComment extends HtmlNode implements Comment {

    public HtmlComment(String data) {
        super(NodeType.COMMENT, "#comment");
        this.text = data != null ? data : "";
    }

    @Override protected HtmlNode emptyCopy() { return new HtmlComment(text); }

    @Override
    public String getData() {
        return text;
    }

    @Override
    public void setData(String data) {
        NodeText.replaceData(this, 0, text.length(), data);
    }

    @Override
    public int getLength() {
        return text.length();
    }

    @Override
    public String substringData(int offset, int count) {
        return NodeText.substringData(this, offset, count);
    }

    @Override
    public void appendData(String data) {
        NodeText.replaceData(this, text.length(), 0, data);
    }

    @Override
    public void insertData(int offset, String data) {
        NodeText.replaceData(this, offset, 0, data);
    }

    @Override
    public void deleteData(int offset, int count) {
        NodeText.replaceData(this, offset, count, "");
    }

    @Override
    public void replaceData(int offset, int count, String data) {
        NodeText.replaceData(this, offset, count, data);
    }

    @Override
    public void remove() {
        super.remove();
    }

    @Nullable
    @Override
    public io.github.bulixengine.api.dom.Element getPreviousElementSibling() {
        return TreeOps.siblingElement(this, -1);
    }

    @Nullable
    @Override
    public io.github.bulixengine.api.dom.Element getNextElementSibling() {
        return TreeOps.siblingElement(this, 1);
    }
}
