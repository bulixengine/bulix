package io.github.bulixengine.core.l1_base.text.text_types;

/**
 * 双方向の書式文字（LRM・RLM・ALM・LRE/RLE/PDF/LRO/RLO・LRI/RLI/FSI/PDI）。描かず幅も持たず、並べ替え（{@code BidiText}）の
 * 入力にだけ使う（CSS Text 3 §4.1.1、BX-308）。書体の幅の計算と描画も同じ判定で飛ばす。
 */
public final class BidiFormat {
    private BidiFormat() { }

    /** 双方向の書式文字か。 */
    public static boolean is(int cp) {
        return cp == 0x200E || cp == 0x200F || cp == 0x061C || (cp >= 0x202A && cp <= 0x202E) || (cp >= 0x2066 && cp <= 0x2069);
    }

    /** 双方向の書式文字を含むか。 */
    public static boolean has(String text) {
        if (text == null) return false;
        for (int i = 0, n = text.length(); i < n; i++) {
            char c = text.charAt(i);
            if (c >= 0x061C && is(c)) return true;
        }
        return false;
    }

    /** 双方向の書式文字を除いた文字列。 */
    public static String strip(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0, n = text.length(); i < n; i++) {
            char c = text.charAt(i);
            if (!is(c)) sb.append(c);
        }
        return sb.toString();
    }
}
