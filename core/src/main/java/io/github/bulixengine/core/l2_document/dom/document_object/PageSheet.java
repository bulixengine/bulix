package io.github.bulixengine.core.l2_document.dom.document_object;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.jetbrains.annotations.Nullable;

/**
 * 文書の CSS 1 枚（BX-409）。文書はこれを文書順の並びで持ち（{@link HtmlDocument#pageSheets}）、描く側が 1 枚ずつ解析して順に重ねる。
 *
 * @param owner 持ち主の要素（{@code <style>}・{@code <link>}）。Java からの CSS は null
 * @param name  頁から見た CSS の名前（{@code <link>} の {@code href}）。中の相対の名前はここから数える。ほかは null（頁から数える）
 * @param media 持ち主の {@code media} 属性。無い・空・{@code all} なら null
 * @param text  CSS の字句（CSSOM で規則を変えたシートは、その規則）
 */
public record PageSheet(@Nullable HtmlNode owner, @Nullable String name, @Nullable String media, String text) {

    /** 持ち主の無い、頁から数える CSS。 */
    public static PageSheet of(String text) {
        return new PageSheet(null, null, null, text);
    }

    /** 持ち主を問わず、解析と重ね方が同じ CSS か。 */
    public boolean sameCss(PageSheet other) {
        return java.util.Objects.equals(name, other.name) && java.util.Objects.equals(media, other.media) && text.equals(other.text);
    }
}
