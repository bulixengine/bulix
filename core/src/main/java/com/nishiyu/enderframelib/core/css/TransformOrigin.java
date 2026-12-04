package com.nishiyu.enderframelib.core.css;

import java.util.List;
import java.util.Locale;

/**
 * {@code transform-origin} の値を、箱の幅・高さに対する割合 {@code {x, y}} にする（CSS Transforms 1 §6）。キーワード・割合・長さ
 * （{@code 0} / {@code px} / {@code em} / {@code rem}）を読み、3 つ目の値（z）は読まない（2D の変形だけを描く）。
 * キーワードは自分の軸に付く: 1 語の {@code top}・{@code bottom} は縦で横は {@code center}、2 語は縦のキーワードが先でも（{@code top left}）
 * 横・縦に読む。以前は 1 語目を常に横として読み、{@code transform-origin: top} の箱が中心から縮んでいた。
 */
public final class TransformOrigin {
    private TransformOrigin() {}

    /** 割合 {@code {x, y}}。{@code null}・空は中心。 */
    public static float[] fractions(String value, float width, float height, float fontPx, float rootFontPx) {
        float[] o = {0.5f, 0.5f};
        if (value == null) return o;
        List<String> parts = CssSyntax.words(value.toLowerCase(Locale.ROOT));
        if (parts.isEmpty()) return o;
        String a = parts.get(0);
        if (parts.size() == 1) {
            if (vertical(a)) o[1] = fraction(a, height, fontPx, rootFontPx);
            else o[0] = fraction(a, width, fontPx, rootFontPx);
            return o;
        }
        String b = parts.get(1);
        if (vertical(a) || horizontal(b)) { // 縦・横の順に書かれた 2 語（top left・center left）
            String t = a;
            a = b;
            b = t;
        }
        o[0] = fraction(a, width, fontPx, rootFontPx);
        o[1] = fraction(b, height, fontPx, rootFontPx);
        return o;
    }

    private static boolean vertical(String p) {
        return "top".equals(p) || "bottom".equals(p);
    }

    private static boolean horizontal(String p) {
        return "left".equals(p) || "right".equals(p);
    }

    /** 1 語を、その軸の寸法 {@code size} に対する割合にする。読めない語は中心。 */
    private static float fraction(String p, float size, float fontPx, float rootFontPx) {
        float length = Float.NaN;
        if ("0".equals(p)) length = 0f;
        else if (p.endsWith("rem")) length = number(p, 3) * rootFontPx;
        else if (p.endsWith("em")) length = number(p, 2) * fontPx;
        else if (p.endsWith("px")) length = number(p, 2);
        if (!Float.isNaN(length)) return size > 0 ? length / size : 0f;
        return switch (p) {
            case "left", "top" -> 0f;
            case "right", "bottom" -> 1f;
            case "center" -> 0.5f;
            default -> {
                float pct = p.endsWith("%") ? number(p, 1) : Float.NaN;
                yield Float.isNaN(pct) ? 0.5f : pct / 100f;
            }
        };
    }

    private static float number(String p, int unitLength) {
        try {
            return Float.parseFloat(p.substring(0, p.length() - unitLength));
        } catch (NumberFormatException e) {
            return Float.NaN;
        }
    }
}
