package io.github.bulixengine.core.l2_document.dom.dom_types;

/**
 * ノードの種類を判別する列挙型。
 */
public enum NodeType {
    ELEMENT,
    TEXT,
    ROOT,
    COMMENT,
    DOCUMENT_FRAGMENT;

    /** DOM の {@code nodeType} の値。 */
    public short domType() {
        return switch (this) {
            case ELEMENT -> io.github.bulixengine.api.dom.Node.ELEMENT_NODE;
            case TEXT -> io.github.bulixengine.api.dom.Node.TEXT_NODE;
            case COMMENT -> io.github.bulixengine.api.dom.Node.COMMENT_NODE;
            case ROOT -> io.github.bulixengine.api.dom.Node.DOCUMENT_NODE;
            case DOCUMENT_FRAGMENT -> io.github.bulixengine.api.dom.Node.DOCUMENT_FRAGMENT_NODE;
        };
    }

    /** DOM の {@code nodeName}（要素はタグ名）。 */
    public String domName(String tag) {
        return switch (this) {
            case ELEMENT -> tag;
            case TEXT -> "#text";
            case COMMENT -> "#comment";
            case ROOT -> "#document";
            case DOCUMENT_FRAGMENT -> "#document-fragment";
        };
    }
}
