package io.github.bulixengine.core.l2_document.css.computed_style;

import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;
import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyIds;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.property_grammar.ValueGrammar;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssPropertyIndex;
import io.github.bulixengine.core.l2_document.css.css_syntax.NumberScan;
import io.github.bulixengine.core.l2_document.css.property_values.color.ColorParser;
import io.github.bulixengine.core.l2_document.css.property_values.color.CssColor;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssExprs;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssMath;
import io.github.bulixengine.core.l2_document.css.property_values.text_and_font.FontValues;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthUnits;

/**
 * 生成された型付き群の構築が、算出スタイルから 1 つの宣言を解く読み口。宣言が無い（または {@code cs} が null）ときは
 * {@link PropertyRegistry} の初期値を使う。解き方は旧 {@code ComputedStyle} の型付き読み取りと同じ。
 *
 * <p>値は解析のときに型付きにした {@link SpecifiedValue} で、長さ・キーワード・色は詰めた形をそのまま読む（BX-240B。字句を解き直すのは、
 * 式を持つ長さなど詰めた形を持たない値だけ）。</p>
 */
public final class StyleReader {
    private StyleReader() {}

    /** 型付き群の構築が宣言を読むための最小限の入力（{@link StyleTable} やマップからのアダプタ）。 */
    public interface Source {
        SpecifiedValue value(int id);
        float fontSizePx();
        float rootFontSizePx();

        /** ルートの行の高さ（{@code rlh} の基準）。群の値を直に組む入力は、ルートの字の {@code normal}。 */
        default float rootLineHeightPx() {
            return LengthUnits.normalLineHeight(rootFontSizePx());
        }

        /** 要素自身が宣言した言語（{@code ElementLanguage#own}。未指定は null、空文字は不明の明示）。 */
        default String language() {
            return null;
        }

        default String get(int id) {
            SpecifiedValue v = value(id);
            return v != null ? v.text : null;
        }
    }

    private static String raw(Source cs, int id) {
        String t = cs != null ? cs.get(id) : null;
        return t != null ? t : PropertyIds.initial(id);
    }

    /** 長さ。宣言が無ければ {@link CssLength#UNDECLARED}（0 px に解け、旧 {@code ComputedStyle#length} と同じ。「宣言があるか」を読み手が問える）。 */
    static long length(Source cs, int id, CssExprs.Builder exprs) {
        SpecifiedValue v = cs != null ? cs.value(id) : null;
        if (v == null) return CssLength.UNDECLARED;
        if (v.hasLength) return v.length;
        return v.math instanceof LengthResolver.CompiledLength e ? CssLength.expression(e, exprs) : CssLength.parse(v.text, exprs);
    }

