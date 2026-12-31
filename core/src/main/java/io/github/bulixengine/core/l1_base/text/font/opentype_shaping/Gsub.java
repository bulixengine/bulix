package io.github.bulixengine.core.l1_base.text.font.opentype_shaping;

import java.nio.ByteBuffer;

import static io.github.bulixengine.core.l1_base.text.font.opentype_shaping.OtLayout.classOf;
import static io.github.bulixengine.core.l1_base.text.font.opentype_shaping.OtLayout.coverage;
import static io.github.bulixengine.core.l1_base.text.font.opentype_shaping.OtLayout.s16;
import static io.github.bulixengine.core.l1_base.text.font.opentype_shaping.OtLayout.u16;

/**
 * GSUB の lookup を字形の並びに掛ける（OpenType 1.9 GSUB の型 1〜8。BX-308 ③）: 1 字の置き換え・1 字を複数へ・代わりの字・合字・文脈
 * （字・組・Coverage の 3 形式）・前後を見る文脈・拡張・逆向きの文脈。lookup は番号の順に並び全体へ 1 つずつ掛け（HarfBuzz と同じ）、
 * 各位置では副表を順に試して最初に当たったものだけを使う。文脈の中から呼ぶ lookup は深さ {@link #MAX_DEPTH} まで。
 */
public final class Gsub {
    private static final int MAX_DEPTH = 6;
    private static final int K_GLYPH = 0, K_CLASS = 1, K_COVERAGE = 2;

    private final OtLayout l;
    private final ByteBuffer t;

    public Gsub(OtLayout layout) {
        this.l = layout;
        this.t = layout.t;
    }

    /** lookup {@code lookups}（昇順）を、機能の値 {@code values}（代わりの字の番号に使う）で順に掛ける。 */
    public void apply(GlyphRun b, int[] lookups, int[] values) {
        for (int k = 0; k < lookups.length; k++) {
            int li = lookups[k];
            try {
                if (resolvedType(li, 0) == 8) {
                    reverse(b, li);
                    continue;
                }
                int flag = l.lookupFlag(li), set = l.markFilteringSet(li);
                for (int i = 0; i < b.length; ) {
                    int g = b.glyphs[i];
                    if (!l.canMatch(li, g) || l.skips(g, flag, set)) { // 要約に無い字はどの副表も当たらない
                        i++;
                        continue;
                    }
                    int next = applyAt(li, b, i, values[k], 0);
                    i = next > i ? next : i + 1;
                }
            } catch (RuntimeException e) {
                // 壊れた lookup は飛ばす（書体の残りの機能は使う）
            }
        }
    }

    /** 拡張（型 7）を解いた副表 {@code k} の型。 */
    private int resolvedType(int li, int k) {
        int type = l.lookupType(li);
        if (type != 7) return type;
        return l.subtableCount(li) > k ? u16(t, l.subtable(li, k) + 2) : 7;
    }

    private int resolvedAt(int li, int k) {
        int st = l.subtable(li, k);
        return l.lookupType(li) == 7 ? st + t.getInt(st + 4) : st;
    }

    /** 位置 {@code i} に lookup {@code li} を掛ける。当たれば次に見る位置、当たらなければ -1。 */
    private int applyAt(int li, GlyphRun b, int i, int value, int depth) {
        if (depth > MAX_DEPTH || i >= b.length) return -1;
        int flag = l.lookupFlag(li), set = l.markFilteringSet(li);
        int n = l.subtableCount(li);
        for (int k = 0; k < n; k++) {
            int type = resolvedType(li, k), st = resolvedAt(li, k);
            int r = switch (type) {
                case 1 -> single(st, b, i);
                case 2 -> multiple(st, b, i);
                case 3 -> alternate(st, b, i, value);
                case 4 -> ligature(st, b, i, flag, set);
                case 5 -> context(st, b, i, flag, set, depth);
                case 6 -> chain(st, b, i, flag, set, depth);
                default -> -1;
            };
            if (r >= 0) return r;
        }
        return -1;
    }

