package io.github.bulixengine.core.l2_document.css.style_derivation;

import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;

/**
 * {@code text-decoration} の算出値の解釈（L2）。描画層（L4）は文字列を読まず、この型が返す真偽だけを受け取る
 * （{@code -webkit-text-stroke-width}〈BX-330 ④ で型付きの {@code LineWidth} にした〉と同じ集約。{@code text-decoration} を型付きの値へ移す BX-323 ① までの橋）。
 */
public final class TextDecorations {

    private TextDecorations() {
    }

    /** 下線の線を引くか。 */
    public static boolean underline(ComputedStyle style) {
        String v = style.typed().inheritedPaint.textDecoration;
        return v != null && v.contains("underline");
    }

    /** 取り消し線を引くか。 */
    public static boolean lineThrough(ComputedStyle style) {
        String v = style.typed().inheritedPaint.textDecoration;
        return v != null && v.contains("line-through");
    }
}
