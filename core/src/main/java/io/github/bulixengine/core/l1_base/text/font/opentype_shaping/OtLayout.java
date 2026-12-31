package io.github.bulixengine.core.l1_base.text.font.opentype_shaping;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * OpenType の配置の表（GSUB・GPOS）に共通の読み口（OpenType 1.9 の「Common Table Formats」。BX-308 ③）: 文字体系と言語から機能の
 * lookup を選び、Coverage・ClassDef を引き、GDEF の字形の種類で lookup が飛ばす字を決める。表は書体の写しの {@code ByteBuffer} を
 * 読むだけで写さない。壊れた表は読む側が {@code RuntimeException} を受けて「無い」として扱う。
 */
public final class OtLayout {

    /** GDEF の字形の種類（GlyphClassDef）。 */
    static final int CLASS_BASE = 1, CLASS_LIGATURE = 2, CLASS_MARK = 3;

    final ByteBuffer t;
    private final int scriptList, featureList, lookupList;
    public final Gdef gdef;
    /** GSUB の表か（GPOS なら偽。拡張と文脈の lookup の型の番号が違う）。 */
    private final boolean substitution;
    /**
     * lookup ごとの、位置の最初の字として当たりうる字形の要約（{@link GlyphDigest}。lookup {@code i} は {@code [3i, 3i + 3)}）。
     * 表を読むときに 1 度だけ作る不変の値。
     */
    private final long[] firstGlyphs;

    private OtLayout(ByteBuffer table, Gdef gdef, boolean substitution) {
        this.t = table;
        this.scriptList = u16(table, 4);
        this.featureList = u16(table, 6);
        this.lookupList = u16(table, 8);
        this.gdef = gdef;
        this.substitution = substitution;
        this.firstGlyphs = digests();
    }

