package io.github.bulixengine.core.l1_base.text.font.font_file.woff_decoding;

import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.MalformedFontException;

/**
 * Brotli の正準の前置符号（RFC 7932 §3.2）。符号の長さの並びから作り、頭の 8 ビットまでの符号は表を 1 度引いて、長い符号は 1 ビットずつ
 * 長さごとの数を数えて読む（符号は上位のビットから詰める）。字が 1 つだけの符号はビットを読まない。
 */
final class BrotliPrefix {
    static final int MAX_LENGTH = 15;
    private static final int ROOT = 8;

    /** 字が 1 つだけなら、その字（それ以外は -1）。 */
    private final int single;
    /** 長さごとの符号の数。 */
    private final int[] count;
    /** 長さ・字の順に並べた字。 */
    private final int[] symbols;
    /** 頭の {@link #ROOT} ビット（読んだ順）→ 字 << 4 | 長さ。0 は長い符号。 */
    private final short[] root;

    private BrotliPrefix(int single, int[] count, int[] symbols, short[] root) {
        this.single = single;
        this.count = count;
        this.symbols = symbols;
        this.root = root;
    }

    static BrotliPrefix single(int symbol) {
        return new BrotliPrefix(symbol, null, null, null);
    }

    /** 字ごとの符号の長さ（0 は使わない字）から作る。符号の空きが 0 でなければ {@link MalformedFontException}。 */
    static BrotliPrefix of(int[] lengths, int n) {
        int[] count = new int[MAX_LENGTH + 1];
        int used = 0;
        int last = -1;
        for (int s = 0; s < n; s++) {
            int len = lengths[s];
            if (len == 0) continue;
            count[len]++;
            used++;
            last = s;
        }
        if (used == 1) return single(last);
        int space = 1 << MAX_LENGTH;
        for (int len = 1; len <= MAX_LENGTH; len++) space -= count[len] << (MAX_LENGTH - len);
        if (used == 0 || space != 0) throw new MalformedFontException("brotli: bad prefix code");
        int[] offs = new int[MAX_LENGTH + 2];
        for (int len = 1; len <= MAX_LENGTH; len++) offs[len + 1] = offs[len] + count[len];
        int[] symbols = new int[used];
        for (int s = 0; s < n; s++) if (lengths[s] != 0) symbols[offs[lengths[s]]++] = s;
        short[] root = new short[1 << ROOT];
        int code = 0;
        int k = 0;
        for (int len = 1; len <= ROOT; len++) {
            for (int i = 0; i < count[len]; i++, k++, code++) {
                int rev = Integer.reverse(code) >>> (32 - len);
                short e = (short) (symbols[k] << 4 | len);
                for (int j = rev; j < 1 << ROOT; j += 1 << len) root[j] = e;
            }
            code <<= 1;
        }
        return new BrotliPrefix(-1, count, symbols, root);
    }

    /** 1 字を読む。 */
    int read(BrotliBits in) {
        if (single >= 0) return single;
        int e = root[in.peek(ROOT)];
        if (e != 0) {
            in.skip(e & 15);
            return e >>> 4;
        }
        int code = 0;
        int first = 0;
        int index = 0;
        for (int len = 1; len <= MAX_LENGTH; len++) {
            code |= in.bits(1);
            int c = count[len];
            if (code - c < first) return symbols[index + (code - first)];
            index += c;
            first = (first + c) << 1;
            code <<= 1;
        }
        throw new MalformedFontException("brotli: bad code");
    }

    /** 符号の長さを表す符号の並びの順（§3.5）。 */
    private static final int[] CODE_LENGTH_ORDER = {1, 2, 3, 4, 0, 5, 17, 6, 16, 7, 8, 9, 10, 11, 12, 13, 14, 15};
    /** 符号の長さの符号（長さ 0〜5 を 2〜4 ビットで。§3.5 の表）。 */
    private static final BrotliPrefix CODE_LENGTH_CODE = of(new int[]{2, 4, 3, 2, 2, 4}, 6);

    /** 字の数 {@code alphabet} の前置符号を読む（§3.4・§3.5）。 */
    static BrotliPrefix read(BrotliBits in, int alphabet) {
        int hskip = in.bits(2);
        int[] lengths = new int[alphabet];
        if (hskip == 1) {
            int nsym = in.bits(2) + 1;
            int abits = 32 - Integer.numberOfLeadingZeros(alphabet - 1);
            int[] syms = new int[nsym];
            for (int i = 0; i < nsym; i++) {
                int s = in.bits(abits);
                if (s >= alphabet) throw new MalformedFontException("brotli: bad simple symbol");
                for (int j = 0; j < i; j++) if (syms[j] == s) throw new MalformedFontException("brotli: duplicate symbol");
                syms[i] = s;
            }
            switch (nsym) {
                case 1 -> { return single(syms[0]); }
                case 2 -> { lengths[syms[0]] = 1; lengths[syms[1]] = 1; }
                case 3 -> { lengths[syms[0]] = 1; lengths[syms[1]] = 2; lengths[syms[2]] = 2; }
                default -> {
                    if (in.bits(1) == 0) {
                        for (int s : syms) lengths[s] = 2;
                    } else {
                        lengths[syms[0]] = 1;
                        lengths[syms[1]] = 2;
                        lengths[syms[2]] = 3;
                        lengths[syms[3]] = 3;
                    }
                }
            }
            return of(lengths, alphabet);
        }
        int[] clens = new int[18];
        int space = 32;
        int num = 0;
        for (int i = hskip; i < 18 && space > 0; i++) {
            int v = CODE_LENGTH_CODE.read(in);
            clens[CODE_LENGTH_ORDER[i]] = v;
            if (v != 0) {
                space -= 32 >> v;
                num++;
            }
        }
        if (num != 1 && space != 0) throw new MalformedFontException("brotli: bad code length code");
        BrotliPrefix cl = of(clens, 18);
        int prev = 8;
        int repeat = 0;
        int repeatLen = 0;
        int left = 1 << MAX_LENGTH;
        int i = 0;
        while (i < alphabet && left > 0) {
            int sym = cl.read(in);
            if (sym < 16) {
                repeat = 0;
                lengths[i++] = sym;
                if (sym != 0) {
                    prev = sym;
                    left -= (1 << MAX_LENGTH) >> sym;
                }
                continue;
            }
            int extra = sym == 16 ? 2 : 3;
            int len = sym == 16 ? prev : 0;
            if (repeatLen != len) {
                repeat = 0;
                repeatLen = len;
            }
            int old = repeat;
            if (repeat > 0) repeat = (repeat - 2) << extra;
            repeat += in.bits(extra) + 3;
            int delta = repeat - old;
            if (i + delta > alphabet) throw new MalformedFontException("brotli: code length repeat overflow");
            for (int k = 0; k < delta; k++) lengths[i++] = len;
            if (len != 0) left -= delta << (MAX_LENGTH - len);
        }
        if (left != 0) throw new MalformedFontException("brotli: bad code lengths");
        return of(lengths, alphabet);
    }
}
