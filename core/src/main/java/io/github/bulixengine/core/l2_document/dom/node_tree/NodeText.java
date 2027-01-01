package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import java.util.List;

/** 節の文字の内容（{@code textContent}）の読み書き。{@link HtmlNode} から分けた（BX-198）。 */
final class NodeText {
    private NodeText() {}

    static String textContent(HtmlNode n) {
        if (n.nodeType == NodeType.TEXT || n.nodeType == NodeType.COMMENT) return n.text;
        if (n.nodeType == NodeType.ROOT) return null;
        String only = null; // 文字を持つ子が 1 つなら、その文字列をそのまま返す（{@code <style>} の中身を写し直さない）
        StringBuilder sb = null;
        for (HtmlNode child : n.children) {
            String text = child.nodeType != NodeType.COMMENT ? child.getTextContent() : null;
            if (text == null) continue;
            if (only == null) only = text;
            else (sb != null ? sb : (sb = new StringBuilder(only))).append(text);
        }
        return sb != null ? sb.toString() : only != null ? only : "";
    }

    static void setTextContent(HtmlNode n, String textContent) {
        if (n.nodeType == NodeType.ROOT) return;
        if (n.nodeType == NodeType.TEXT || n.nodeType == NodeType.COMMENT) {
            replaceData(n, 0, n.text.length(), textContent);
            return;
        }
        // 要素やフラグメントの場合: 既存の子を全削除し、非空なら Text ノードを1つ追加
        // template の textContent は（getter は空でも）中身を書き換える
        HtmlNode container = n.contentContainer();
        List<HtmlNode> next = List.of();
        if (textContent != null && !textContent.isEmpty()) {
            HtmlText txtNode = new HtmlText(textContent);
            // 描画要素の id と親子の連鎖（mc-parent）は節の id で引くので、空の id を作らない。
            // 空のままだと同じく空の id の節どうしが取り違えられ、祖先の transform などが掛からない
            txtNode.setId(n.key() + "_txt");
            next = List.of(txtNode);
        }
        TreeOps.replaceAll(container, next);
    }

    /**
     * {@link #setTextContent} と同じ結果の文字にするが、要素の子が空でない Text 1 つだけのときは、その Text の文字を
     * 書き換えるだけにする（Text 節を作り直さない）。毎フレーム値が変わる HUD の文字やデータバインディング向けで、
     * 箱の木を作り直さずに文字の部分だけを測り直す高速経路（{@code EngineView} の TEXT_PATCH）に乗る。
     * 文字が同じなら何もしない。MutationObserver には characterData の変化として届く（childList ではない）。
     */
    static void updateTextContent(HtmlNode n, String textContent) {
        String next = textContent != null ? textContent : "";
        if (n.nodeType == NodeType.TEXT || n.nodeType == NodeType.COMMENT) {
            if (!next.equals(n.text)) setTextContent(n, next);
            return;
        }
        if (n.children.size() == 1 && n.children.get(0) instanceof HtmlText only && !next.isEmpty() && !only.text.isEmpty()) {
            if (!next.equals(only.text)) only.setData(next);
            return;
        }
        n.setTextContent(textContent);
    }

    // ---- CharacterData（DOM §4.10） ----

    /** {@code offset} から {@code count} 単位を {@code data} に置き換える。 */
    static void replaceData(HtmlNode node, int offset, int count, String data) {
        String old = node.text;
        if (offset < 0 || offset > old.length()) {
            throw new DOMException("offset " + offset + " is greater than the length " + old.length() + ".", "IndexSizeError");
        }
        String insert = data == null ? "" : data;
        int end = (int) Math.min(old.length(), (long) offset + Math.max(0, count));
        node.text = offset == 0 && end == old.length() ? insert : old.substring(0, offset) + insert + old.substring(end);
        NodeDocument document = node.ownerDocument;
        if (document != null) {
            document.positions().replaced(node, old, offset, end, insert);
            NodeDocument.Mutations mutations = document.mutations();
            if (mutations != null) mutations.characterData(node, old);
        }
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
