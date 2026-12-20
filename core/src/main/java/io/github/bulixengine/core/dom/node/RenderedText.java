package io.github.bulixengine.core.dom.node;

import io.github.bulixengine.web.CSSStyleDeclaration;
import io.github.bulixengine.web.Node;

import java.util.Locale;

/**
 * {@code innerText}・{@code outerText}（HTML §3.2.7.1）。読むときは描画に沿った文字列（rendered text collection steps）: {@code display:none}
 * の中を飛ばし、{@code visibility} が見えない文字を出さず、{@code white-space} に従って空白をまとめ、{@code text-transform} を掛け、
 * {@code <br>} は改行、表のセルの間はタブ、行の間は改行、ブロックの前後は改行 1 つ、{@code <p>} の前後は 2 つ（続く必要な改行は最大の数に
 * まとめ、先頭と末尾のものは捨てる）。描かれていない要素（文書の外・{@code display:none}）は {@code textContent}。書くときは改行を
 * {@code <br>} にした文字の節で中身を置き換える。算出値は文書の算出スタイル（未反映の変更を解いた値）から読む。状態は持たない。
 */
final class RenderedText {
    private RenderedText() {}

    static String innerText(HtmlElement el) {
        if (!(el.getOwnerDocument() instanceof HtmlDocument doc) || !el.isConnected() || !rendered(doc, el)) {
            String t = el.getTextContent();
            return t == null ? "" : t;
        }
        Collector c = new Collector(doc);
        c.element(el, true);
        return c.out.toString();
    }

    /** {@code innerText = value}: 中身を、改行を {@code <br>} にした文字の節で置き換える。 */
    static void setInnerText(HtmlElement el, String value) {
        while (el.getFirstChild() != null) el.removeChild(el.getFirstChild());
        fragment(el, value, null);
    }

    /** {@code outerText = value}: 要素そのものを、改行を {@code <br>} にした文字の節で置き換える。親が無ければ {@code NoModificationAllowedError}。 */
    static void setOuterText(HtmlElement el, String value) {
        Node parent = el.getParentNode();
        if (parent == null) throw new io.github.bulixengine.web.DOMException("親の無い要素の outerText は書けない", "NoModificationAllowedError");
        fragment((HtmlNode) parent, value, el);
        parent.removeChild(el);
    }

    private static void fragment(HtmlNode parent, String value, Node before) {
        String v = value == null ? "" : value;
        var doc = parent.getOwnerDocument() != null ? parent.getOwnerDocument() : (io.github.bulixengine.web.Document) parent;
        StringBuilder text = new StringBuilder();
        for (int i = 0; i <= v.length(); i++) {
            char ch = i < v.length() ? v.charAt(i) : '\n';
            boolean end = i == v.length();
            if (ch == '\r' || ch == '\n') {
                if (text.length() > 0) parent.insertBefore(doc.createTextNode(text.toString()), before);
                text.setLength(0);
                if (end) break;
                if (ch == '\r' && i + 1 < v.length() && v.charAt(i + 1) == '\n') i++;
                parent.insertBefore(doc.createElement("br"), before);
            } else {
                text.append(ch);
            }
        }
    }

    private static boolean rendered(HtmlDocument doc, HtmlElement el) {
        for (HtmlNode n = el; n instanceof HtmlElement e; n = n.parent()) {
            if ("none".equals(doc.computedStyle(e).getPropertyValue("display"))) return false;
        }
        return true;
    }

    /** 文字を集める（必要な改行の数を持ち越し、まとめる空白を 1 つにする）。 */
    private static final class Collector {
        final HtmlDocument doc;
        final StringBuilder out = new StringBuilder();
        int pendingBreaks;
        boolean pendingSpace;
        boolean lineStart = true;

        Collector(HtmlDocument doc) {
            this.doc = doc;
        }

        void element(HtmlElement el, boolean root) {
            CSSStyleDeclaration cs = doc.computedStyle(el);
            String display = cs.getPropertyValue("display");
            if (!root && "none".equals(display)) return;
            if (el.getLocalName().equals("br")) {
                newline();
                return;
            }
            int around = el.getLocalName().equals("p") ? 2 : blockLevel(display) ? 1 : 0;
            if (!root && around > 0) requireBreak(around);
            boolean visible = "visible".equals(cs.getPropertyValue("visibility"));
            String whiteSpace = whiteSpace(cs);
            String transform = cs.getPropertyValue("text-transform");
            for (HtmlNode child : el.children()) {
                if (child instanceof HtmlElement e) {
                    element(e, false);
                } else if (child.getNodeType() == Node.TEXT_NODE && visible) {
                    text(transform(child.getTextContent(), transform), whiteSpace);
                }
            }
            if (!root && around > 0) requireBreak(around);
            if (!root && "table-cell".equals(display) && hasLaterSibling(el, "table-cell")) tab();
            if (!root && "table-row".equals(display) && hasLaterSibling(el, "table-row")) newline();
        }

        private boolean hasLaterSibling(HtmlElement el, String display) {
            boolean seen = false;
            for (HtmlNode s : el.parent().children()) {
                if (s == el) {
                    seen = true;
                } else if (seen && s instanceof HtmlElement e && display.equals(doc.computedStyle(e).getPropertyValue("display"))) {
                    return true;
                }
            }
            return false;
        }

        private static boolean blockLevel(String display) {
            return switch (display) {
                case "block", "flex", "grid", "table", "list-item", "table-caption", "flow-root" -> true;
                default -> false;
            };
        }

        private static String whiteSpace(CSSStyleDeclaration cs) {
            String ws = cs.getPropertyValue("white-space");
            if (ws.isEmpty()) {
                String collapse = cs.getPropertyValue("white-space-collapse");
                return "preserve".equals(collapse) || "break-spaces".equals(collapse) ? "pre" : "preserve-breaks".equals(collapse) ? "pre-line" : "normal";
            }
            return ws;
        }

        private static String transform(String text, String transform) {
            if (text == null) return "";
            return switch (transform) {
                case "uppercase" -> text.toUpperCase(Locale.ROOT);
                case "lowercase" -> text.toLowerCase(Locale.ROOT);
                case "capitalize" -> capitalize(text);
                default -> text;
            };
        }

        private static String capitalize(String text) {
            StringBuilder b = new StringBuilder(text.length());
            boolean wordStart = true;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                b.append(wordStart && Character.isLetter(c) ? Character.toUpperCase(c) : c);
                wordStart = Character.isWhitespace(c);
            }
            return b.toString();
        }

        void text(String text, String whiteSpace) {
            boolean collapse = !whiteSpace.startsWith("pre") || whiteSpace.equals("pre-line");
            boolean keepNewlines = !collapse || whiteSpace.equals("pre-line");
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == '\n' && keepNewlines) {
                    newline();
                } else if (collapse && AsciiWhitespace.is(c)) {
                    if (!lineStart) pendingSpace = true;
                } else {
                    flush();
                    if (pendingSpace) out.append(' ');
                    pendingSpace = false;
                    out.append(c);
                    lineStart = false;
                }
            }
        }

        void newline() {
            flush();
            out.append('\n');
            pendingSpace = false;
            lineStart = true;
        }

        void tab() {
            flush();
            out.append('\t');
            pendingSpace = false;
            lineStart = false;
        }

        void requireBreak(int n) {
            pendingSpace = false;
            if (out.length() > 0) pendingBreaks = Math.max(pendingBreaks, n);
            lineStart = true;
        }

        private void flush() {
            if (pendingBreaks > 0) out.append("\n".repeat(pendingBreaks));
            pendingBreaks = 0;
        }
    }
}
