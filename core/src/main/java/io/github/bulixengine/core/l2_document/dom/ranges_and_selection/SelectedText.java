package io.github.bulixengine.core.l2_document.dom.ranges_and_selection;

import io.github.bulixengine.api.cssom.CSSStyleDeclaration;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.dom_types.AsciiWhitespace;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import java.util.List;

/**
 * 選択範囲の、描画に沿った文字列（{@code Selection.toString()} とコピーの平文。BX-375）。空白のまとめ方・{@code text-transform}・表の区切りは
 * {@link RenderedText} と同じで、次が違う（どれも Chrome の実測どおり）。
 * <ul>
 *   <li>範囲の外の文字を出さない。ブロックの境目の改行は、範囲が次のブロックへ入ったときだけ出す。</li>
 *   <li>空の行の置き場の {@code <br>}（後ろに同じ行の続きが無い）と、空白を保つ文字の行末の改行は、行を割らない。</li>
 * </ul>
 */
final class SelectedText {
    private final DocumentContext doc;
    private final HtmlRange range;
    private final StringBuilder out = new StringBuilder();
    /** 範囲の始めを過ぎた・終わりに着いた。 */
    private boolean inside, done;
    /** 範囲の中に文字か {@code <br>} があった（始めのブロックの前の改行は出さない）。 */
    private boolean begun;
    private int pendingBreaks;
    /** 待っている改行のうち、次のブロックへ入ったもの（範囲がそこで終わっても出す）。 */
    private boolean entered;
    private boolean pendingSpace;
    private boolean lineStart = true;
    /** 直前に出したのが、空白を保つ文字の改行か（ブロックの終わりなら境目の改行を兼ねる）。 */
    private boolean textNewline;

    private SelectedText(DocumentContext doc, HtmlRange range) {
        this.doc = doc;
        this.range = range;
    }

    static String of(DocumentContext doc, HtmlRange range) {
        if (range.isCollapsed()) return "";
        HtmlNode root = (HtmlNode) range.getCommonAncestorContainer();
        if (root.nodeType == NodeType.TEXT) root = root.parent();
        if (root.nodeType != NodeType.ELEMENT) root = (HtmlNode) doc.getDocumentElement();
        if (root == null) return range.toString();
        SelectedText t = new SelectedText(doc, range);
        if (range.startNode == doc.asNode()) t.inside = true;
        t.children(root);
        if (t.entered) t.flush();
        return t.out.toString();
    }

    private void children(HtmlNode el) {
        CSSStyleDeclaration cs = doc.styleOf(el);
        String visibility = cs.getPropertyValue("visibility"); // スタイルの無い文書（ビューに載せていない）では空
        boolean visible = !visibility.equals("hidden") && !visibility.equals("collapse");
        String whiteSpace = RenderedText.whiteSpace(cs);
        String transform = cs.getPropertyValue("text-transform");
        List<HtmlNode> children = el.children();
        for (int i = 0; i <= children.size() && !done; i++) {
            if (el == range.startNode && i == range.startOffset) inside = true;
            if (el == range.endNode && i == range.endOffset) {
                done = true;
                return;
            }
            if (i == children.size()) return;
            HtmlNode child = children.get(i);
            if (child.nodeType == NodeType.ELEMENT) {
                element(child);
            } else if (child.nodeType == NodeType.TEXT) {
                text(child, visible, whiteSpace, transform);
            }
        }
    }

    private void element(HtmlNode el) {
        String display = doc.styleOf(el).getPropertyValue("display");
        if ("none".equals(display)) {
            if (HtmlRange.isInclusiveAncestor(el, range.startNode)) inside = true;
            if (HtmlRange.isInclusiveAncestor(el, range.endNode)) done = true;
            return;
        }
        if (el.tag.equals("br")) {
            if (!inside) return;
            flush();
            begun = true;
            if (continues(el, true)) newline(false);
            return;
        }
        int around = el.tag.equals("p") ? 2 : RenderedText.blockLevel(display) ? 1 : 0;
        if (around > 0) requireBreak(around, true);
        children(el);
        if (done) return;
        if (around > 0) requireBreak(around, false);
        if (inside && "table-cell".equals(display) && RenderedText.hasLaterSibling(doc, el, "table-cell")) separator('\t');
        if (inside && "table-row".equals(display) && RenderedText.hasLaterSibling(doc, el, "table-row")) newline(false);
    }

