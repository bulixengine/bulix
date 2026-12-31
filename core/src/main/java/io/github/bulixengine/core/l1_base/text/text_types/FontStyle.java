package io.github.bulixengine.core.l1_base.text.text_types;

import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;

/**
 * 1 回の測定を決める書体の指定。
 *
 * {@code weight} は {@code font-weight} の数値（100〜900）。書体の照合（CSS Fonts 4 §5.2）が
 * Semibold（600）などの中間の太さを選ぶのに使う。{@code bold} は太字を合成する書体（ビットマップ）向けの
 * 「600 以上か」で、weight から決まる。{@code kerning} は {@code font-kerning} が none でないこと。{@code stretch} は
 * {@code font-stretch} の百分率（100 が通常幅。照合が幅の違う面を選ぶのに使う。BX-308 ③）。
 */
public record FontStyle(float fontSizePx, boolean bold, boolean italic, float letterSpacingPx, int weight, boolean kerning, float stretch,
                        String features) {

    /** {@code features} に {@code kern=0} があれば詰めない（{@code font-kerning: none}・{@code font-feature-settings: "kern" 0}）。 */
    public FontStyle {
        if (FontFeatures.has(features, "kern=0")) kerning = false;
    }

    /** 既定の機能（{@code font-variant-ligatures: normal}・{@code font-feature-settings: normal}）。 */
    public FontStyle(float fontSizePx, boolean bold, boolean italic, float letterSpacingPx, int weight, boolean kerning, float stretch) {
        this(fontSizePx, bold, italic, letterSpacingPx, weight, kerning, stretch, null);
    }

    public static final int NORMAL_WEIGHT = 400;
    public static final int BOLD_WEIGHT = 700;

    public static final FontStyle DEFAULT = new FontStyle(16.0f, false, false, 0.0f);

    /** 太さを「通常 / 太字」だけで指定する。太字は 700。 */
    public FontStyle(float fontSizePx, boolean bold, boolean italic, float letterSpacingPx) {
        this(fontSizePx, bold, italic, letterSpacingPx, bold ? BOLD_WEIGHT : NORMAL_WEIGHT, true);
    }

    public FontStyle(float fontSizePx, boolean bold, boolean italic, float letterSpacingPx, int weight) {
        this(fontSizePx, bold, italic, letterSpacingPx, weight, true);
    }

    /** 通常幅（{@code font-stretch: normal}）。 */
    public FontStyle(float fontSizePx, boolean bold, boolean italic, float letterSpacingPx, int weight, boolean kerning) {
        this(fontSizePx, bold, italic, letterSpacingPx, weight, kerning, NORMAL_STRETCH);
    }

    public static final float NORMAL_STRETCH = 100f;

    public FontStyle withSize(float px) {
        return new FontStyle(px, bold, italic, letterSpacingPx, weight, kerning, stretch, features);
    }

    /**
     * {@code font-weight} の語（{@code normal}・{@code bold}）と数（1〜1000 へ丸める）の太さ。{@code @font-face} の記述子の範囲（{@code 100 900}）は
     * 下限。空・読めない値は 400。親の太さに依る語（{@code bolder}・{@code lighter}）は {@code core.l2_document.css.property_values.text_and_font.FontValues} が先に数にする。
     */
    public static int weight(String value) {
        int i = 0, end = value.length();
        while (i < end && value.charAt(i) <= ' ') i++;
        if (value.regionMatches(true, i, "bold", 0, 4)) return BOLD_WEIGHT;
        int start = i, n = 0;
        while (i < end && value.charAt(i) >= '0' && value.charAt(i) <= '9') {
            n = Math.min(n * 10 + value.charAt(i++) - '0', 10_000); // 長い数字の並びで溢れない
        }
        return i == start ? NORMAL_WEIGHT : Math.clamp(n, 1, 1000);
    }

    /**
     * {@code font-stretch}（{@code font-width}）の値を百分率に（CSS Fonts 4 §2.3 の語の表。解けない値は 100）。
     * {@code @font-face} の記述子の範囲（{@code 75% 125%}）は最初の値。
     */
    public static float stretchPercent(String value) {
        if (value == null) return NORMAL_STRETCH;
        String v = value.trim().toLowerCase(java.util.Locale.ROOT);
        int sp = v.indexOf(' ');
        if (sp > 0) v = v.substring(0, sp);
        return switch (v) {
            case "ultra-condensed" -> 50f;
            case "extra-condensed" -> 62.5f;
            case "condensed" -> 75f;
            case "semi-condensed" -> 87.5f;
            case "semi-expanded" -> 112.5f;
            case "expanded" -> 125f;
            case "extra-expanded" -> 150f;
            case "ultra-expanded" -> 200f;
            default -> {
                float f = (float) CssUnits.percent(v);
                yield f >= 0 && Float.isFinite(f) ? f : NORMAL_STRETCH;
            }
        };
    }
}