    /** 表（無ければ null）から作る。版が 1 でない・短い表は null。{@code substitution} は GSUB の表か（GPOS なら偽）。 */
    public static OtLayout of(ByteBuffer table, Gdef gdef, boolean substitution) {
        if (table == null || table.capacity() < 10) return null;
        ByteBuffer b = table.slice().order(ByteOrder.BIG_ENDIAN);
        if (u16(b, 0) != 1) return null;
        try {
            OtLayout l = new OtLayout(b, gdef, substitution);
            return l.lookupCount() == 0 ? null : l;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * lookup {@code li} が字形 {@code g} から始まる位置に当たりうるか。偽なら、どの副表もその位置に当たらない（副表は最初の字を
     * Coverage で照らすので、照らす Coverage の和に無い字では当たらない）。
     */
    boolean canMatch(int li, int g) {
        return GlyphDigest.mayHave(firstGlyphs, GlyphDigest.WORDS * li, g);
    }

    private long[] digests() {
        int n = lookupCount();
        long[] d = new long[GlyphDigest.WORDS * n];
        for (int li = 0; li < n; li++) {
            int at = GlyphDigest.WORDS * li;
            if (!firstGlyphs(li, (lo, hi) -> GlyphDigest.addRange(d, at, lo, hi))) GlyphDigest.addAll(d, at);
        }
        return d;
    }

    /** 字形の範囲を受け取る口（両端を含む）。 */
    interface RangeSink {
        void add(int lo, int hi);
    }

    /**
     * lookup {@code li} の副表が位置の最初の字として照らす字形（副表の最初の Coverage の和）を {@code sink} に渡す。知らない形式・
     * 読めない表があれば偽（呼ぶ側は全ての字形として扱う）。要約（{@link #canMatch}）と成形の要求ごとの集合（{@code OtShaper}）が
     * 同じ規則で集める。
     */
    public boolean firstGlyphs(int li, RangeSink sink) {
        try {
            int type = lookupType(li);
            for (int k = 0, sc = subtableCount(li); k < sc; k++) {
                int st = subtable(li, k), ty = type;
                if (type == (substitution ? 7 : 9)) { // 拡張: 中の型と副表
                    ty = u16(t, st + 2);
                    st += t.getInt(st + 4);
                }
                int cov = firstCoverage(ty, st);
                if (cov == -2 || cov >= 0 && !coverageRanges(cov, sink)) return false;
            }
            return true;
        } catch (RuntimeException e) {
            return false; // 読めない lookup は飛ばさない（掛ける側が壊れた表として扱う）
        }
    }

    /**
     * lookup {@code li} が当たるときに、最初の字のほかに並びに必ずある字形（BX-336）。2 字以上を照らす副表（合字・文脈の形式 3・前後を
     * 見る文脈の形式 3・逆向きの文脈）は 2 つ目に照らす字（合字の 2 つ目の部品・前の最初の字・入力の 2 字目・後ろの最初の字のどれか 1 つ）
     * を足す。1 字で当たりうる副表・知らない形式・読めない表があれば全ての字形にする。成形は、最初の字の集合と、この集合の両方に当たる字が
     * 並びに無い lookup を当たらないとして扱う。
     */
    public void secondGlyphs(int li, GlyphSet sink) {
        try {
            int type = lookupType(li);
            for (int k = 0, sc = subtableCount(li); k < sc; k++) {
                int st = subtable(li, k), ty = type;
                if (type == (substitution ? 7 : 9)) {
                    ty = u16(t, st + 2);
                    st += t.getInt(st + 4);
                }
                if (!secondOf(ty, st, sink)) {
                    sink.addAll();
                    return;
                }
            }
        } catch (RuntimeException e) {
            sink.addAll();
        }
    }

    /** 副表 {@code st} の 2 つ目に照らす字形を足す。1 字で当たりうる・知らない形式なら偽。 */
    private boolean secondOf(int type, int st, GlyphSet sink) {
        int format = u16(t, st);
        if (substitution && type == 4) { // 合字: 2 つ目の部品
            if (format != 1) return false;
            for (int i = 0, sets = u16(t, st + 4); i < sets; i++) {
                int set = st + u16(t, st + 6 + 2 * i);
                for (int r = 0, count = u16(t, set); r < count; r++) {
                    int lig = set + u16(t, set + 2 + 2 * r);
                    if (u16(t, lig + 2) < 2) return false;
                    int g = u16(t, lig + 4);
                    sink.add(g, g);
                }
            }
            return true;
        }
        if (type == (substitution ? 5 : 7)) { // 文脈の形式 3: 入力の 2 字目
            return format == 3 && u16(t, st + 2) >= 2 && coverageRanges(st + u16(t, st + 8), sink);
        }
        if (type == (substitution ? 6 : 8)) { // 前後を見る文脈の形式 3: 前の最初の字・入力の 2 字目・後ろの最初の字
            if (format != 3) return false;
            int bc = u16(t, st + 2);
            if (bc > 0) return coverageRanges(st + u16(t, st + 4), sink);
            int in = st + 4, ic = u16(t, in);
            if (ic >= 2) return coverageRanges(st + u16(t, in + 4), sink);
            int la = in + 2 + 2 * ic;
            return u16(t, la) > 0 && coverageRanges(st + u16(t, la + 2), sink);
        }
        if (substitution && type == 8) { // 逆向きの文脈: 前の最初の字・後ろの最初の字
            if (format != 1) return false;
            int bc = u16(t, st + 4);
            if (bc > 0) return coverageRanges(st + u16(t, st + 6), sink);
            int la = st + 6;
            return u16(t, la) > 0 && coverageRanges(st + u16(t, la + 2), sink);
        }
        return false;
    }

    /**
     * 型 {@code type} の副表 {@code st} が最初の字を照らす Coverage の位置。当たる字が無ければ -1、知らない形式なら -2（全ての字）。
     * 文脈（GSUB 5・GPOS 7）と前後を見る文脈（GSUB 6・GPOS 8）の形式 3 は最初の入力の Coverage、それ以外は副表の 2 バイト目の Coverage。
     */
    private int firstCoverage(int type, int st) {
        int format = u16(t, st);
        if (type == (substitution ? 5 : 7)) {
            if (format == 1 || format == 2) return st + u16(t, st + 2);
            return format == 3 ? st + u16(t, st + 6) : -2;
        }
        if (type == (substitution ? 6 : 8)) {
            if (format == 1 || format == 2) return st + u16(t, st + 2);
            if (format != 3) return -2;
            int in = st + 4 + 2 * u16(t, st + 2);
            return u16(t, in) == 0 ? -1 : st + u16(t, in + 2);
        }
        return st + u16(t, st + 2);
    }

    /** Coverage の表 {@code cov} の字形を範囲で渡す。知らない形式なら偽。 */
    private boolean coverageRanges(int cov, RangeSink sink) {
        int format = u16(t, cov), n = u16(t, cov + 2);
        if (format == 1) {
            for (int i = 0; i < n; i++) {
                int g = u16(t, cov + 4 + 2 * i);
                sink.add(g, g);
            }
            return true;
        }
        if (format == 2) {
            for (int i = 0; i < n; i++) {
                int r = cov + 4 + 6 * i;
                sink.add(u16(t, r), u16(t, r + 2));
            }
            return true;
        }
        return false;
    }

    int lookupCount() {
        return lookupList == 0 ? 0 : u16(t, lookupList);
    }

    /** lookup {@code i} の表の位置。 */
    int lookup(int i) {
        return lookupList + u16(t, lookupList + 2 + 2 * i);
    }

    int lookupType(int i) {
        return u16(t, lookup(i));
    }

    int lookupFlag(int i) {
        return u16(t, lookup(i) + 2);
    }

    int subtableCount(int i) {
        return u16(t, lookup(i) + 4);
    }

    int subtable(int i, int k) {
        int l = lookup(i);
        return l + u16(t, l + 6 + 2 * k);
    }

    /** UseMarkFilteringSet の集合の番号（無ければ -1）。 */
    int markFilteringSet(int i) {
        int l = lookup(i);
        int flag = u16(t, l + 2);
        return (flag & 0x10) != 0 ? u16(t, l + 6 + 2 * u16(t, l + 4)) : -1;
    }

    /**
     * 文字体系 {@code script}（OpenType の 4 字の札。見つからなければ DFLT・latn の順）の既定の言語で、機能 {@code tags} の
     * いずれかが使う lookup の番号（昇順・重複なし）と、lookup ごとの機能の値（{@code values[tag の位置]}。0 の機能は使わない）。
     *
     * @return {@code [lookup 番号..]} と、同じ長さの機能の値の配列の組。使う lookup が無ければ長さ 0
     */
    public int[][] lookupsFor(int script, int lang, int[] tags, int[] values) {
        int sys = langSys(script, lang);
        if (sys < 0) return new int[][]{new int[0], new int[0]};
        int count = lookupCount();
        int[] valueOf = new int[count];
        boolean any = false;
        int req = u16(t, sys + 2);
        int n = u16(t, sys + 4);
        int features = u16(t, featureList);
        for (int k = -1; k < n; k++) {
            int fi = k < 0 ? (req == 0xFFFF ? -1 : req) : u16(t, sys + 6 + 2 * k);
            if (fi < 0 || fi >= features) continue;
            int rec = featureList + 2 + 6 * fi;
            int tag = t.getInt(rec);
            int v = 0;
            if (k < 0) {
                v = 1; // 必須の機能は常に
            } else {
                for (int j = 0; j < tags.length; j++) if (tags[j] == tag) v = values[j];
            }
            if (v == 0) continue;
            int feature = featureList + u16(t, rec + 4);
            int lc = u16(t, feature + 2);
            for (int j = 0; j < lc; j++) {
                int li = u16(t, feature + 4 + 2 * j);
                if (li < count) {
                    valueOf[li] = Math.max(valueOf[li], v);
                    any = true;
                }
            }
        }
        if (!any) return new int[][]{new int[0], new int[0]};
        int m = 0;
        for (int v : valueOf) if (v != 0) m++;
        int[] ids = new int[m], vals = new int[m];
        m = 0;
        for (int i = 0; i < count; i++) {
            if (valueOf[i] == 0) continue;
            ids[m] = i;
            vals[m++] = valueOf[i];
        }
        return new int[][]{ids, vals};
    }

    /** 文字体系の既定の LangSys の位置（無ければ -1）。 */
    private int langSys(int script, int lang) {
        if (scriptList == 0) return -1;
        int s = findScript(script);
        if (s < 0) s = findScript(tag("DFLT"));
        if (s < 0) s = findScript(tag("dflt"));
        if (s < 0) s = findScript(tag("latn"));
        if (s < 0) return -1;
        if (lang != 0) {
            // 言語の札（font-language-override）に合う LangSys。無ければ文字体系の既定
            for (int i = 0, n = u16(t, s + 2); i < n; i++) {
                int rec = s + 4 + 6 * i;
                if (t.getInt(rec) == lang) return s + u16(t, rec + 4);
            }
        }
        int def = u16(t, s);
        return def == 0 ? -1 : s + def;
    }

    private int findScript(int tag) {
        int n = u16(t, scriptList);
        for (int i = 0; i < n; i++) {
            int rec = scriptList + 2 + 6 * i;
            if (t.getInt(rec) == tag) return scriptList + u16(t, rec + 4);
        }
        return -1;
    }

    /** lookup の flag と GDEF から、字形 {@code g} を飛ばすか。 */
    boolean skips(int g, int flag, int filterSet) {
        if (gdef == null || (flag & 0xFF1E) == 0) return false;
        boolean mark;
        if ((flag & 0x6) != 0) {
            int cls = gdef.glyphClass(g);
            if ((flag & 0x2) != 0 && cls == CLASS_BASE) return true;
            if ((flag & 0x4) != 0 && cls == CLASS_LIGATURE) return true;
            mark = cls == CLASS_MARK;
        } else {
            mark = gdef.isMark(g); // 基の字・合字を飛ばさない lookup はマークかだけを見る（要約で多くの字を引かずに済む）
        }
        if (mark) {
            if ((flag & 0x8) != 0) return true;
            if (filterSet >= 0) return !gdef.inMarkSet(filterSet, g);
            int type = flag >>> 8;
            if (type != 0) return gdef.markAttachClass(g) != type;
        }
        return false;
    }

    // ---- 共通の表

    /** Coverage の表 {@code at} での字形 {@code g} の番号（無ければ -1）。 */
    static int coverage(ByteBuffer t, int at, int g) {
        int format = u16(t, at);
        int n = u16(t, at + 2);
        if (format == 1) {
            int lo = 0, hi = n - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                int v = u16(t, at + 4 + 2 * mid);
                if (v < g) lo = mid + 1;
                else if (v > g) hi = mid - 1;
                else return mid;
            }
            return -1;
        }
        if (format == 2) {
            int lo = 0, hi = n - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                int r = at + 4 + 6 * mid;
                if (u16(t, r + 2) < g) lo = mid + 1;
                else if (u16(t, r) > g) hi = mid - 1;
                else return u16(t, r + 4) + g - u16(t, r);
            }
        }
        return -1;
    }