    private void text(HtmlNode node, boolean visible, String whiteSpace, String transform) {
        String data = ((HtmlText) node).getData();
        int from = 0, to = data.length();
        if (node == range.startNode) {
            inside = begun = true;
            from = range.startOffset;
            lineStart = data.substring(0, from).isBlank() && !continues(node, false);
        }
        boolean ends = node == range.endNode;
        if (ends) to = range.endOffset;
        if (inside && visible) emit(RenderedText.transform(data.substring(from, to), transform), whiteSpace);
        if (!ends) return;
        done = true;
        // 範囲が行の途中の空白で終わる: 後ろに続きがあるので、まとめた空白は描かれている
        if (pendingSpace && (!data.substring(to).isBlank() || continues(node, true))) separator(' ');
    }

    private void emit(String s, String whiteSpace) {
        boolean collapse = !whiteSpace.startsWith("pre") && !whiteSpace.equals("break-spaces") || whiteSpace.equals("pre-line");
        boolean keepNewlines = !collapse || whiteSpace.equals("pre-line");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\n' && keepNewlines) {
                newline(true);
            } else if (collapse && AsciiWhitespace.is(c)) {
                if (!lineStart) pendingSpace = true;
            } else {
                flush();
                if (pendingSpace) out.append(' ');
                pendingSpace = false;
                out.append(c);
                begun = true;
                lineStart = textNewline = false;
            }
        }
    }

    private void newline(boolean fromText) {
        flush();
        out.append('\n');
        begun = true;
        pendingSpace = false;
        lineStart = true;
        textNewline = fromText;
    }

    private void separator(char c) {
        flush();
        out.append(c);
        pendingSpace = false;
        lineStart = false;
    }

    private void requireBreak(int n, boolean entering) {
        if (!inside || !begun) return;
        pendingSpace = false;
        lineStart = true;
        if (textNewline) return;
        pendingBreaks = Math.max(pendingBreaks, out.isEmpty() ? 1 : n);
        entered |= entering;
    }

    private void flush() {
        if (pendingBreaks > 0) out.append("\n".repeat(pendingBreaks));
        pendingBreaks = 0;
        entered = textNewline = false;
    }

    /** {@code node} の後ろ（{@code forward}）か前に、同じ行の中身（文字・{@code <br>}・置換要素）があるか。 */
    private boolean continues(HtmlNode node, boolean forward) {
        for (HtmlNode n = node; ; n = n.parent()) {
            for (Node s = forward ? n.getNextSibling() : n.getPreviousSibling(); s != null; s = forward ? s.getNextSibling() : s.getPreviousSibling()) {
                Boolean found = lineContent((HtmlNode) s, forward);
                if (found != null) return found;
            }
            HtmlNode p = n.parent();
            if (p == null || p.nodeType != NodeType.ELEMENT || !"inline".equals(doc.styleOf(p).getPropertyValue("display"))) return false;
        }
    }

    /** 行の中身なら真、行を終えるもの（ブロック。前向きに見て {@code <br>} の後ろ）なら偽、何も描かなければ null。 */
    private Boolean lineContent(HtmlNode n, boolean forward) {
        if (n.nodeType == NodeType.TEXT) return ((HtmlText) n).getData().isBlank() ? null : Boolean.TRUE;
        if (n.nodeType != NodeType.ELEMENT) return null;
        String display = doc.styleOf(n).getPropertyValue("display");
        if ("none".equals(display)) return null;
        if (n.tag.equals("br")) return forward;
        if (!"inline".equals(display)) return !RenderedText.blockLevel(display);
        List<HtmlNode> children = n.children();
        if (children.isEmpty()) return null;
        for (int i = 0; i < children.size(); i++) {
            Boolean found = lineContent(children.get(forward ? i : children.size() - 1 - i), forward);
            if (found != null) return found;
        }
        return null;
    }
}
