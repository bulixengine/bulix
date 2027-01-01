package io.github.bulixengine.core.l2_document.dom.document_object;

import io.github.bulixengine.api.cssom.CSSStyleDeclaration;
import io.github.bulixengine.api.dom.Element;
import org.jetbrains.annotations.Nullable;

/**
 * {@code getComputedStyle(element)} の戻り（CSSOM §9: 要素の算出値の、生きた読み取り専用の宣言の塊）。要素と文書だけを持ち、読むたびに
 * その時点の算出値（未反映の変更を解いた値。決定 DP）を引く。前は取った時点の写しを返し、後の変更（インラインのスタイル・クラス・配置）が
 * 見えなかった（BX-361C の WPT {@code css/cssom/getComputedStyle-live.html} で見つけた）。書き込みは写しと同じく
 * {@code NoModificationAllowedError}。
 */
final class LiveComputedStyle implements CSSStyleDeclaration {

    private final HtmlDocument document;
    private final Element element;

    LiveComputedStyle(HtmlDocument document, Element element) {
        this.document = document;
        this.element = element;
    }

    /** 今の算出値の宣言（読むたびに引く。値を持ち越さない）。 */
    private CSSStyleDeclaration now() {
        return document.computedStyle(element);
    }

    @Override public String getCssText() { return now().getCssText(); }

    @Override public void setCssText(String cssText) { now().setCssText(cssText); }

    @Override public int getLength() { return now().getLength(); }

    @Override public String item(int index) { return now().item(index); }

    @Override public String getPropertyValue(String property) { return now().getPropertyValue(property); }

    @Override public String getPropertyPriority(String property) { return now().getPropertyPriority(property); }

    @Override
    public void setProperty(String property, @Nullable String value, @Nullable String priority) {
        now().setProperty(property, value, priority);
    }

    @Override public String removeProperty(String property) { return now().removeProperty(property); }
}
