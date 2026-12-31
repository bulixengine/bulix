package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.dom_types.VoidElements;

import java.util.Map;
import java.util.function.BiFunction;

public class DomUtils {

    /**
     * {@code html} を文脈の要素 {@code contextTag} の断片として読み（{@code innerHTML}・{@code outerHTML}）、{@code owner} の文書の独自要素
     * （{@link HtmlDocument#tagMacros}）を展開する。以前はプロセスに 1 つの static の口で、MOD の起動が展開する解析器を結んでいた（BX-365E）。
     */
    static HtmlNode parseFragment(HtmlNode owner, String html, String contextTag) {
        HtmlDocument doc = owner instanceof HtmlDocument d ? d : owner.getOwnerDocument() instanceof HtmlDocument d ? d : null;
        HtmlNode root = NodeServices.get().parseFragment(html, contextTag);
        if (doc != null) CustomTagExpander.expandMacros(root, doc.tagMacros());
        return root;
    }

    // --- innerHTML / outerHTML の直列化 ---

    /** 直列化する子の並び。template は中身（content）を子として書き出す。 */
    private static java.util.List<HtmlNode> serializedChildren(HtmlNode node) {
        if (node instanceof HtmlElement el && el.isTemplateElement()) {
            HtmlNode container = el.getContent();
            return container != null ? container.children : java.util.List.of();
        }
        return node.children;
    }

    /**
     * 子を HTML の断片の直列化（HTML §13.3）で書き出す。文字は {@code &}・{@code <}・{@code >}・ノーブレークスペースを、属性の値は加えて
     * {@code "} を文字参照にする（読み直すと同じ木になる）。生の文字の要素（{@code style}・{@code script} ほか）の中の文字はそのまま。
     */
    public static String getInnerHTML(HtmlNode node) {
        if (node == null) return "";
        if (node.nodeType == NodeType.TEXT || node.nodeType == NodeType.COMMENT) return node.text != null ? node.text : "";
        StringBuilder sb = new StringBuilder();
        for (HtmlNode child : serializedChildren(node)) appendNode(sb, child);
        return sb.toString();
    }

    public static String getOuterHTML(HtmlNode node) {
        if (node == null) return "";
        if (node.nodeType == NodeType.ROOT || node.nodeType == NodeType.DOCUMENT_FRAGMENT) return getInnerHTML(node);
        StringBuilder sb = new StringBuilder();
        appendNode(sb, node);
        return sb.toString();
    }

    private static void appendNode(StringBuilder sb, HtmlNode node) {
        switch (node.nodeType) {
            case TEXT -> {
                String text = node.text != null ? node.text : "";
                HtmlNode parent = node.parent();
                if (parent != null && parent.nodeType == NodeType.ELEMENT && isRawTextParent(parent.tag)) sb.append(text);
                else escape(sb, text, false);
            }
            case COMMENT -> sb.append("<!--").append(node.text != null ? node.text : "").append("-->");
            case ROOT, DOCUMENT_FRAGMENT -> {
                for (HtmlNode child : serializedChildren(node)) appendNode(sb, child);
            }
            case ELEMENT -> {
                sb.append('<').append(node.tag);
                for (Map.Entry<String, String> entry : node.attrs.entrySet()) {
                    sb.append(' ').append(entry.getKey()).append("=\"");
                    escape(sb, entry.getValue() != null ? entry.getValue() : "", true);
                    sb.append('"');
                }
                if (VoidElements.isVoid(node.tag)) {
                    sb.append('>'); // 空要素は終わりの印を書かない（HTML §13.3。前は "<br />" と書いていた）
                    return;
                }
                sb.append('>');
                for (HtmlNode child : serializedChildren(node)) appendNode(sb, child);
                sb.append("</").append(node.tag).append('>');
            }
        }
    }

    /** 中の文字を文字参照にしない要素（HTML §13.3 の直列化の表。スクリプトを持たないので noscript は含めない）。 */
    private static boolean isRawTextParent(String tag) {
        return switch (tag) {
            case "style", "script", "xmp", "iframe", "noembed", "noframes", "plaintext" -> true;
            default -> false;
        };
    }

    /** 文字列のエスケープ（HTML §13.3）。属性の値は {@code "} も文字参照にする。 */
    private static void escape(StringBuilder sb, String s, boolean attribute) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&' -> sb.append("&amp;");
                case '\u00A0' -> sb.append("&nbsp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append(attribute ? "&quot;" : "\"");
                default -> sb.append(c);
            }
        }
    }

}