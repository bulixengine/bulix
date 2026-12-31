package io.github.bulixengine.core.l1_base.text.font;

import java.util.Arrays;
import java.util.Locale;

/**
 * {@code @font-face} の {@code unicode-range} 記述子（CSS Fonts 4 §4.5）: {@code U+0025-00FF}・{@code U+4??}（? は 0〜F）・{@code U+20} の並び。
 * 範囲は始まりの順に並べ、重なりをまとめて持つ。書けない項目は捨て、1 つも残らなければ記述子ごと無効（{@link #parse} が null）。
 */
public final class UnicodeRange {
    /** [始まり, 終わり] の組を始まりの順に。 */
    private final int[] ranges;

    private UnicodeRange(int[] ranges) {
        this.ranges = ranges;
    }

    /** 記述子の値を解く。有効な範囲が 1 つも無ければ null（記述子が無いのと同じ。全ての字を受ける）。 */
    public static UnicodeRange parse(String value) {
        if (value == null) return null;
        int[] out = new int[8];
        int n = 0;
        for (String item : value.split(",")) {
            int[] r = item(item.trim().toUpperCase(Locale.ROOT));
            if (r == null) continue;
            if (n + 2 > out.length) out = Arrays.copyOf(out, out.length * 2);
            out[n++] = r[0];
            out[n++] = r[1];
        }
        if (n == 0) return null;
        return new UnicodeRange(merge(Arrays.copyOf(out, n)));
    }

    private static int[] item(String s) {
        if (!s.startsWith("U+") || s.length() < 3) return null;
        String body = s.substring(2);
        int dash = body.indexOf('-');
        int lo, hi;
        try {
            if (body.indexOf('?') >= 0) {
                if (dash >= 0 || body.length() > 6) return null;
                int q = body.indexOf('?');
                for (int i = q; i < body.length(); i++) if (body.charAt(i) != '?') return null;
                lo = q == 0 ? 0 : Integer.parseInt(body.substring(0, q).replace('?', '0'), 16) << (4 * (body.length() - q));
                hi = lo | ((1 << (4 * (body.length() - q))) - 1);
            } else if (dash >= 0) {
                String a = body.substring(0, dash), b = body.substring(dash + 1);
                if (a.isEmpty() || b.isEmpty() || a.length() > 6 || b.length() > 6) return null;
                lo = Integer.parseInt(a, 16);
                hi = Integer.parseInt(b, 16);
            } else {
                if (body.length() > 6) return null;
                lo = hi = Integer.parseInt(body, 16);
            }
        } catch (NumberFormatException e) {
            return null;
        }
        if (lo > hi || lo > 0x10FFFF) return null;
        return new int[]{lo, Math.min(hi, 0x10FFFF)};
    }

    private static int[] merge(int[] pairs) {
        int n = pairs.length / 2;
        long[] packed = new long[n];
        for (int i = 0; i < n; i++) packed[i] = ((long) pairs[2 * i] << 32) | pairs[2 * i + 1];
        Arrays.sort(packed);
        int[] out = new int[pairs.length];
        int m = 0;
        for (long p : packed) {
            int lo = (int) (p >>> 32), hi = (int) p;
            if (m > 0 && lo <= out[m - 1] + 1) {
                out[m - 1] = Math.max(out[m - 1], hi);
            } else {
                out[m++] = lo;
                out[m++] = hi;
            }
        }
        return Arrays.copyOf(out, m);
    }

    public boolean contains(int cp) {
        int lo = 0, hi = ranges.length / 2 - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (cp < ranges[2 * mid]) hi = mid - 1;
            else if (cp > ranges[2 * mid + 1]) lo = mid + 1;
            else return true;
        }
        return false;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof UnicodeRange u && Arrays.equals(ranges, u.ranges);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(ranges);
    }

    @Override
    public String toString() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < ranges.length; i += 2) {
            if (!b.isEmpty()) b.append(", ");
            b.append("U+").append(Integer.toHexString(ranges[i]).toUpperCase(Locale.ROOT));
            if (ranges[i + 1] != ranges[i]) b.append('-').append(Integer.toHexString(ranges[i + 1]).toUpperCase(Locale.ROOT));
        }
        return b.toString();
    }
}
