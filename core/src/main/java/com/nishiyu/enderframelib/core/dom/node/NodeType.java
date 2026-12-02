package com.nishiyu.enderframelib.core.dom.node;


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
            case ELEMENT -> com.nishiyu.enderframelib.api.dom.Node.ELEMENT_NODE;
            case TEXT -> com.nishiyu.enderframelib.api.dom.Node.TEXT_NODE;
            case COMMENT -> com.nishiyu.enderframelib.api.dom.Node.COMMENT_NODE;
            case ROOT -> com.nishiyu.enderframelib.api.dom.Node.DOCUMENT_NODE;
            case DOCUMENT_FRAGMENT -> com.nishiyu.enderframelib.api.dom.Node.DOCUMENT_FRAGMENT_NODE;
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
