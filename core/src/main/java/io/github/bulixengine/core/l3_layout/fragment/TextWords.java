package io.github.bulixengine.core.l3_layout.fragment;

import java.util.Arrays;

/**
 * 折り返す文字の節 1 つの、行の幅に依らない測定（BX-355）: 折り返しの機会・語の幅・1 行に並べた幅・使った書体の範囲。不変。
 *
 * <p>何が遅かったか: 幅だけが変わる整形（窓の大きさの変更）で、行の組み立ての 6 割が、前と同じ語の割り出しと幅の引き直しだった。どれも文字の箱
 * （文字・スタイル・組む軸）と書体だけで決まるので、鍵は {@code (BoxNode ==)} で、書体の表が替わればセッションごと捨てる
 * （{@link LayoutCache#words}）。値は箱を参照しない（弱参照の鍵を生かさない）。</p>
 *
 * <p>持つのは、行を組む側が 2 度目に組む節（{@link TextRun.Sink#keep}）のうち、空白と改行を畳み、折り返し、双方向の段も {@code ::first-line} の
 * スタイルも掛からないもの（{@link TextRun.Metrics#steady}）だけ。1 度しか組まない文書と、1 行に収まる節は、記憶も時間も増えない。</p>
 */
final class TextWords {
    /** 前後の空白を除いた区間を 1 行に並べた幅（{@code word-spacing} があれば NaN）。 */
    final float whole;
    /** 使った書体の、行に揃えるベースラインより上と下の範囲（要らなければ null。{@link TextRun.Metrics#extents}）。 */
    final float[] extents;
    /** 語ごとの、語の後ろの空白を含む終わり（折り返しの機会）と、空白を除いた幅。 */
    private final int[] breaks;
    private final float[] widths;

    private TextWords(float whole, float[] extents, int[] breaks, float[] widths) {
        this.whole = whole;
        this.extents = extents;
        this.breaks = breaks;
        this.widths = widths;
    }

    /** 書式 {@code r} の節の、前後の空白を除いた区間 {@code [from, to)} を測る。 */
    static TextWords of(TextRun.Metrics r, int from, int to, float whole, float[] extents) {
        int[] breaks = new int[Math.max(4, (to - from) / 5)];
        float[] widths = new float[breaks.length];
        int n = 0;
        for (int w = from; w < to; ) {
            int brk = r.nextBreak(w, to), core = TextRun.trimmed(r.box().text, w, brk);
            if (n == breaks.length) {
                breaks = Arrays.copyOf(breaks, n * 2);
                widths = Arrays.copyOf(widths, n * 2);
            }
            breaks[n] = brk;
            widths[n++] = core > w ? r.advance(w, core) : 0;
            w = brk;
        }
        return new TextWords(whole, extents, Arrays.copyOf(breaks, n), Arrays.copyOf(widths, n));
    }

    /** {@code i} 番目の語の後ろの折り返しの機会。 */
    int breakAt(int i) { return breaks[i]; }

    /** {@code i} 番目の語の幅。 */
    float width(int i) { return widths[i]; }
}
