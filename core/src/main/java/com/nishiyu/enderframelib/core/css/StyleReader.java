package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.model.CssKeywords;

/**
 * 生成された型付き群の構築が、算出スタイルから 1 つの宣言を解く読み口。宣言が無い（または {@code cs} が null）ときは
 * {@link PropertyRegistry} の初期値を使う。解き方は旧 {@code ComputedStyle} の型付き読み取りと同じ。
 *
 * <p>値は解析のときに型付きにした {@link SpecifiedValue} で、長さ・キーワード・色は詰めた形をそのまま読む（M5-8b。字句を解き直すのは、
 * 式を持つ長さなど詰めた形を持たない値だけ）。</p>
 */
final class StyleReader {
    private StyleReader() {}

    /** 型付き群の構築が宣言を読むための最小限の入力（{@link StyleTable} やマップからのアダプタ）。 */
    interface Source {
        SpecifiedValue value(int id);
        float fontSizePx();
        float rootFontSizePx();

        default String get(int id) {
            SpecifiedValue v = value(id);
            return v != null ? v.text : null;
        }
    }

    private static String raw(Source cs, int id) {
        String t = cs != null ? cs.get(id) : null;
        return t != null ? t : ComputedStyle.initialOf(id);
    }

    /** 長さ。宣言が無ければ {@link CssLength#UNDECLARED}（0 px に解け、旧 {@code ComputedStyle#length} と同じ。「宣言があるか」を読み手が問える）。 */
    static long length(Source cs, int id, CssExprs.Builder exprs) {
        SpecifiedValue v = cs != null ? cs.value(id) : null;
        if (v == null) return CssLength.UNDECLARED;
        return v.hasLength ? v.length : CssLength.parse(v.text, exprs);
    }

    /** 単位なしの数値。解けない値（{@code auto} など）は NaN。 */
    static float number(Source cs, int id) {
        String t = raw(cs, id);
        if (t == null) return Float.NaN;
        String s = t.trim();
        if (s.isEmpty()) return Float.NaN;
        char c = s.charAt(0);
        if ((c < '0' || c > '9') && c != '-' && c != '+' && c != '.') return Float.NaN;
        try {
            return Float.parseFloat(s);
        } catch (NumberFormatException e) {
            return Float.NaN;
        }
    }

    static int color(Source cs, int id) {
        SpecifiedValue v = cs != null ? cs.value(id) : null;
        if (v != null && v.hasColor) return v.color;
        String t = raw(cs, id);
        if (t == null || "currentcolor".equalsIgnoreCase(t) || "auto".equalsIgnoreCase(t)) return 0;
        return ColorParser.parseColor(t);
    }

    /**
     * 色 {@code id} の算出値を {@code rgb()} で書けないとき（{@link CssColor}）、群の表 {@code spaces}（大きさ {@code size}、
     * まだ無ければ null）の {@code at} に置いて返す。宣言が無ければ {@code inherited}（継承する群の親の値、ほかは null）。どの色も
     * 以前の書き方なら表を作らない（M7-2b）。
     */
    static CssColor[] colorSpace(CssColor[] spaces, int size, int at, Source cs, int id, CssColor inherited) {
        CssColor c = isDeclared(cs, id) ? CssColor.of(cs.get(id)) : inherited;
        if (c == null) return spaces;
        CssColor[] out = spaces != null ? spaces : new CssColor[size];
        out[at] = c;
        return out;
    }

    /** 型付きの値（{@code parse} で字句を 1 回だけ解く）。宣言が無い・解けないなら null。 */
    static <T> T typed(Source cs, int id, java.util.function.Function<String, T> parse) {
        String t = cs != null ? cs.get(id) : null;
        return t != null ? parse.apply(t) : null;
    }

    /** 文字列のまま持つ値。宣言が無ければ null（旧 {@code ComputedStyle#get} と同じ。呼び出し側が既定値を決める）。 */
    static String text(Source cs, int id) {
        return cs != null ? cs.get(id) : null;
    }

    /** キーワードの値。宣言が無い・解けないなら初期値（添字の表から引く。名前で登録表を引き直さない）。 */
    @SuppressWarnings("unchecked")
    static <E extends Enum<E> & CssKeywords.Keyword> E keyword(Source cs, int id, Class<E> type) {
        SpecifiedValue v = cs != null ? cs.value(id) : null;
        if (v != null && type.isInstance(v.keyword)) return (E) v.keyword;
        E parsed = CssKeywords.parse(type, v != null ? v.text : null);
        return parsed != null ? parsed : (E) ComputedStyle.initialKeywordOf(id);
    }

