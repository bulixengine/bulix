package io.github.bulixengine.core.l2_document.css.selector_matching;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * 要素の言語（{@code lang} と {@code xml:lang}）の唯一の決定元（BX-361H）。
 *
 * <p>{@code lang} を優先し、無ければ {@code xml:lang} を見る。空文字（{@code ""}）は「不明」の明示として非 null の空文字を返し、
 * 祖先の言語を打ち消す。どちらも持たない要素は null（親から継承、根まで無ければホストの地域設定）。CSS プロパティにはしない（決定 CH）。</p>
 */
public final class ElementLanguage {
    private ElementLanguage() {}

    /**
     * 要素自身が宣言した言語（小文字・前後の空白を除く）。{@code lang} / {@code xml:lang} がどちらも無ければ null、
     * 空文字や空白だけの宣言は {@code ""}（不明の明示）。
     */
    @Nullable
    public static String own(@Nullable HtmlNode node) {
        if (node == null || node.nodeType != NodeType.ELEMENT) return null;
        String lang = node.getAttribute("lang");
        if (lang == null) lang = node.getAttribute("xml:lang");
        return lang == null ? null : lang.trim().toLowerCase(Locale.ROOT);
    }

    /** 自分か最も近い祖先の言語（{@code :lang()} 用）。無ければ {@code ""}。 */
    public static String of(@Nullable HtmlNode node) {
        for (HtmlNode cur = node; cur != null; cur = cur.parent()) {
            String lang = own(cur);
            if (lang != null) return lang;
        }
        return "";
    }
}
