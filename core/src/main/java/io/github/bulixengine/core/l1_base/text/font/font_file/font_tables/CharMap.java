package io.github.bulixengine.core.l1_base.text.font.font_file.font_tables;

/**
 * {@code cmap}: 文字（Unicode）→ 字形番号。Unicode の表を選び（全面 {@code (3,10)}・{@code (0,4/6)} の形式 12/13 を先に、
 * 次に BMP の {@code (3,1)}・{@code (0,*)}）、無ければ記号の表 {@code (3,0)}（符号をそのまま引く。ASCII を
 * {@code U+F000} 台へ寄せないので、代替の書体の探索が記号の書体を選ばない）。
 * 形式 0・4・6・10・12・13 を読み、引くたびに二分探索する（表を展開しない）。
 */
public final class CharMap {

    public static final CharMap NONE = new CharMap(null, -1);

    private final FontData sub;
    private final int format;

    private CharMap(FontData sub, int format) {
        this.sub = sub;
        this.format = format;
    }

    /** {@code cmap} の表から選ぶ。無い・読めない形式だけなら {@link #NONE}。 */
    public static CharMap parse(FontData cmap) {
        if (cmap == null || cmap.length() < 4) return NONE;
        int n = cmap.u16(2);
        int best = -1, bestRank = Integer.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            int rec = 4 + i * 8;
            if (!cmap.inRange(rec, 8)) break;
            int pid = cmap.u16(rec), eid = cmap.u16(rec + 2);
            int off = cmap.u32(rec + 4);
            if (!cmap.inRange(off, 2)) continue;
            int fmt = cmap.u16(off);
            int rank = rank(pid, eid, fmt);
            if (rank < bestRank) {
                bestRank = rank;
                best = off;
            }
        }
        if (best < 0) return NONE;
        int fmt = cmap.u16(best);
        int len = switch (fmt) {
            case 0, 4, 6 -> cmap.u16(best + 2);
            case 10, 12, 13 -> cmap.u32(best + 4);
            default -> 0;
        };
        if (len <= 0) return NONE;
        len = Math.min(len, cmap.length() - best); // 長さを多めに書いた書体がある
        return new CharMap(cmap.slice(best, len), fmt);
    }

    /** 小さいほど先に選ぶ。読めない組は {@code Integer#MAX_VALUE}。 */
    private static int rank(int pid, int eid, int fmt) {
        boolean full = fmt == 12 || fmt == 13 || fmt == 10;
        boolean bmp = fmt == 4 || fmt == 6 || fmt == 0;
        if (!full && !bmp) return Integer.MAX_VALUE;
        if (pid == 3 && eid == 10 && full) return 0;
        if (pid == 0 && full && fmt != 13) return 1;
        if (pid == 3 && eid == 1 && bmp) return 2;
        if (pid == 0 && bmp) return 3;
        if (pid == 3 && eid == 0 && bmp) return 4;
        return Integer.MAX_VALUE;
    }

    /** 字形番号。無ければ 0。 */
    public int glyph(int cp) {
        if (sub == null || cp < 0) return 0;
        try {
            return lookup(cp);
        } catch (MalformedFontException e) {
            return 0;
        }
    }

    private int lookup(int cp) {
        return switch (format) {
            case 0 -> cp < 256 && sub.inRange(6 + cp, 1) ? sub.u8(6 + cp) : 0;
            case 4 -> format4(cp);
            case 6 -> {
                int first = sub.u16(6), count = sub.u16(8);
                int i = cp - first;
                yield i >= 0 && i < count ? sub.u16(10 + i * 2) : 0;
            }
            case 10 -> {
                int first = sub.u32(12), count = sub.u32(16);
                long i = (long) cp - first;
                yield i >= 0 && i < count ? sub.u16(20 + (int) i * 2) : 0;
            }
            case 12, 13 -> groups(cp, format == 13);
            default -> 0;
        };
    }

    private int format4(int cp) {
        if (cp > 0xFFFF) return 0;
        int segX2 = sub.u16(6);
        int segs = segX2 / 2;
        int ends = 14, starts = 16 + segX2, deltas = 16 + segX2 * 2, ranges = 16 + segX2 * 3;
        int lo = 0, hi = segs - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int end = sub.u16(ends + mid * 2);
            if (end < cp) {
                lo = mid + 1;
                continue;
            }
            int start = sub.u16(starts + mid * 2);
            if (start > cp) {
                hi = mid - 1;
                continue;
            }
            int delta = sub.u16(deltas + mid * 2);
            int rangeAt = ranges + mid * 2;
            int range = sub.u16(rangeAt);
            if (range == 0) return (cp + delta) & 0xFFFF;
            int at = rangeAt + range + (cp - start) * 2;
            if (!sub.inRange(at, 2)) return 0;
            int g = sub.u16(at);
            return g == 0 ? 0 : (g + delta) & 0xFFFF;
        }
        return 0;
    }

    private int groups(int cp, boolean many) {
        int n = sub.u32(12);
        if (!sub.inRange(16, (int) Math.min(Integer.MAX_VALUE, n * 12L))) n = (sub.length() - 16) / 12;
        int lo = 0, hi = n - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int rec = 16 + mid * 12;
            long start = sub.s32(rec) & 0xFFFFFFFFL;
            long end = sub.s32(rec + 4) & 0xFFFFFFFFL;
            if (cp < start) hi = mid - 1;
            else if (cp > end) lo = mid + 1;
            else {
                long g = sub.s32(rec + 8) & 0xFFFFFFFFL;
                long out = many ? g : g + (cp - start);
                return out > 0xFFFF ? 0 : (int) out;
            }
        }
        return 0;
    }
}
