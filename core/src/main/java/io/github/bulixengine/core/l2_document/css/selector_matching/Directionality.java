package io.github.bulixengine.core.l2_document.css.selector_matching;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * 要素の向き（HTML §3.2.6.4 directionality）。{@code dir} が ltr・rtl ならそれ、{@code auto}（と {@code dir} の無い {@code bdi}）は
 * 中身の最初の強い向きの文字で決め（文字の欄は値、ほかは子孫の文字。{@code bdi}・{@code script}・{@code style}・{@code textarea} と、
 * 有効な {@code dir} を持つ子孫の中は読まない。強い文字が無ければ ltr）、どれでもなければ親の向き（根は ltr）。{@code :dir()} と UA の
 * {@code [dir]:dir(rtl) { direction: rtl }}（§15.3.6）がこれを読む（BX-361D。以前は {@code auto} が {@code direction} に効かなかった）。
 */
public final class Directionality {
    private Directionality() {}

    /** 要素 {@code node} の向き（{@code "ltr"} か {@code "rtl"}）。 */
    public static String of(HtmlNode node) {
        for (HtmlNode cur = node; cur != null; cur = cur.parent()) {
            String dir = validDir(cur);
            if (dir != null) return dir.equals("auto") ? fromContent(cur) : dir;
            if ("bdi".equals(cur.tag)) return fromContent(cur);
        }
        return "ltr";
    }

    /**
     * 中身の文字が変わった節 {@code changed} の向きを中身で決める最も近い要素（{@code dir=auto} か {@code dir} の無い {@code bdi}）。
     * それより近くに向きを固定する {@code dir} があれば null（中身の変化は向きに届かない）。
     */
    @Nullable
    public static HtmlNode autoRoot(HtmlNode changed) {
        for (HtmlNode cur = changed; cur != null; cur = cur.parent()) {
            if (cur.nodeType != NodeType.ELEMENT) continue;
            String dir = validDir(cur);
            if (dir != null) return dir.equals("auto") ? cur : null;
            if ("bdi".equals(cur.tag)) return cur;
            if (skipsContent(cur) && cur != changed) return null;
        }
        return null;
    }

    @Nullable
    private static String validDir(HtmlNode n) {
        String dir = n.getAttribute("dir");
        if (dir == null) return null;
        String d = dir.trim().toLowerCase(Locale.ROOT);
        return d.equals("ltr") || d.equals("rtl") || d.equals("auto") ? d : null;
    }

    private static String fromContent(HtmlNode el) {
        if (el.is(ElementRole.TEXTAREA) || el.is(ElementRole.INPUT)) {
            String strong = strong(el.getAttributeOr("value", ""));
            return strong != null ? strong : "ltr";
        }
        String strong = fromDescendants(el);
        return strong != null ? strong : "ltr";
    }

    @Nullable
    private static String fromDescendants(HtmlNode el) {
        for (HtmlNode child : el.children()) {
            if (child.nodeType == NodeType.TEXT) {
                String s = strong(child.getTextContent());
                if (s != null) return s;
            } else if (child.nodeType == NodeType.ELEMENT && !skipsContent(child) && validDir(child) == null && !"bdi".equals(child.tag)) {
                String s = fromDescendants(child);
                if (s != null) return s;
            }
        }
        return null;
    }

    private static boolean skipsContent(HtmlNode n) {
        return switch (n.tag) {
            case "script", "style", "textarea" -> true;
            default -> false;
        };
    }

    @Nullable
    private static String strong(@Nullable String text) {
        if (text == null) return null;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            byte type = Character.getDirectionality(cp);
            if (type == Character.DIRECTIONALITY_RIGHT_TO_LEFT || type == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC) return "rtl";
            if (type == Character.DIRECTIONALITY_LEFT_TO_RIGHT) return "ltr";
            i += Character.charCount(cp);
        }
        return null;
    }
}
