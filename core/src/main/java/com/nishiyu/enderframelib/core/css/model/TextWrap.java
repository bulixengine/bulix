package com.nishiyu.enderframelib.core.css.model;

import java.util.Locale;

/**
 * {@code text-wrap} の算出値（CSS Text 4 §6.1: {@code [ wrap | nowrap ] || [ auto | balance | stable | pretty | avoid-orphans ]}。M8-8 ④）。
 * 折り返すかと、行の揃え方（{@code text-wrap-style} と同じ語）の組。
 *
 * <p>何が壊れていたか: 以前は文字列のまま持ち、レイアウトがインラインの段落を組むたびに小文字にして {@code contains("balance")} で
 * 見ていた（決定 DB。§1.5 ⑧）。語はスタイルを組むときに 1 回だけ読む。</p>
 *
 * @param text   算出値の書き方（{@link #cssText()}）
 * @param nowrap {@code nowrap} を書いた
 * @param style  行の揃え方（書かなければ {@link PropertyKeywords.TextWrapStyle#AUTO}）
 */
public record TextWrap(String text, boolean nowrap, PropertyKeywords.TextWrapStyle style) {

    /** 字句を読む。知らない語・同じ組の語の重なりは null（初期値の {@code wrap}）。 */
    public static TextWrap parse(String value) {
        if (value == null) return null;
        String text = value.trim();
        Boolean nowrap = null;
        PropertyKeywords.TextWrapStyle style = null;
        for (String w : text.toLowerCase(Locale.ROOT).split("\\s+")) {
            if (w.isEmpty()) continue;
            switch (w) {
                case "wrap", "nowrap" -> {
                    if (nowrap != null) return null;
                    nowrap = w.equals("nowrap");
                }
                default -> {
                    PropertyKeywords.TextWrapStyle s = CssKeywords.parse(PropertyKeywords.TextWrapStyle.class, w);
                    if (s == null || style != null) return null;
                    style = s;
                }
            }
        }
        if (nowrap == null && style == null) return null;
        return new TextWrap(text, nowrap != null && nowrap, style != null ? style : PropertyKeywords.TextWrapStyle.AUTO);
    }

    /** 行の長さを揃える（{@code balance}）。 */
    public boolean balanced() {
        return style == PropertyKeywords.TextWrapStyle.BALANCE;
    }

    /** 算出値の書き方（宣言の書き方のまま）。 */
    public String cssText() {
        return text;
    }
}