    /** ClassDef の表 {@code at} での字形 {@code g} の組（無ければ 0）。 */
    static int classOf(ByteBuffer t, int at, int g) {
        int format = u16(t, at);
        if (format == 1) {
            int start = u16(t, at + 2), n = u16(t, at + 4);
            return g >= start && g < start + n ? u16(t, at + 6 + 2 * (g - start)) : 0;
        }
        if (format == 2) {
            int lo = 0, hi = u16(t, at + 2) - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                int r = at + 4 + 6 * mid;
                if (u16(t, r + 2) < g) lo = mid + 1;
                else if (u16(t, r) > g) hi = mid - 1;
                else return u16(t, r + 4);
            }
        }
        return 0;
    }

    static int u16(ByteBuffer b, int at) {
        return b.getShort(at) & 0xFFFF;
    }

    static int s16(ByteBuffer b, int at) {
        return b.getShort(at);
    }

    public static int tag(String s) {
        return (s.charAt(0) << 24) | (s.charAt(1) << 16) | (s.charAt(2) << 8) | s.charAt(3);
    }

    /** GDEF（字形の種類・マークの組・マークの集合）。無い表の欄は 0。 */
    public static final class Gdef {
        private final ByteBuffer t;
        private final int glyphClassDef, markAttachClassDef, markGlyphSets;
        /**
         * マークの種類の字形の集合（字形の番号のビット。最大のマークの番号まで。字形の番号は 16 ビットなので最大 8 KB）。表を読むときに
         * 1 度だけ作る不変の値で、字ごとに ClassDef を二分探索しない。読めない表は null（引いて確かめる）。
         */
        private final long[] marks;

        private Gdef(ByteBuffer t) {
            this.t = t;
            this.glyphClassDef = u16(t, 4);
            this.markAttachClassDef = u16(t, 10);
            int minor = u16(t, 2);
            this.markGlyphSets = minor >= 2 && t.capacity() >= 14 ? u16(t, 12) : 0;
            this.marks = markBits();
        }

        private long[] markBits() {
            GlyphSet set = new GlyphSet();
            if (glyphClassDef == 0) return set.build();
            try {
                int at = glyphClassDef, format = u16(t, at);
                if (format == 1) {
                    int start = u16(t, at + 2), n = u16(t, at + 4);
                    for (int i = 0; i < n; i++) {
                        if (u16(t, at + 6 + 2 * i) == CLASS_MARK) set.add(start + i, start + i);
                    }
                } else if (format == 2) {
                    for (int i = 0, n = u16(t, at + 2); i < n; i++) {
                        int r = at + 4 + 6 * i;
                        if (u16(t, r + 4) == CLASS_MARK) set.add(u16(t, r), u16(t, r + 2));
                    }
                }
                return set.build();
            } catch (RuntimeException e) {
                return null;
            }
        }

        public static Gdef of(ByteBuffer table) {
            if (table == null || table.capacity() < 12) return null;
            ByteBuffer b = table.slice().order(ByteOrder.BIG_ENDIAN);
            try {
                return u16(b, 0) == 1 ? new Gdef(b) : null;
            } catch (RuntimeException e) {
                return null;
            }
        }

        int glyphClass(int g) {
            return glyphClassDef == 0 ? 0 : classOf(t, glyphClassDef, g);
        }

        int markAttachClass(int g) {
            return markAttachClassDef == 0 ? 0 : classOf(t, markAttachClassDef, g);
        }

        boolean inMarkSet(int set, int g) {
            if (markGlyphSets == 0 || set >= u16(t, markGlyphSets + 2)) return false;
            int cov = markGlyphSets + t.getInt(markGlyphSets + 4 + 4 * set);
            return coverage(t, cov, g) >= 0;
        }

        /** マークの種類の字形を {@code sink} に渡す。読めない表なら偽。 */
        public boolean marks(RangeSink sink) {
            long[] m = marks;
            if (m == null) return false;
            for (int w = 0; w < m.length; w++) {
                for (long bits = m[w]; bits != 0; bits &= bits - 1) {
                    int g = (w << 6) + Long.numberOfTrailingZeros(bits);
                    sink.add(g, g);
                }
            }
            return true;
        }

        public boolean isMark(int g) {
            return marks == null ? glyphClass(g) == CLASS_MARK : GlyphSet.has(marks, g);
        }
    }

    @Override
    public String toString() {
        return "OtLayout[lookups=" + lookupCount() + "]";
    }

    static int[] grow(int[] a, int n) {
        return n <= a.length ? a : Arrays.copyOf(a, Math.max(n, a.length * 2));
    }
}