    private int single(int st, GlyphRun b, int i) {
        int g = b.glyphs[i];
        int ci = coverage(t, st + u16(t, st + 2), g);
        if (ci < 0) return -1;
        int format = u16(t, st);
        if (format == 1) b.glyphs[i] = (g + s16(t, st + 4)) & 0xFFFF;
        else if (format == 2 && ci < u16(t, st + 4)) b.glyphs[i] = u16(t, st + 6 + 2 * ci);
        else return -1;
        return i + 1;
    }

    private int multiple(int st, GlyphRun b, int i) {
        int ci = coverage(t, st + u16(t, st + 2), b.glyphs[i]);
        if (ci < 0 || u16(t, st) != 1 || ci >= u16(t, st + 4)) return -1;
        int seq = st + u16(t, st + 6 + 2 * ci);
        int n = u16(t, seq);
        int[] out = new int[n];
        for (int k = 0; k < n; k++) out[k] = u16(t, seq + 2 + 2 * k);
        b.replace(i, out, n);
        return i + n;
    }

    private int alternate(int st, GlyphRun b, int i, int value) {
        int ci = coverage(t, st + u16(t, st + 2), b.glyphs[i]);
        if (ci < 0 || u16(t, st) != 1 || ci >= u16(t, st + 4)) return -1;
        int set = st + u16(t, st + 6 + 2 * ci);
        int n = u16(t, set);
        int pick = Math.max(1, value) - 1;
        if (pick >= n) return -1;
        b.glyphs[i] = u16(t, set + 2 + 2 * pick);
        return i + 1;
    }

    private int ligature(int st, GlyphRun b, int i, int flag, int filter) {
        int ci = coverage(t, st + u16(t, st + 2), b.glyphs[i]);
        if (ci < 0 || u16(t, st) != 1 || ci >= u16(t, st + 4)) return -1;
        int set = st + u16(t, st + 6 + 2 * ci);
        int count = u16(t, set);
        for (int r = 0; r < count; r++) {
            int lig = set + u16(t, set + 2 + 2 * r);
            int comps = u16(t, lig + 2);
            // 当たるかを先に確かめ、当たったときだけ位置の配列を作る（外れる候補ごとに確保しない）
            boolean ok = true;
            for (int c = 1, j = i; c < comps && ok; c++) {
                j = next(b, j + 1, flag, filter);
                ok = j >= 0 && b.glyphs[j] == u16(t, lig + 4 + 2 * (c - 1));
            }
            if (!ok) continue;
            int[] at = new int[comps];
            at[0] = i;
            for (int c = 1; c < comps; c++) at[c] = next(b, at[c - 1] + 1, flag, filter);
            b.ligate(u16(t, lig), at, comps);
            return i + 1;
        }
        return -1;
    }

    // ---- 文脈（型 5）と前後を見る文脈（型 6）

    private int context(int st, GlyphRun b, int i, int flag, int filter, int depth) {
        int format = u16(t, st);
        int g = b.glyphs[i];
        if (format == 3) {
            int n = u16(t, st + 2), recs = u16(t, st + 4);
            if (coverage(t, st + u16(t, st + 6), g) < 0) return -1;
            int[] pos = input(b, i, n, K_COVERAGE, st, st + 6, 1, flag, filter);
            return pos == null ? -1 : nested(b, pos, st + 6 + 2 * n, recs, depth);
        }
        int ci = coverage(t, st + u16(t, st + 2), g);
        if (ci < 0) return -1;
        int kind = format == 1 ? K_GLYPH : K_CLASS;
        int classDef = format == 2 ? st + u16(t, st + 4) : 0;
        int sets = format == 1 ? st + 4 : st + 6;
        int key = format == 1 ? ci : classOf(t, classDef, g);
        if (key >= u16(t, sets)) return -1;
        int off = u16(t, sets + 2 + 2 * key);
        if (off == 0) return -1;
        int set = st + off;
        int rules = u16(t, set);
        for (int r = 0; r < rules; r++) {
            int rule = set + u16(t, set + 2 + 2 * r);
            int n = u16(t, rule), recs = u16(t, rule + 2);
            int[] pos = input(b, i, n, kind, classDef, rule + 4, 0, flag, filter);
            if (pos != null) return nested(b, pos, rule + 4 + 2 * (n - 1), recs, depth);
        }
        return -1;
    }

