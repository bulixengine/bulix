package io.github.bulixengine.core.l2_document.dom.html_elements;

import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.document_context.NodeServices;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.TreeOps;
import org.jetbrains.annotations.Nullable;
import java.util.List;
import java.util.ArrayList;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.dom_types.VoidElements;


/**
 * 節とマークアップの字句の行き来: 断片の読み込みと、{@code innerHTML}・{@code outerHTML} の書き出しと差し替え（DOM Parsing §3、HTML §13.3）。
 */
public final class HtmlMarkup {
    private HtmlMarkup() {}

    /**
     * {@code html} を文脈の要素 {@code contextTag} の断片として読み（{@code innerHTML}・{@code outerHTML}）、{@code owner} の文書の独自要素
     * （{@link DocumentContext#expandTags}）を展開する。以前はプロセスに 1 つの static の口で、MOD の起動が展開する解析器を結んでいた（BX-365E）。
     */
    static HtmlNode parseFragment(HtmlNode owner, String html, String contextTag) {
        DocumentContext doc = DocumentContext.of(owner);
        HtmlNode root = NodeServices.get().parseFragment(html, contextTag);
        if (doc != null) doc.expandTags(root);
        return root;
    }

    /** 中身を {@code html} を読んだ節に替える（{@code <template>} は content の中身）。読めない・深すぎるなら、今の子を残して断る。 */
    public static void replaceInner(HtmlNode target, @Nullable String html) {
        HtmlNode container = target.contentContainer();
        HtmlNode parsed = html == null || html.trim().isEmpty() ? null : parseFragment(target, html, target.tag);
        if (parsed != null) TreeOps.ensureEachCanInsert(container, parsed.children().toArray(Node[]::new), container.children()); // 先に確かめる（BX-351）
        TreeOps.replaceAll(container, parsed != null ? TreeOps.takeChildren(parsed) : List.of());
    }

    /** {@code target} 自身を {@code html} を読んだ節に替える（DOM Parsing §3.3）。親が無ければ何もせず、親が文書なら断る。 */
    static void replaceOuter(HtmlNode target, @Nullable String html) {
        HtmlNode parent = target.parent();
        if (parent == null) return;
        if (parent instanceof NodeDocument) throw new DOMException("The element's parent is a document.", "NoModificationAllowedError");
        String context = parent.nodeType == NodeType.DOCUMENT_FRAGMENT ? "body" : parent.tag; // 親が断片なら body の文脈で解析する
        Node next = target.getNextSibling();
        parent.removeChild(target);
        if (html == null || html.trim().isEmpty()) return;
        HtmlNode parsed = parseFragment(parent, html, context);
        if (parsed != null) for (HtmlNode child : new ArrayList<>(parsed.children())) parent.insertBefore(child, next);
    }

    // --- innerHTML / outerHTML の直列化 ---

    /** 直列化する子の並び。template は中身（content）を子として書き出す。 */
    private static List<HtmlNode> serializedChildren(HtmlNode node) {
        return node.contentContainer().children();
    }

    /**
     * 子を HTML の断片の直列化（HTML §13.3）で書き出す。文字は {@code &}・{@code <}・{@code >}・ノーブレークスペースを、属性の値は加えて
     * {@code "} を文字参照にする（読み直すと同じ木になる）。生の文字の要素（{@code style}・{@code script} ほか）の中の文字はそのまま。
     */
    public static String getInnerHTML(HtmlNode node) {
        if (node == null) return "";
        if (node.nodeType == NodeType.TEXT || node.nodeType == NodeType.COMMENT) return node.text();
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
                String text = node.text();
                HtmlNode parent = node.parent();
                if (parent != null && parent.nodeType == NodeType.ELEMENT && isRawTextParent(parent.tag)) sb.append(text);
                else escape(sb, text, false);
            }
            case COMMENT -> sb.append("<!--").append(node.text()).append("-->");
            case ROOT, DOCUMENT_FRAGMENT -> {
                for (HtmlNode child : serializedChildren(node)) appendNode(sb, child);
            }
            case ELEMENT -> {
                sb.append('<').append(node.tag);
                for (int i = 0, n = node.attributeCount(); i < n; i++) {
                    sb.append(' ').append(node.attributeName(i)).append("=\"");
                    escape(sb, node.attributeValue(i) != null ? node.attributeValue(i) : "", true);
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