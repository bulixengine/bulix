package io.github.bulixengine.core.l2_document.css.computed_style;

import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyIds;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssWideKeyword;
import io.github.bulixengine.core.l2_document.css.css_syntax.ParsedValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.Substitutions;
import io.github.bulixengine.core.l2_document.css.property_values.color.ColorParser;
import io.github.bulixengine.core.l2_document.css.property_values.color.CssColor;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssExprs;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssMath;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitText;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.ViewportUnits;

/**
 * 1 つの宣言の値を、解析のときに 1 回だけ型付きにした不変の値（BX-240B）。カスケードの表（{@link StyleTable}）はこれを添字で持ち、
 * 算出（{@link ValueComputer}）と群の構築（{@link StyleReader}）は文字列を解き直さずに読む。
 *
 * <p>規則の宣言は解析のときに作り、照合した全ての要素が同じ値を共有する。要素ごとに作るのは、要素に依って値が変わるもの
 * （{@code em} などの単位を px に解いた値・{@code var()} を置き換えた値・論理プロパティを写した値）だけ。</p>
 *
 * <p>型付きの形はプロパティの種類（{@link #kindOf}）で決まる: 長さは {@link CssLength} の詰めた値（式を持つ値は持たない）、
 * キーワードの値は {@link CssKeywords} の enum、色は ARGB。字句から分かる事実（全域キーワード・{@code var()}・ビューポートの単位・
 * 算出で書き換わる単位・{@code currentcolor}）も、ここで 1 回だけ求める。群が型で持つ値（{@code Storage.VALUE}。変形・フィルタ・
 * {@code clip-path}・画像の層ほか）も、ここで 1 回だけ型にする（{@link TypedValues}。BX-323A）。</p>
 */
public final class SpecifiedValue {
    static final byte K_NONE = 0, K_LENGTH = 1, K_KEYWORD = 2, K_COLOR = 3, K_NUMBER = 4;

    /** 値の字句（宣言のまま）。 */
    public final String text;
    /** 値が CSS 全域キーワードならその種別、でなければ null。 */
    public final CssWideKeyword wide;
    /** 値がビューポート・コンテナの単位、{@code var()}、{@code env()} を使い得るか（{@link ViewportUnits#inValue}）。 */
    final boolean viewport;
    /** 値が {@code var()} を含むか（要素ごとに置き換える）。 */
    public final boolean hasVar;
    /** 算出で px に解く単位（{@code em}・{@code rem}・コンテナの単位・絶対長さ）を含むか（{@link UnitText#absolutizeUnits}）。 */
    final boolean absolutize;
    /** 書字方向で軸の決まる単位（{@code vi}・{@code vb}・{@code cqi}・{@code cqb}）を含むか（BX-325 ①。親の書字方向が変われば解き直す）。 */
    final boolean writingAxis;
    /** 値の中に {@code currentcolor} の語があるか。 */
    final boolean currentColor;
    /** 長さの詰めた値（{@link #hasLength} のときだけ意味を持つ）。 */
    final long length;
    final boolean hasLength;
    /** キーワードの値（プロパティがキーワードだけを取り、値が解けたとき）。 */
    final Enum<?> keyword;
    /** 色の ARGB（{@link #hasColor} のときだけ意味を持つ）。 */
    final int color;
    final boolean hasColor;
    /**
     * 群が型で持つ値（{@link TypedValues#parse}）。型で持たないプロパティ・全域キーワードは null。色は {@code rgb()} で書けないときの
     * {@link CssColor}。{@code var()} を含む値は型が決まらないので、{@link #base} だけを持つ。
     */
    public final Object typed;
    /** 値が数式なら読み終えた式（長さは {@code LengthResolver.CompiledLength}、数は {@link CssMath.Node}）。ほかは null。 */
    final Object math;
    /**
     * 算出で字句を書き換える値（{@link #absolutize}・{@link #currentColor}）の読んだ列（{@link ValueComputer} が列のまま書き換える）。ほかの値と、
     * 字句から作った値は null（持ち続けない）。
     */
    final java.util.List<CssSyntax.ComponentValue> values;

    private static final byte[] KIND = new byte[PropertyIds.count()];
    @SuppressWarnings("rawtypes")
    private static final Class[] KEYWORD_TYPE = new Class[PropertyIds.count()];

