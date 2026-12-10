package com.nishiyu.enderframelib.core.text.font;

import com.nishiyu.enderframelib.core.text.model.ZeroWidth;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 1 つの書体の面で文字の並びを字形の並びにする成形（M8-6 ③）: cmap で字形にし、GSUB（{@link Gsub}）で置き換え・合字・文脈を掛け、
 * 送り幅に詰め（{@link KerningTable}）を足し、GPOS のマーク（{@link GposMarks}）を付ける。掛ける機能は Chrome（HarfBuzz の既定の成形）と
 * 同じ {@code ccmp locl rlig liga clig calt rclt}（縦書きの正立は {@code vert}）と {@code mark mkmk}、それを
 * {@code font-variant-ligatures}・{@code font-feature-settings} の値（{@link com.nishiyu.enderframelib.core.text.model.FontStyle#features}）が
 * 上書きする。文字体系ごとの成形（アラビア文字の語頭・語中・語尾の形など）は {@link #scriptOf} が返す札で入口を分け、今は既定の成形だけを持つ。
 */
public final class OtShaper {
    private OtShaper() {}

    private static final int[] DEFAULT_GSUB = tags("ccmp", "locl", "rlig", "liga", "clig", "calt", "rclt");
    private static final int[] VERTICAL_GSUB = tags("vert");
    private static final int[] DEFAULT_GPOS = tags("mark", "mkmk");
    /** 字間を空けたときに止める任意の合字（CSS Text 3 §8.2）。 */
    private static final int[] OPTIONAL_LIGATURES = tags("liga", "clig", "dlig", "hlig", "calt");
    private static final int KERN = OtLayout.tag("kern");

    /**
     * 成形の結果（設計単位を px にした送り幅とずれ）。{@code kerns[i]} は字形 i の前に足す詰め（送り幅と分けて持ち、字ごとに測る経路と
     * 同じ順で足す。端数が 1/4 ピクセルの境をまたがない）。{@code dx}・{@code dy} はマークの位置を付けない並びでは null（全部 0）。
     */
    public record Shaped(int[] glyphs, int[] clusters, float[] advances, float[] kerns, float[] dx, float[] dy, int length) {}

    /**
     * 面 {@code face} の GSUB・GPOS の読み口と、解いた機能の要求（{@link Request}）ごとの lookup の並びの記憶（面ごと。計画書 §2.3 の L1。
     * 値は面の表と鍵だけで決まるので、並行して引いても同じ値になる）。鍵は作者の {@code font-feature-settings} の組み合わせで増え得るので、
     * {@link #LIMIT} 件を超えたら空にして数え直す（M8-8 ③。以前は文字列の鍵で上限が無く、手前に直前の 1 件の {@code volatile} の層があった）。
     */
    static final class FaceLayout {
        static final FaceLayout NONE = new FaceLayout(null, null);
        /** 1 つの面が覚える要求の数の上限。 */
        static final int LIMIT = 64;
        /** 掛ける lookup が無い要求の印（null は表に置けない）。 */
        private static final int[][] NO_LOOKUPS = new int[0][];
        final OtLayout gsub, gpos;
        final Gsub sub;
        final GposMarks marks;
        private final Map<Request, int[][]> lookups = new ConcurrentHashMap<>();

        FaceLayout(OtLayout gsub, OtLayout gpos) {
            this.gsub = gsub;
            this.gpos = gpos;
            this.sub = gsub != null ? new Gsub(gsub) : null;
            this.marks = gpos != null ? new GposMarks(gpos) : null;
        }

        /** {@code [GSUB の lookup, その値, GPOS のマークの lookup]}。どれも無ければ null（成形しない）。 */
        int[][] lookups(int script, String features, boolean vertical, boolean spaced) {
            if (gsub == null && gpos == null) return null;
            Request r = Request.of(script, features, vertical, spaced);
            int[][] hit = lookups.get(r);
            if (hit == null) {
                int[][] v = resolve(r);
                hit = v == null ? NO_LOOKUPS : v;
                if (lookups.size() >= LIMIT) lookups.clear();
                lookups.put(r, hit);
            }
            return hit == NO_LOOKUPS ? null : hit;
        }

        /** 覚えている要求の数（テストが上限と鍵の解き方を確かめる）。 */
        int remembered() {
            return lookups.size();
        }

        private int[][] resolve(Request r) {
            int[][] s = gsub != null ? gsub.lookupsFor(r.script, r.lang, r.subTags, r.subVals) : new int[][]{new int[0], new int[0]};
            int[] m = gpos != null ? gpos.lookupsFor(r.script, r.lang, DEFAULT_GPOS, r.posVals)[0] : new int[0];
            if (s[0].length == 0 && m.length == 0) return null;
            return new int[][]{s[0], s[1], m};
        }
    }

    /**
     * 解いた機能の要求（lookup の並びの記憶の鍵。値で等しい）: 文字体系と言語の札、GSUB に掛ける札とその値（既定の札の後に、既定に無い札で
     * 値が 0 でないものを現れた順に）、GPOS の既定の札（{@link #DEFAULT_GPOS}）の値。縦書きは {@code vert} の札、字間は任意の合字の値 0 に
     * 解けている。既定と同じ値の項目（{@code "liga" 1}・{@code "dlig" 0}）や詰め（{@code kern}。成形の外で掛ける）は既定の要求と同じ鍵になる。
     */
    static final class Request {
        final int script, lang;
        final int[] subTags, subVals, posVals;
        private final int hash;

        private Request(int script, int lang, int[] subTags, int[] subVals, int[] posVals) {
            this.script = script;
            this.lang = lang;
            this.subTags = subTags;
            this.subVals = subVals;
            this.posVals = posVals;
            this.hash = ((script * 31 + lang) * 31 + java.util.Arrays.hashCode(subTags)) * 31
                    + java.util.Arrays.hashCode(subVals) * 7 + java.util.Arrays.hashCode(posVals);
        }

        /** {@code features}（{@code "tag=値,..."}。後の項目が勝つ。null は既定）を解く。 */
        static Request of(int script, String features, boolean vertical, boolean spaced) {
            int[] subTags = vertical ? concat(DEFAULT_GSUB, VERTICAL_GSUB) : DEFAULT_GSUB.clone();
            int base = subTags.length;
            int[] subVals = ones(base);
            int[] posVals = ones(DEFAULT_GPOS.length);
            if (spaced) {
                for (int i = 0; i < base; i++) for (int o : OPTIONAL_LIGATURES) if (subTags[i] == o) subVals[i] = 0;
            }
            int lang = 0;
            if (features != null) {
                for (String part : features.split(",")) {
                    int eq = part.indexOf('=');
                    if (eq != 4) continue;
                    if (part.startsWith(com.nishiyu.enderframelib.core.text.model.FontFeatures.LANGUAGE)) {
                        if (part.length() == 9) lang = OtLayout.tag(part.substring(5));
                        continue;
                    }
                    int tag = OtLayout.tag(part.substring(0, 4));
                    int v;
                    try {
                        v = Integer.parseInt(part.substring(5));
                    } catch (NumberFormatException e) {
                        continue;
                    }
                    if (tag == KERN) continue;
                    int at = indexOf(DEFAULT_GPOS, tag);
                    if (at >= 0) {
                        posVals[at] = v;
                        continue;
                    }
                    at = indexOf(subTags, tag);
                    if (at < 0) {
                        subTags = concat(subTags, new int[]{tag});
                        subVals = java.util.Arrays.copyOf(subVals, subTags.length);
                        at = subTags.length - 1;
                    }
                    subVals[at] = v;
                }
            }
            // 既定に無い札で値が 0 のもの（掛けない）は落とす: 掛けない札を並べても lookup は同じ
            int keep = base;
            for (int i = base; i < subTags.length; i++) {
                if (subVals[i] == 0) continue;
                subTags[keep] = subTags[i];
                subVals[keep++] = subVals[i];
            }
            if (keep < subTags.length) {
                subTags = java.util.Arrays.copyOf(subTags, keep);
                subVals = java.util.Arrays.copyOf(subVals, keep);
            }
            return new Request(script, lang, subTags, subVals, posVals);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Request r && r.hash == hash && r.script == script && r.lang == lang
                    && java.util.Arrays.equals(r.subTags, subTags) && java.util.Arrays.equals(r.subVals, subVals)
                    && java.util.Arrays.equals(r.posVals, posVals);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    /**
     * {@code text} の {@code [start, end)} を面 {@code face} で成形する。掛ける lookup が無ければ null（呼ぶ側は字ごとの送り幅で測る）。
     *
     * @param features {@code FontStyle#features()}（null は既定）
     * @param kerning  詰めを掛けるか
     * @param spaced   字間が 0 でない（任意の合字を止める）
     * @param vertical 縦書きで正立させる（{@code vert}）
     */
    static Shaped shape(LoadedFace face, String text, int start, int end, float size, String features, boolean kerning,
                        boolean spaced, boolean vertical) {
        FaceLayout fl = face.layout();
        // @font-face の font-feature-settings はプロパティの値より先に掛ける（後に並べた項目が勝つ。CSS Fonts 4 §7.2）
        String own = face.record().features();
        if (own != null) features = features == null ? own : own + "," + features;
        int[][] lk = fl.lookups(scriptOf(text, start, end), features, vertical, spaced);
        if (lk == null) return null;
        GlyphRun b = new GlyphRun(end - start);
        for (int i = start; i < end; ) {
            int cp = text.codePointAt(i);
            // 既定で無視する字（SHY・書式文字）は字形を置かない（前後の字の合字・詰めを妨げない）。ZWJ・ZWNJ は合字を左右するので置く
            if (!ZeroWidth.is(cp) || cp == 0x200C || cp == 0x200D) b.add(face.glyphId(cp), i);
            i += Character.charCount(cp);
        }
        if (fl.sub != null && lk[0].length > 0) fl.sub.apply(b, lk[0], lk[1]);
        int n = b.length;
        // マークの位置を付けるときだけ設計単位の送り幅とずれを持つ（無ければ送り幅と詰めを px で直に。一時の確保を並びの数に比例させない）
        boolean positionMarks = fl.marks != null && lk[2].length > 0;
        boolean zeroMarks = fl.gpos != null && fl.gpos.gdef != null && positionMarks;
        int[] adv = positionMarks ? new int[n] : null;
        float upem = face.unitsPerEm();
        float[] fa = new float[n], fk = new float[n];
        for (int i = 0; i < n; i++) {
            int g = b.glyphs[i];
            int a = zeroMarks && fl.gpos.gdef.isMark(g) ? 0 : face.glyphAdvanceUnits(g);
            if (adv != null) adv[i] = a;
            fa[i] = a / upem * size; // em にしてから px にする（字ごとに測る経路の advanceEm × 大きさと同じ値）
        }
        if (kerning) {
            for (int i = 0, prev = -1; i < n; i++) {
                if (zeroMarks && fl.gpos.gdef.isMark(b.glyphs[i])) continue;
                if (ZeroWidth.is(text.codePointAt(b.clusters[i]))) continue; // ZWJ・ZWNJ は詰めの組を切らない
                if (prev >= 0) fk[i] = face.kerningUnits(b.glyphs[prev], b.glyphs[i]) / upem * size;
                prev = i;
            }
        }
        float[] fx = null, fy = null;
        if (positionMarks) {
            int[] dx = new int[n], dy = new int[n];
            fl.marks.apply(b, adv, dx, dy, lk[2], face.kerningTable());
            fx = new float[n];
            fy = new float[n];
            for (int i = 0; i < n; i++) {
                fx[i] = dx[i] / upem * size;
                fy[i] = -dy[i] / upem * size; // 設計単位は上が正、描く座標は下が正
            }
        }
        return new Shaped(n == b.glyphs.length ? b.glyphs : java.util.Arrays.copyOf(b.glyphs, n),
                n == b.clusters.length ? b.clusters : java.util.Arrays.copyOf(b.clusters, n), fa, fk, fx, fy, n);
    }

    /**
     * 並びの文字体系の OpenType の札（最初の強い字の文字体系）。共通の字だけの並び（数字・記号。リストの番号など）は、Chrome が内容の
     * 言語の文字体系を使うのに合わせて latn（書体に無ければ {@link OtLayout} が DFLT へ戻す）。
     */
    static int scriptOf(String text, int start, int end) {
        for (int i = start; i < end; ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            Character.UnicodeScript s;
            try {
                s = Character.UnicodeScript.of(cp);
            } catch (IllegalArgumentException e) {
                continue;
            }
            String tag = switch (s) {
                case LATIN -> "latn";
                case GREEK -> "grek";
                case CYRILLIC -> "cyrl";
                case ARABIC -> "arab";
                case HEBREW -> "hebr";
                case HAN -> "hani";
                case HIRAGANA, KATAKANA -> "kana";
                case HANGUL -> "hang";
                case THAI -> "thai";
                case DEVANAGARI -> "dev2";
                case BENGALI -> "bng2";
                case TAMIL -> "tml2";
                case ARMENIAN -> "armn";
                case GEORGIAN -> "geor";
                default -> null;
            };
            if (tag != null) return OtLayout.tag(tag);
        }
        return OtLayout.tag("latn");
    }

    private static int indexOf(int[] a, int v) {
        for (int i = 0; i < a.length; i++) if (a[i] == v) return i;
        return -1;
    }

    private static int[] ones(int n) {
        int[] a = new int[n];
        java.util.Arrays.fill(a, 1);
        return a;
    }

    private static int[] concat(int[] a, int[] b) {
        int[] r = java.util.Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    private static int[] tags(String... s) {
        int[] r = new int[s.length];
        for (int i = 0; i < s.length; i++) r[i] = OtLayout.tag(s[i]);
        return r;
    }
}
