package io.github.bulixengine.core.l1_base.text.font.opentype_shaping;

import java.util.Arrays;

/**
 * 字形の番号の厳密な集合を作る作業域（BX-336）: 範囲を足して、字形の番号のビットの不変の {@code long[]} にする（最大の番号まで。
 * 字形の番号は 16 ビットなので最大 8 KB）。全ての字形を含む集合は null で表す（読めない表・知らない形式を足したとき）。
 * 書体の表を読むときだけ使い、出来上がった配列は書き換えない。
 */
public final class GlyphSet implements OtLayout.RangeSink {
    private long[] bits = new long[0];
    private boolean all;

    @Override
    public void add(int lo, int hi) {
        if (all || hi < lo) return;
        if ((hi >>> 6) >= bits.length) bits = Arrays.copyOf(bits, Math.max((hi >>> 6) + 1, bits.length * 2));
        for (int g = lo; g <= hi; g++) bits[g >>> 6] |= 1L << g;
    }

    /** 集合 {@code set}（{@link #build} の値。null は全ての字形）の字形を足す。 */
    public void add(long[] set) {
        if (set == null) {
            all = true;
            return;
        }
        if (all) return;
        if (set.length > bits.length) bits = Arrays.copyOf(bits, set.length);
        for (int w = 0; w < set.length; w++) bits[w] |= set[w];
    }

    /** 全ての字形を含む集合にする。 */
    public void addAll() {
        all = true;
    }

    /** 出来上がった集合（全ての字形なら null）。 */
    public long[] build() {
        if (all) return null;
        int n = bits.length;
        while (n > 0 && bits[n - 1] == 0) n--;
        return n == bits.length ? bits : Arrays.copyOf(bits, n);
    }

    /** 集合 {@code set}（{@link #build} の値。null は全ての字形）が字形 {@code g} を含むか。 */
    public static boolean has(long[] set, int g) {
        if (set == null) return true;
        int w = g >>> 6;
        return w < set.length && (set[w] >>> g & 1L) != 0;
    }
}