    static {
        for (int id = 0; id < KIND.length; id++) {
            PropertyRegistry.Property p = PropertyRegistry.get(PropertyIds.name(id));
            if (p == null || p.isShorthand()) continue;
            if (p.keywords() != null) {
                KIND[id] = K_KEYWORD;
                KEYWORD_TYPE[id] = p.keywords();
            } else if (p.type() == PropertyRegistry.ValueType.COLOR) {
                KIND[id] = K_COLOR;
            } else if (p.type() == PropertyRegistry.ValueType.LENGTH || p.type() == PropertyRegistry.ValueType.LENGTH_PERCENTAGE) {
                KIND[id] = K_LENGTH;
            } else if (p.type() == PropertyRegistry.ValueType.NUMBER || p.type() == PropertyRegistry.ValueType.INTEGER) {
                KIND[id] = K_NUMBER;
            }
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private SpecifiedValue(int id, String text, boolean computed) {
        this(id, text, null, computed);
    }

    /** {@code values} は読んだ値（null なら字句から読む）。 */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private SpecifiedValue(int id, String text, java.util.List<CssSyntax.ComponentValue> values, boolean computed) {
        this.text = text;
        this.wide = computed ? null : CssWideKeyword.of(text);
        this.hasVar = !computed && Substitutions.resolvable(text);
        this.viewport = ViewportUnits.inValue(text);
        this.absolutize = !computed && wide == null && UnitText.hasAbsolutizableUnit(text);
        this.currentColor = wide == null && UnitText.mentionsCurrentColor(text);
        // 写し: 宣言の列は大きな列の一部のことがある
        this.values = values != null && (absolutize || currentColor) && !hasVar ? java.util.List.copyOf(values) : null;
        this.writingAxis = absolutize && UnitText.hasWritingAxisUnit(text, values);
        byte kind = id >= 0 ? KIND[id] : K_NONE;
        boolean typed = wide == null && !hasVar;
        long len = 0L;
        boolean hasLen = false;
        Enum<?> kw = null;
        int argb = 0;
        boolean hasCol = false;
        Object math = null;
        CssColor space = null;
        if (typed && kind == K_LENGTH) {
            // em などを含む値も詰められる（font-size の算出が読む。群の構築に届く値は算出で px にしてある）
            CssExprs.Builder scratch = new CssExprs.Builder();
            long v = CssLength.parse(text, scratch, values);
            if (!CssLength.isCalc(v)) {
                len = v;
                hasLen = true;
            } else {
                math = scratch.last();
            }
        } else if (typed && kind == K_NUMBER) {
            if (text.indexOf('(') > 0) math = CssMath.parse(CssSyntax.trim(CssSyntax.valuesOf(text, values)));
        } else if (typed && kind == K_KEYWORD) {
            kw = CssKeywords.parse((Class) KEYWORD_TYPE[id], text);
        } else if (typed && kind == K_COLOR && !currentColor) {
            String t = text.trim();
            if (!"auto".equalsIgnoreCase(t)) { // outline-color: auto は currentcolor と同じに描く
                argb = values != null ? ColorParser.parseColor(t, values) : ColorParser.parseColor(t);
                hasCol = true;
                space = CssColor.of(t, values);
            }
        }
        this.length = len;
        this.hasLength = hasLen;
        this.keyword = kw;
        this.color = argb;
        this.hasColor = hasCol;
        this.math = math;
        this.typed = space != null ? space : typed && id >= 0 ? TypedValues.parse(id, text, values) : null;
    }

    /** 添字 {@code id} のプロパティ（未登録の名前は {@code PropertyIds.NONE}）の値 {@code text}。null は null。 */
    public static SpecifiedValue of(int id, String text) {
        return text == null ? null : new SpecifiedValue(id, text, false);
    }

    /** 読んだ値 {@code value}（解析した宣言・展開した値）の型付きの値。字句を読み直さない。 */
    public static SpecifiedValue of(int id, ParsedValue value) {
        return new SpecifiedValue(id, value.text(), value.values(), false);
    }

    /**
     * 算出値（要素ごとに解いた値・親の算出値・初期値）。算出値は全域キーワード・{@code var()}・px に解く単位を持たないので、
     * それらの字句を走査しない（要素ごと・フレームごとに作る値の費用）。null は null。
     */
    static SpecifiedValue computed(int id, String text) {
        return text == null ? null : new SpecifiedValue(id, text, true);
    }

    /** {@link #computed(int, String)} の、列を書き換えた値 {@code value} の版（字句を読み直さない）。 */
    static SpecifiedValue computed(int id, ParsedValue value) {
        return new SpecifiedValue(id, value.text(), value.values(), true);
    }

    /** 型付きの値だけを {@code typed} に替えた写し（名前で引く規則を付けた値。{@code NamedRules}）。 */
    public SpecifiedValue withTyped(Object typed) {
        return new SpecifiedValue(this, typed);
    }

    private SpecifiedValue(SpecifiedValue v, Object typed) {
        this.text = v.text;
        this.values = v.values;
        this.wide = v.wide;
        this.hasVar = v.hasVar;
        this.viewport = v.viewport;
        this.absolutize = v.absolutize;
        this.currentColor = v.currentColor;
        this.writingAxis = v.writingAxis;
        this.length = v.length;
        this.hasLength = v.hasLength;
        this.keyword = v.keyword;
        this.color = v.color;
        this.hasColor = v.hasColor;
        this.math = v.math;
        this.typed = typed;
    }

    /**
     * {@code var()} を含む値の、置き換えた後に中の名前を数える基準（宣言を書いた CSS。{@code CssNames#base}）。頁から数える値と、{@code var()} の無い
     * 値（宣言のときに数え終えている）は null。
     */
    public String base() {
        return hasVar ? (String) typed : null;
    }

    /** 添字 {@code id} の初期値（登録表の初期値の字句。展開が書かれなかったロングハンドへ配る値を、宣言ごとに作らない）。無ければ null。 */
    static SpecifiedValue initial(int id) {
        return INITIAL[id];
    }

    /** 添字ごとの初期値（静的初期化で作った後は読むだけ。値は不変）。 */
    private static final SpecifiedValue[] INITIAL = new SpecifiedValue[KIND.length];

    static {
        for (int id = 0; id < INITIAL.length; id++) INITIAL[id] = computed(id, PropertyIds.initial(id));
    }

    static byte kindOf(int id) {
        return id >= 0 ? KIND[id] : K_NONE;
    }

    @Override
    public String toString() {
        return text;
    }
}
