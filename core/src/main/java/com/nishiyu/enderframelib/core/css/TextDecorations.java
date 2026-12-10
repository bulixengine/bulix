package com.nishiyu.enderframelib.core.css;

/**
 * {@code text-decoration} の算出値の解釈（L3）。描画層（L5）は文字列を読まず、この型が返す真偽だけを受け取る
 * （{@code -webkit-text-stroke-width}〈M8-8 ④ で型付きの {@link LineWidth} にした〉と同じ集約。{@code text-decoration} を型付きの値へ移す M9-3 ① までの橋）。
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
