package io.github.bulixengine.core.l1_base.text.font.opentype_shaping;

/**
 * 字形の集合の要約（HarfBuzz の set digest と同じ形。BX-336）: 字形の番号を 0・4・9 ビット右へずらした下位 6 ビットの印 3 つ
 * （{@code long} 3 語）。集合に無い字形を「無い」と言い当てることが多く、集合にある字形を「無い」とは言わない（偽の陰性が無い）。
 * {@link OtLayout} が lookup ごとに、位置の最初の字として当たりうる字形（副表の最初の Coverage の和）を表の読み込みで 1 度だけ
 * 要約し、成形は要約に無い字で副表の二分探索と GDEF の引きを飛ばす。要約は書体の表だけで決まる不変の値で、記憶ではない。
 *
 * <p>形は 1 つの {@code long[]} に 3 語ずつ並べる（lookup ごとに実例を作らない）。</p>
 */
final class GlyphDigest {
    /** 1 つの要約の語の数。 */
    static final int WORDS = 3;
    private static final int S1 = 4, S2 = 9;

    private GlyphDigest() { }

    /** 位置 {@code at} の要約を全ての字形を含むものにする（読めない表・知らない形式）。 */
    static void addAll(long[] d, int at) {
        d[at] = d[at + 1] = d[at + 2] = -1L;
    }

    /** 字形 {@code lo}〜{@code hi}（両端を含む）を足す。 */
    static void addRange(long[] d, int at, int lo, int hi) {
        if (hi < lo) return;
        d[at] |= bits(lo, hi, 0);
        d[at + 1] |= bits(lo, hi, S1);
        d[at + 2] |= bits(lo, hi, S2);
    }

    /** 要約が字形 {@code g} を含みうるか（偽なら集合に無い）。 */
    static boolean mayHave(long[] d, int at, int g) {
        return (d[at] >>> (g & 63) & 1L) != 0
                && (d[at + 1] >>> ((g >>> S1) & 63) & 1L) != 0
                && (d[at + 2] >>> ((g >>> S2) & 63) & 1L) != 0;
    }

    /** {@code [lo, hi]} を {@code shift} ずらした下位 6 ビットの印（64 を回り込む）。 */
    private static long bits(int lo, int hi, int shift) {
        int a = lo >>> shift, b = hi >>> shift;
        if (b - a >= 63) return -1L;
        int ma = a & 63, mb = b & 63;
        return ma <= mb ? between(ma, mb) : between(ma, 63) | between(0, mb);
    }

    /** 印 {@code a}〜{@code b}（両端を含む）。 */
    private static long between(int a, int b) {
        return (-1L >>> (63 - b)) & (-1L << a);
    }
}