    private int chain(int st, GlyphRun b, int i, int flag, int filter, int depth) {
        int format = u16(t, st);
        int g = b.glyphs[i];
        if (format == 3) {
            int bc = u16(t, st + 2);
            int in = st + 4 + 2 * bc;
            int ic = u16(t, in);
            int la = in + 2 + 2 * ic;
            int lc = u16(t, la);
            int recAt = la + 2 + 2 * lc;
            if (ic == 0 || coverage(t, st + u16(t, in + 2), g) < 0) return -1;
            // 前・入力・後ろを全部確かめてから位置の配列を作る（外れる規則で確保しない）
            if (!back(b, i, bc, K_COVERAGE, st, st + 4, flag, filter)) return -1;
            int last = inputLast(b, i, ic, K_COVERAGE, st, in + 2, 1, flag, filter);
            if (last < 0 || !ahead(b, last, lc, K_COVERAGE, st, la + 2, flag, filter)) return -1;
            return nested(b, positions(b, i, ic, flag, filter), recAt + 2, u16(t, recAt), depth);
        }
        int ci = coverage(t, st + u16(t, st + 2), g);
        if (ci < 0) return -1;
        int kind = format == 1 ? K_GLYPH : K_CLASS;
        int backDef = 0, inDef = 0, aheadDef = 0, sets;
        if (format == 2) {
            backDef = st + u16(t, st + 4);
            inDef = st + u16(t, st + 6);
            aheadDef = st + u16(t, st + 8);
            sets = st + 10;
        } else if (format == 1) {
            sets = st + 4;
        } else {
            return -1;
        }
        int key = format == 1 ? ci : classOf(t, inDef, g);
        if (key >= u16(t, sets)) return -1;
        int off = u16(t, sets + 2 + 2 * key);
        if (off == 0) return -1;
        int set = st + off;
        int rules = u16(t, set);
        for (int r = 0; r < rules; r++) {
            int rule = set + u16(t, set + 2 + 2 * r);
            int bc = u16(t, rule);
            int in = rule + 2 + 2 * bc;
            int ic = u16(t, in);
            int la = in + 2 + 2 * Math.max(0, ic - 1);
            int lc = u16(t, la);
            int recAt = la + 2 + 2 * lc;
            if (ic == 0) continue;
            int last = inputLast(b, i, ic, kind, inDef, in + 2, 0, flag, filter);
            if (last < 0) continue;
            if (!back(b, i, bc, kind, backDef, rule + 2, flag, filter)) continue;
            if (!ahead(b, last, lc, kind, aheadDef, la + 2, flag, filter)) continue;
            return nested(b, positions(b, i, ic, flag, filter), recAt + 2, u16(t, recAt), depth);
        }
        return -1;
    }

    /**
     * 位置 {@code i} から入力の {@code n} 字を照らす。値の並び {@code values} は {@code first} 番目から（字と組の形式は 2 字目から〔1〕、
     * Coverage の形式は 1 字目から〔0 を飛ばして 1〕）。当たれば各字の位置、外れれば null。
     */
    private int[] input(GlyphRun b, int i, int n, int kind, int ref, int values, int first, int flag, int filter) {
        return inputLast(b, i, n, kind, ref, values, first, flag, filter) < 0 ? null : positions(b, i, n, flag, filter);
    }

    /**
     * {@link #input} の当たりを確かめるだけ（配列を作らない。文脈の規則は字ごとに多くの候補を試すので、外れで確保しない）。当たれば
     * 入力の最後の字の位置、外れれば -1。
     */
    private int inputLast(GlyphRun b, int i, int n, int kind, int ref, int values, int first, int flag, int filter) {
        int j = i;
        for (int k = 1; k < n; k++) {
            j = next(b, j + 1, flag, filter);
            if (j < 0 || !matches(kind, ref, u16(t, values + 2 * (k - 1 + first)), b.glyphs[j])) return -1;
        }
        return j;
    }