    /**
     * 単位なしの数値。解けない値（{@code auto} など）は NaN。割合は 100 分の 1 の数（{@code opacity: 50%} は 0.5）、数式は解いて（BX-325 ③。
     * 以前は {@code calc()} も割合も NaN で、宣言が初期値に落ちていた）、文法の範囲へ丸め、{@code <integer>} は最も近い整数へ丸める
     * （CSS Values 4 §10.12・§10.9）。
     */
    static float number(Source cs, int id) {
        String t = raw(cs, id);
        if (t == null) return Float.NaN;
        String s = t.trim();
        if (s.isEmpty()) return Float.NaN;
        char c = s.charAt(0);
        float v;
        if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.') {
            v = (float) CssUnits.ratio(s);
            if (Float.isNaN(v)) return Float.NaN;
        } else {
            LengthResolver.Quantity q = math(cs, id);
            if (q == null) return Float.NaN;
            if (q.dimension() == LengthResolver.Dimension.NUMBER) v = (float) q.value();
            else if (q.dimension() == LengthResolver.Dimension.PERCENT) v = (float) q.value() / 100f;
            else return Float.NaN;
        }
        return NumberRanges.fit(id, v);
    }

    /**
     * 整数（{@code <integer>}。BX-313A）。{@code auto} と解けない値は {@link Style#NO_INTEGER}。字句の整数は桁を落とさずに読み、数式は解いて
     * 最も近い整数へ（半分は正の無限大の向き。CSS Values 4 §10.9）丸め、文法の範囲と int の範囲へ収める（§5.1。範囲の外の値は端へ）。
     * 以前は {@link #number} の {@code float} で読み、2^24 を超える隣の整数が同じ値になった。
     */
    static long integer(Source cs, int id) {
        String t = raw(cs, id);
        if (t == null) return Style.NO_INTEGER;
        String s = t.trim();
        if (s.isEmpty()) return Style.NO_INTEGER;
        char c = s.charAt(0);
        double v;
        if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.') {
            long exact = parseIntegerToken(s);
            if (exact != Style.NO_INTEGER) return NumberRanges.fitInteger(id, exact);
            try {
                v = Double.parseDouble(s);
            } catch (NumberFormatException e) {
                return Style.NO_INTEGER;
            }
        } else {
            LengthResolver.Quantity q = math(cs, id);
            if (q == null || q.dimension() != LengthResolver.Dimension.NUMBER) return Style.NO_INTEGER;
            v = q.value();
        }
        if (Double.isNaN(v)) return Style.NO_INTEGER;
        double r = Math.floor(v + 0.5);
        return NumberRanges.fitInteger(id, r >= Long.MAX_VALUE ? Long.MAX_VALUE : r <= Long.MIN_VALUE + 1 ? Long.MIN_VALUE + 1 : (long) r);
    }

    /** 符号と数字だけの字句（{@code <integer>} の字句）の値。桁が多すぎれば符号の向きの端。字句の整数でなければ {@link Style#NO_INTEGER}。 */
    private static long parseIntegerToken(String s) {
        int i = 0, n = s.length();
        boolean neg = false;
        if (s.charAt(0) == '-' || s.charAt(0) == '+') {
            neg = s.charAt(0) == '-';
            i = 1;
        }
        if (i == n) return Style.NO_INTEGER;
        long v = 0;
        for (; i < n; i++) {
            char d = s.charAt(i);
            if (d < '0' || d > '9') return Style.NO_INTEGER;
            if (v < 1_000_000_000_000L) v = v * 10 + (d - '0'); // int の範囲を超えたら先は読まない（後で端へ丸める）
        }
        return neg ? -v : v;
    }

    /** 数の値が数式（宣言の値を作ったときに読んだ木）なら、割合を割合のまま解いた量。数式でなければ null。 */
    private static LengthResolver.Quantity math(Source cs, int id) {
        SpecifiedValue v = cs != null ? cs.value(id) : null;
        return v != null && v.math instanceof CssMath.Node n ? CssMath.evaluate(n, CssMath.Env.PERCENT_AS_IS) : null;
    }

    /** 数の型のプロパティの値の範囲と整数か（宣言の表の文法から 1 回だけ読む）。 */
    private static final class NumberRanges {
        private static final float[] MIN = new float[PropertyIds.count()];
        private static final float[] MAX = new float[MIN.length];
        private static final boolean[] INTEGER = new boolean[MIN.length];

        static {
            java.util.Arrays.fill(MIN, Float.NEGATIVE_INFINITY);
            java.util.Arrays.fill(MAX, Float.POSITIVE_INFINITY);
            for (PropertyRegistry.Property p : PropertyRegistry.all()) {
                if (p.grammar() == null || p.type() != PropertyRegistry.ValueType.NUMBER && p.type() != PropertyRegistry.ValueType.INTEGER) {
                    continue;
                }
                ValueGrammar.TypeRef t = ValueGrammar.numberType(p.grammar().root());
                if (t == null) continue;
                int id = PropertyIds.of(p.name());
                MIN[id] = (float) t.min();
                MAX[id] = (float) t.max();
                INTEGER[id] = t.name().equals("integer");
            }
            // opacity の算出値は [0, 1] に丸める（CSS Color 4 §3.2。文法は範囲の外の数も受ける）
            MIN[CssPropertyIndex.OPACITY] = 0f;
            MAX[CssPropertyIndex.OPACITY] = 1f;
        }

        /** 整数 {@code v} を文法の範囲と int の範囲へ収める。 */
        static long fitInteger(int id, long v) {
            long lo = Math.max(Integer.MIN_VALUE, MIN[id] == Float.NEGATIVE_INFINITY ? Integer.MIN_VALUE : (long) Math.ceil(MIN[id]));
            long hi = Math.min(Integer.MAX_VALUE, MAX[id] == Float.POSITIVE_INFINITY ? Integer.MAX_VALUE : (long) Math.floor(MAX[id]));
            return Math.max(lo, Math.min(hi, v));
        }

        static float fit(int id, float v) {
            if (Float.isNaN(v)) return v;
            if (INTEGER[id]) v = (float) Math.floor(v + 0.5);
            return Math.max(MIN[id], Math.min(MAX[id], v));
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
     * 以前の書き方なら表を作らない（BX-317B）。
     */
    static CssColor[] colorSpace(CssColor[] spaces, int size, int at, Source cs, int id, CssColor inherited) {
        CssColor c = inherited;
        if (isDeclared(cs, id)) {
            SpecifiedValue v = cs.value(id);
            c = v.hasColor ? (CssColor) v.typed : CssColor.of(v.text);
        }
        if (c == null) return spaces;
        CssColor[] out = spaces != null ? spaces : new CssColor[size];
        out[at] = c;
        return out;
    }

    /**
     * 型付きの値。宣言が無い・解けないなら null。解く口は {@link TypedValues} が添字で選ぶ。呼ぶ側から解く口を渡すと、起動のたびに呼ぶ所の数だけ
     * ラムダのクラスを作り、文書が使わない値の型まで読み込む。
     */
    @SuppressWarnings("unchecked")
    static <T> T typed(Source cs, int id) {
        SpecifiedValue v = cs != null ? cs.value(id) : null;
        if (v == null) return null;
        // 宣言の値を作ったときに解いた型（TypedValues が同じ口で解く）。全域キーワード・var() の値だけ字句から解く
        return (T) (v.typed != null ? v.typed : TypedValues.parse(id, v.text, null));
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
        return parsed != null ? parsed : (E) PropertyIds.initialKeyword(id);
    }

    /** 揃えの宣言の {@code safe}・{@code unsafe} 修飾（{@link CssKeywords#parse} が落とす情報を補う）。 */
    static io.github.bulixengine.core.l2_document.css.keyword_types.OverflowPosition overflowPosition(Source cs, int id) {
        String raw = cs != null ? cs.get(id) : null;
        if (raw == null) return io.github.bulixengine.core.l2_document.css.keyword_types.OverflowPosition.NONE;
        String t = raw.trim();
        if (startsWithWord(t, "safe")) return io.github.bulixengine.core.l2_document.css.keyword_types.OverflowPosition.SAFE;
        if (startsWithWord(t, "unsafe")) return io.github.bulixengine.core.l2_document.css.keyword_types.OverflowPosition.UNSAFE;
        return io.github.bulixengine.core.l2_document.css.keyword_types.OverflowPosition.NONE;
    }

    private static boolean startsWithWord(String t, String word) {
        int n = word.length();
        return t.regionMatches(true, 0, word, 0, n) && t.length() > n && Character.isWhitespace(t.charAt(n));
    }

    /**
     * 色 {@code id} の印 3 ビット（BX-328。生成した群が色ごとに 1 回呼ぶ）: 1 = 宣言がある、2 = 算出値が {@code currentcolor} か色の語
     * {@code keyword}（描くときに要素の色を使う）、4 = 色の語。宣言が無ければ {@code inherited}（継承する群の親の印。ほかは -1）、それも
     * 無ければ初期値が {@code currentcolor}（{@code initialCurrent}）かで決める。
     */
    static int colorMark(Source cs, int id, String keyword, boolean initialCurrent, int inherited) {
        if (!isDeclared(cs, id)) return inherited >= 0 ? inherited : initialCurrent ? 2 : 0;
        if (isKeyword(cs, id, "currentcolor")) return 3;
        return keyword != null && isKeyword(cs, id, keyword) ? 7 : 1;
    }

    /** 群の色空間の表 {@code spaces}（null は全て以前の書き方の sRGB）の {@code at} の値（差分が {@code equals} と同じ欄を比べる。BX-328）。 */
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

    /** {@code font-weight}（{@code bolder}・{@code lighter} は算出で親の太さから数にしてある）。 */
    static int fontWeight(Source cs, int id) {
        return FontValues.weight(raw(cs, id), FontStyle.NORMAL_WEIGHT);
    }

    /** 上位に {@code LH_*}、下位 32 bit に値（{@code ComputedStyle.LH_*} を返す）。 */
    static long lineHeightBits(Source cs, int id) {
        return lineHeightBits(raw(cs, id));
    }

    /**
     * {@link #lineHeightBits(Source, int)} の、値の字句 {@code text}（null は宣言なし）の版。算出値なので、長さは px だけ（{@code %} とほかの単位は
     * {@link ValueComputer#computedLineHeight} が px にしてある）。読めない値は {@code normal}。
     */
    static long lineHeightBits(String text) {
        String v = text == null ? "" : text.trim();
        byte kind = ComputedStyle.LH_NORMAL;
        float value = 0f;
        if (!v.isEmpty() && !v.equalsIgnoreCase("normal")) {
            int unitAt = NumberScan.unitStart(v);
            if (unitAt == v.length()) {
                kind = ComputedStyle.LH_NUMBER;
                value = (float) NumberScan.value(v, unitAt);
            } else if (unitAt > 0) {
                float px = (float) LengthUnits.px(NumberScan.value(v, unitAt), CssUnits.of(v, unitAt, v.length()), null);
                if (!Float.isNaN(px)) {
                    kind = ComputedStyle.LH_PX;
                    value = px;
                }
            }
        }
        return lineHeightBits(kind, value);
    }

    /** 解いた {@code line-height}（種類と値）を {@link #lineHeightBits(Source, int)} と同じ配置にする（継承の型付きの写し）。 */
    static long lineHeightBits(byte kind, float value) {
        return ((long) (kind & 0xFF) << 32) | (Float.floatToRawIntBits(value) & 0xFFFFFFFFL);
    }

    static float lineHeightValue(Source cs, int id) {
        return Float.intBitsToFloat((int) lineHeightBits(cs, id));
    }
}
