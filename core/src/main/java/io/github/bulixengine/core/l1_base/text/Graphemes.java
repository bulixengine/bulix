package io.github.bulixengine.core.l1_base.text;

import java.text.BreakIterator;

/**
 * 書記素クラスタ（UAX #29 の拡張書記素クラスタ）の境目（BX-308 ②）。{@code overflow-wrap}・{@code word-break: break-word} が語の中で割る位置と、
 * ハイフンの前で割る位置は、サロゲートの対・結合文字・ZWJ でつないだ絵文字・国旗の対・ハングルの字母を割らない。
 *
 * <p>判定は JDK の {@link BreakIterator#getCharacterInstance()}（JDK 20 から UAX #29 の拡張書記素クラスタ）。呼び出しごとに作る局所の値で、
 * プロセスで共有する状態を持たない。</p>
 */
public final class Graphemes {
    private Graphemes() { }

    /** {@code t} の {@code [from, to)} の中の書記素クラスタの境目（{@code from} より後ろ・{@code to} を含む。昇順）。 */
    public static int[] boundaries(String t, int from, int to) {
        if (to <= from) return new int[0];
        if (simple(t, from, to)) { // 結合の起きない字だけ（ほとんどの英数字）: 1 字ずつ
            int[] out = new int[to - from];
            for (int i = 0; i < out.length; i++) out[i] = from + i + 1;
            return out;
        }
        BreakIterator it = BreakIterator.getCharacterInstance();
        it.setText(t.substring(from, to));
        int[] out = new int[Math.max(1, to - from)];
        int n = 0;
        for (int b = it.next(); b != BreakIterator.DONE; b = it.next()) out[n++] = from + b;
        return java.util.Arrays.copyOf(out, n);
    }

    /** {@code t} の {@code at}（境目）から始まる書記素クラスタの終わり（{@code to} まで）。 */
    public static int next(String t, int at, int to) {
        if (at >= to) return to;
        int cp = t.codePointAt(at);
        int n = at + Character.charCount(cp);
        if (n >= to || (cp < 0x300 && t.charAt(n) < 0x300 && cp != '\r')) return n; // 基本の字が続く: 次の字の前は必ず境目
        int[] b = boundaries(t, at, to);
        return b.length == 0 ? to : b[0];
    }

    /**
     * 要素の境目の後ろの最初の字 {@code cp} が、前の字の書記素クラスタに続くか（結合文字・ZWJ・異体字の選択子・肌の色の修飾子。前の字を見ない
     * 近似で、境目をまたぐ絵文字の ZWJ 連結は割れる側に倒す）。
     */
    public static boolean continuesCluster(int cp) {
        int type = Character.getType(cp);
        return type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK || type == Character.COMBINING_SPACING_MARK
                || cp == 0x200D || cp == 0x200C || (cp >= 0xFE00 && cp <= 0xFE0F) || (cp >= 0x1F3FB && cp <= 0x1F3FF)
                || (cp >= 0xE0020 && cp <= 0xE007F);
    }

    /** 境目が 1 字ごとに決まる字（U+0300 より前の字で、CR を含まない）だけか。 */
    private static boolean simple(String t, int from, int to) {
        for (int i = from; i < to; i++) {
            char c = t.charAt(i);
            if (c >= 0x300 || c == '\r') return false;
        }
        return true;
    }
}
