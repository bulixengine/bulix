package io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts;

/**
 * 折り返す文字の節 1 つの、行の幅に依らない測定（BX-355）: 折り返しの機会・語の幅・1 行に並べた幅・使った書体の範囲。不変。
 *
 * <p>何が遅かったか: 幅だけが変わる整形（窓の大きさの変更）で、行の組み立ての 6 割が、前と同じ語の割り出しと幅の引き直しだった。どれも文字の箱
 * （文字・スタイル・組む軸）と書体だけで決まるので、鍵は {@code (BoxNode ==)} で、書体の表が替わればセッションごと捨てる
 * （{@code LayoutCache#words}）。値は箱を参照しない（弱参照の鍵を生かさない）。</p>
 *
 * <p>持つのは、行を組む側が 2 度目に組む節（{@code TextRun.Sink#keep}）のうち、空白と改行を畳み、折り返し、双方向の段も {@code ::first-line} の
 * スタイルも掛からないもの（{@code TextRun.Metrics#steady}）だけ。1 度しか組まない文書と、1 行に収まる節は、記憶も時間も増えない。</p>
 */
public final class TextWords {
    /** 前後の空白を除いた区間を 1 行に並べた幅（{@code word-spacing} があれば NaN）。 */
    public final float whole;
    /** 使った書体の、行に揃えるベースラインより上と下の範囲（要らなければ null。{@code TextRun.Metrics#extents}）。 */
    public final float[] extents;
    /** 語ごとの、語の後ろの空白を含む終わり（折り返しの機会）と、空白を除いた幅。 */
    private final int[] breaks;
    private final float[] widths;

    public TextWords(float whole, float[] extents, int[] breaks, float[] widths) {
        this.whole = whole;
        this.extents = extents;
        this.breaks = breaks;
        this.widths = widths;
    }

    /** {@code i} 番目の語の後ろの折り返しの機会。 */
    public int breakAt(int i) { return breaks[i]; }

    /** {@code i} 番目の語の幅。 */
    public float width(int i) { return widths[i]; }
}
