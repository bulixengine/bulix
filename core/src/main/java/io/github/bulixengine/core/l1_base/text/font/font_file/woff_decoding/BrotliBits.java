package io.github.bulixengine.core.l1_base.text.font.font_file.woff_decoding;

import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.MalformedFontException;

/**
 * Brotli の入力のビットを下位から読む（RFC 7932 §1.5.1）。入力の終わりの後ろは 0 として先読みし、読み過ぎは {@link #checkEnd} で断る。
 */
final class BrotliBits {
    private final byte[] in;
    private final int end;
    private int pos;
    private long acc;
    private int count;
    /** 入力の終わりの後ろに補った 0 のバイト数。 */
    private int padded;

    BrotliBits(byte[] in, int off, int len) {
        this.in = in;
        this.pos = off;
        this.end = off + len;
    }

    private void fill() {
        while (count <= 56) {
            if (pos < end) {
                acc |= (in[pos] & 0xFFL) << count;
            } else if (++padded > 16) {
                throw new MalformedFontException("brotli: truncated stream");
            }
            pos++;
            count += 8;
        }
    }

    /** 次の {@code n}（≤ 24）ビットを読まずに見る。 */
    int peek(int n) {
        if (count < n) fill();
        return (int) (acc & ((1L << n) - 1));
    }

    void skip(int n) {
        if (count < n) fill();
        acc >>>= n;
        count -= n;
    }

    /** {@code n}（0〜24）ビットの整数。 */
    int bits(int n) {
        if (n == 0) return 0;
        if (count < n) fill();
        int v = (int) (acc & ((1L << n) - 1));
        acc >>>= n;
        count -= n;
        return v;
    }

    /** バイトの境目まで読み飛ばす。飛ばしたビットが 0 でなければ断る。 */
    void align() {
        int r = count & 7;
        if (r != 0 && bits(r) != 0) throw new MalformedFontException("brotli: non-zero padding");
    }

    /** バイトの境目から {@code n} バイトを {@code dst} へ写す（{@link #align} の後）。 */
    void copyBytes(byte[] dst, int at, int n) {
        while (n > 0 && count >= 8) {
            dst[at++] = (byte) bits(8);
            n--;
        }
        if (n == 0) return;
        // 先読みは空。入力から直に写す
        if (pos + n > end) throw new MalformedFontException("brotli: truncated stream");
        System.arraycopy(in, pos, dst, at, n);
        pos += n;
    }

    /** バイトの境目から {@code n} バイトを読み飛ばす（{@link #align} の後）。 */
    void skipBytes(int n) {
        while (n > 0 && count >= 8) {
            bits(8);
            n--;
        }
        if (n == 0) return;
        if (pos + n > end) throw new MalformedFontException("brotli: truncated stream");
        pos += n;
    }

    /** 入力の終わりを越えて読んでいないこと。 */
    void checkEnd() {
        if (pos - count / 8 > end) throw new MalformedFontException("brotli: truncated stream");
    }
}
