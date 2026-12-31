package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.web.DOMException;

/**
 * {@code CharacterData} の文字の操作（DOM Standard §4.10 の「データを置き換える」）。{@link HtmlText}・{@link HtmlDocument.HtmlComment} が
 * 共有する（BX-361A）。範囲の境界点を直し、変更の記録（{@code characterData}）と文書の変更の知らせを 1 度ずつ出す。
 */
final class CharacterDataOps {
    private CharacterDataOps() {}

    /** {@code offset} から {@code count} 単位を {@code data} に置き換える。 */
    static void replaceData(HtmlNode node, int offset, int count, String data) {
        String old = node.text;
        if (offset < 0 || offset > old.length()) {
            throw new DOMException("offset " + offset + " is greater than the length " + old.length() + ".", "IndexSizeError");
        }
        String insert = data == null ? "" : data;
        int end = (int) Math.min(old.length(), (long) offset + Math.max(0, count));
        node.text = offset == 0 && end == old.length() ? insert : old.substring(0, offset) + insert + old.substring(end);
        if (node.ownerDocument != null) node.ownerDocument.live.replaced(node, old, offset, end, insert);
        MutationObserverManager.queueCharacterData(node, old);
        DocumentLink.nodeChanged(node, null);
    }

    static String substringData(HtmlNode node, int offset, int count) {
        String text = node.text;
        if (offset < 0 || offset > text.length()) {
            throw new DOMException("offset " + offset + " is greater than the length " + text.length() + ".", "IndexSizeError");
        }
        int end = (int) Math.min(text.length(), (long) offset + Math.max(0, count));
        return text.substring(offset, end);
    }
}
