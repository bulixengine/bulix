package com.nishiyu.enderframelib.core.text.font;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * OpenType の配置の表（GSUB・GPOS）に共通の読み口（OpenType 1.9 の「Common Table Formats」。M8-6 ③）: 文字体系と言語から機能の
 * lookup を選び、Coverage・ClassDef を引き、GDEF の字形の種類で lookup が飛ばす字を決める。表は書体の写しの {@link ByteBuffer} を
 * 読むだけで写さない。壊れた表は読む側が {@link RuntimeException} を受けて「無い」として扱う。
 */
final class OtLayout {

    /** GDEF の字形の種類（GlyphClassDef）。 */
    static final int CLASS_BASE = 1, CLASS_LIGATURE = 2, CLASS_MARK = 3;

    final ByteBuffer t;
    private final int scriptList, featureList, lookupList;
    final Gdef gdef;

    private OtLayout(ByteBuffer table, Gdef gdef) {
        this.t = table;
        this.scriptList = u16(table, 4);
        this.featureList = u16(table, 6);
        this.lookupList = u16(table, 8);
        this.gdef = gdef;
    }

    /** 表（無ければ null）から作る。版が 1 でない・短い表は null。 */
    static OtLayout of(ByteBuffer table, Gdef gdef) {
        if (table == null || table.capacity() < 10) return null;
        ByteBuffer b = table.slice().order(ByteOrder.BIG_ENDIAN);
        if (u16(b, 0) != 1) return null;
        try {
            OtLayout l = new OtLayout(b, gdef);
            return l.lookupCount() == 0 ? null : l;
        } catch (RuntimeException e) {
            return null;
        }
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
    int[][] lookupsFor(int script, int lang, int[] tags, int[] values) {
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
        int cls = gdef.glyphClass(g);
        if ((flag & 0x2) != 0 && cls == CLASS_BASE) return true;
        if ((flag & 0x4) != 0 && cls == CLASS_LIGATURE) return true;
        if (cls == CLASS_MARK) {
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

    static int tag(String s) {
        return (s.charAt(0) << 24) | (s.charAt(1) << 16) | (s.charAt(2) << 8) | s.charAt(3);
    }

    /** GDEF（字形の種類・マークの組・マークの集合）。無い表の欄は 0。 */
    static final class Gdef {
        private final ByteBuffer t;
        private final int glyphClassDef, markAttachClassDef, markGlyphSets;

        private Gdef(ByteBuffer t) {
            this.t = t;
            this.glyphClassDef = u16(t, 4);
            this.markAttachClassDef = u16(t, 10);
            int minor = u16(t, 2);
            this.markGlyphSets = minor >= 2 && t.capacity() >= 14 ? u16(t, 12) : 0;
        }

        static Gdef of(ByteBuffer table) {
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

        boolean isMark(int g) {
            return glyphClass(g) == CLASS_MARK;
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