    /** 揃えの宣言に {@code safe } 修飾が付いているか（{@link CssKeywords#parse} が落とす情報を補う）。 */
    static boolean isSafeKeyword(Source cs, int id) {
        String raw = cs != null ? cs.get(id) : null;
        if (raw == null) return false;
        String t = raw.trim();
        return t.regionMatches(true, 0, "safe", 0, 4) && t.length() > 4 && Character.isWhitespace(t.charAt(4));
    }

    /**
     * 色 {@code id} の印 3 ビット（M7-6。生成した群が色ごとに 1 回呼ぶ）: 1 = 宣言がある、2 = 算出値が {@code currentcolor} か色の語
     * {@code keyword}（描くときに要素の色を使う）、4 = 色の語。宣言が無ければ {@code inherited}（継承する群の親の印。ほかは -1）、それも
     * 無ければ初期値が {@code currentcolor}（{@code initialCurrent}）かで決める。
     */
    static int colorMark(Source cs, int id, String keyword, boolean initialCurrent, int inherited) {
        if (!isDeclared(cs, id)) return inherited >= 0 ? inherited : initialCurrent ? 2 : 0;
        if (isKeyword(cs, id, "currentcolor")) return 3;
        return keyword != null && isKeyword(cs, id, keyword) ? 7 : 1;
    }

    /** 群の色空間の表 {@code spaces}（null は全て以前の書き方の sRGB）の {@code at} の値（差分が {@code equals} と同じ欄を比べる。M7-6）。 */
    static CssColor colorSpaceAt(CssColor[] spaces, int at) {
        return spaces != null ? spaces[at] : null;
    }

    /** 宣言の値がキーワード {@code keyword} そのものか（大文字小文字・前後の空白は無視）。 */
    static boolean isKeyword(Source cs, int id, String keyword) {
        String raw = cs != null ? cs.get(id) : null;
        return raw != null && keyword.equalsIgnoreCase(raw.trim());
    }

    static boolean isDeclared(Source cs, int id) {
        return cs != null && cs.value(id) != null;
    }

    static int fontWeight(Source cs, int id) {
        String t = raw(cs, id);
        return ValueKeywords.numericFontWeight(t == null ? "normal" : t);
    }

    /** 上位に {@code LH_*}、下位 32 bit に値（{@code ComputedStyle.LH_*} を返す）。 */
    static long lineHeightBits(Source cs, int id) {
        String v = raw(cs, id);
        v = v == null ? "" : v.trim();
        byte kind = ComputedStyle.LH_NORMAL;
        float value = 0f;
        if (!v.isEmpty() && !v.equalsIgnoreCase("normal")) {
            try {
                if (v.endsWith("px")) {
                    value = Float.parseFloat(v.substring(0, v.length() - 2).trim());
                    kind = ComputedStyle.LH_PX;
                } else if (v.endsWith("%")) {
                    value = Float.parseFloat(v.substring(0, v.length() - 1).trim()) / 100f;
                    kind = ComputedStyle.LH_PERCENT;
                } else if (v.endsWith("em")) {
                    value = Float.parseFloat(v.substring(0, v.length() - 2).trim());
                    kind = ComputedStyle.LH_EM;
                } else {
                    value = Float.parseFloat(v);
                    kind = ComputedStyle.LH_NUMBER;
                }
            } catch (NumberFormatException e) {
                kind = ComputedStyle.LH_NORMAL;
                value = 0f;
            }
        }
        return ((long) (kind & 0xFF) << 32) | (Float.floatToRawIntBits(value) & 0xFFFFFFFFL);
    }

    /** 解いた {@code line-height}（種類と値）を {@link #lineHeightBits(Source, int)} と同じ配置にする（継承の型付きの写し）。 */
    static long lineHeightBits(byte kind, float value) {
        return ((long) (kind & 0xFF) << 32) | (Float.floatToRawIntBits(value) & 0xFFFFFFFFL);
    }

    static float lineHeightValue(Source cs, int id) {
        return Float.intBitsToFloat((int) lineHeightBits(cs, id));
    }
}