    /** 位置 {@code i} から飛ばす字を除いた {@code n} 字の位置（{@link #inputLast} で当たりを確かめた後）。 */
    private int[] positions(GlyphRun b, int i, int n, int flag, int filter) {
        int[] pos = new int[Math.max(1, n)];
        pos[0] = i;
        for (int k = 1; k < n; k++) pos[k] = next(b, pos[k - 1] + 1, flag, filter);
        return pos;
    }

    private boolean back(GlyphRun b, int i, int n, int kind, int ref, int values, int flag, int filter) {
        int j = i;
        for (int k = 0; k < n; k++) {
            j = prev(b, j - 1, flag, filter);
            if (j < 0 || !matches(kind, ref, u16(t, values + 2 * k), b.glyphs[j])) return false;
        }
        return true;
    }

    private boolean ahead(GlyphRun b, int last, int n, int kind, int ref, int values, int flag, int filter) {
        int j = last;
        for (int k = 0; k < n; k++) {
            j = next(b, j + 1, flag, filter);
            if (j < 0 || !matches(kind, ref, u16(t, values + 2 * k), b.glyphs[j])) return false;
        }
        return true;
    }

    private boolean matches(int kind, int ref, int value, int glyph) {
        return switch (kind) {
            case K_GLYPH -> glyph == value;
            case K_CLASS -> classOf(t, ref, glyph) == value;
            default -> coverage(t, ref + value, glyph) >= 0;
        };
    }

    /** 照らした入力 {@code pos} に、記録 {@code recs} 個（並びの位置・lookup の番号）を順に掛け、入力の後ろの位置を返す。 */
    private int nested(GlyphRun b, int[] pos, int records, int recs, int depth) {
        int end = pos[pos.length - 1] + 1;
        for (int r = 0; r < recs; r++) {
            int seq = u16(t, records + 4 * r), li = u16(t, records + 4 * r + 2);
            if (seq >= pos.length || li >= l.lookupCount()) continue;
            int before = b.length;
            applyAt(li, b, pos[seq], 1, depth + 1);
            int delta = b.length - before;
            if (delta == 0) continue;
            end += delta;
            for (int k = seq + 1; k < pos.length; k++) pos[k] += delta;
        }
        return Math.max(pos[0] + 1, end);
    }

    private void reverse(GlyphRun b, int li) {
        int flag = l.lookupFlag(li), filter = l.markFilteringSet(li);
        for (int i = b.length - 1; i >= 0; i--) {
            if (!l.canMatch(li, b.glyphs[i]) || l.skips(b.glyphs[i], flag, filter)) continue;
            for (int k = 0; k < l.subtableCount(li); k++) {
                int st = resolvedAt(li, k);
                if (u16(t, st) != 1) continue;
                int ci = coverage(t, st + u16(t, st + 2), b.glyphs[i]);
                if (ci < 0) continue;
                int bc = u16(t, st + 4);
                int la = st + 6 + 2 * bc;
                int lc = u16(t, la);
                int subs = la + 2 + 2 * lc;
                if (!back(b, i, bc, K_COVERAGE, st, st + 6, flag, filter)) continue;
                if (!ahead(b, i, lc, K_COVERAGE, st, la + 2, flag, filter)) continue;
                if (ci < u16(t, subs)) b.glyphs[i] = u16(t, subs + 2 + 2 * ci);
                break;
            }
        }
    }

    private int next(GlyphRun b, int from, int flag, int filter) {
        for (int j = from; j < b.length; j++) if (!l.skips(b.glyphs[j], flag, filter)) return j;
        return -1;
    }

    private int prev(GlyphRun b, int from, int flag, int filter) {
        for (int j = from; j >= 0; j--) if (!l.skips(b.glyphs[j], flag, filter)) return j;
        return -1;
    }
}
