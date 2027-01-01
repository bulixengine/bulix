package io.github.bulixengine.core.l2_document.dom.dom_types;

import io.github.bulixengine.core.l1_base.text.Graphemes;

import java.util.Arrays;

/**
 * 値を伏せる欄（{@code ElementDefinition#secret}）に見えている文字（BX-410）: 値の書記素 1 つを、伏せ字 {@link #MARK} 1 つに替えたもの（Chrome と同じ。
 * {@code chrome_comparison/controls/chrome-password.txt}）。描く文字・キャレット・選択・点の当たりは、全てこの文字の上で決め、値の中の位置と写し合う。
 */
public final class MaskedText {
    /** 伏せ字（Chrome の {@code -webkit-text-security: disc}）。 */
    public static final String MARK = "\u2022";

    /** 伏せ字ごとの、値の中の終わり。 */
    private final int[] ends;

    private MaskedText(int[] ends) {
        this.ends = ends;
    }

    /** 値 {@code value} の見え方。 */
    public static MaskedText of(String value) {
        return new MaskedText(Graphemes.boundaries(value, 0, value.length()));
    }

    /** 見えている文字列。 */
    public String text() {
        return MARK.repeat(ends.length);
    }

    /** 値の位置 {@code index} の、伏せ字の中の位置（書記素の途中は、その終わり）。 */
    public int shown(int index) {
        if (index <= 0) return 0;
        int at = Arrays.binarySearch(ends, index);
        return at >= 0 ? at + 1 : Math.min(-at, ends.length);
    }

    /** 伏せ字の位置 {@code shown} の、値の中の位置（範囲の外は端に収める）。 */
    public int index(int shown) {
        return shown <= 0 || ends.length == 0 ? 0 : ends[Math.min(shown, ends.length) - 1];
    }
}
