package io.github.bulixengine.core.dom.node;


import io.github.bulixengine.core.dom.node.VoidElements;

import java.util.Map;
import java.util.function.BiFunction;

public class DomUtils {

    /**
     * {@code html} を文脈の要素 {@code contextTag} の断片として読み（{@code innerHTML}・{@code outerHTML}）、{@code owner} の文書の独自要素
     * （{@link HtmlDocument#tagMacros}）を展開する。以前はプロセスに 1 つの static の口で、MOD の起動が展開する解析器を結んでいた（M6f-7E）。
     */
    static HtmlNode parseFragment(HtmlNode owner, String html, String contextTag) {
        HtmlNode root = NodeServices.get().parseFragment(html, contextTag);
        HtmlDocument doc = owner instanceof HtmlDocument d ? d : owner.getOwnerDocument() instanceof HtmlDocument d ? d : null;
        if (doc != null) CustomTagExpander.expandMacros(root, doc.tagMacros());
        return root;
    }

    /**
     * 書き換えても再スタイルだけで済む属性か（{@code style}・{@code class}・{@code hidden}。カスケードの入力にしかならず、箱の木の形を変えない）。
     * DOM を直接書き換える入口（{@code DomEdits}）とバインディングの再計算（{@code ReactiveDomBinder}）が同じ分類を読む（M6a-7 B3）。
     * 描画だけに効くゲージの {@code value} などの分類は入口ごとに持つ。
     */
    public static boolean restylesOnly(String attributeName) {
        return "style".equalsIgnoreCase(attributeName) || "class".equalsIgnoreCase(attributeName) || "hidden".equalsIgnoreCase(attributeName);
    }

    // --- DOM検索・更新系 ---

    public static void updateAttribute(HtmlNode target, String attrName, String attrValue, boolean remove) {
        if (target == null || attrName == null) return;
        if (remove) {
            target.attrs.remove(attrName);
        } else {
            String val = attrValue != null ? attrValue : "true";
            target.attrsForWrite().put(attrName, val);
        }
    }

    public static void toggleAttribute(HtmlNode target, String attrName) {
        if (target == null || attrName == null) return;
        if (target.attrs.containsKey(attrName)) {
            updateAttribute(target, attrName, null, true);
        } else {
            updateAttribute(target, attrName, "true", false);
        }
    }

    public static void selectRadioButton(HtmlNode root, HtmlNode selectedRadio) {
        if (selectedRadio == null) return;
        String groupName = selectedRadio.attrs.getOrDefault("name", "");
        if (root != null && !groupName.isEmpty()) {
            clearRadioGroupRecursive(root, groupName, selectedRadio);
        }
        updateAttribute(selectedRadio, "checked", "true", false);
    }

    private static void clearRadioGroupRecursive(HtmlNode current, String groupName, HtmlNode keepNode) {
        if (current != keepNode
                && current.is(io.github.bulixengine.core.dom.element.ElementRole.INPUT)
                && "radio".equalsIgnoreCase(current.attrs.getOrDefault("type", ""))
                && groupName.equals(current.attrs.get("name"))) {
            if (current.attrs.containsKey("checked")) {
                updateAttribute(current, "checked", null, true);
            }
        }
        for (HtmlNode child : current.children) {
            clearRadioGroupRecursive(child, groupName, keepNode);
        }
    }

    // --- innerHTML / outerHTML 操作系 ---

    public static void setInnerHTML(HtmlNode target, String html) {
        if (target == null) return;
        // template の中身は要素の子ではなく content の子
        HtmlNode container = target instanceof HtmlElement el && el.isTemplateElement() ? el.getContent() : target;
        if (container == null) return;
        HtmlNode parsedRoot = html == null || html.trim().isEmpty() ? null : parseFragment(target, html, target.tag);
        if (parsedRoot != null) TreeOps.ensureDepth(container, parsedRoot.children); // 断るなら今の子を残す（M6a-6）
        NodeBuild.clearChildren(container);
        if (parsedRoot != null) {
            for (HtmlNode child : parsedRoot.children) NodeBuild.appendChild(container, child);
        }
    }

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