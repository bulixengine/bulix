package io.github.bulixengine.core.l2_document.css.property_values.length_and_calc;

import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;
import io.github.bulixengine.core.l1_base.text.text_types.BitmapFontFace;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.ParsedValue;
import java.util.List;
import java.util.Map;

/**
 * 長さの単位（CSS Values 4 §6）を px に換算する、ただ 1 つの所（BX-399A）。単位の名前と性質の表は {@link CssUnits}、換算の基準は
 * {@link UnitBasis} が持つ。
 *
 * <p>算出の段（{@code ValueComputer}）が、要素の宣言の全ての単位をここで px にする。後の段（箱・配置・描画）へ渡る長さは、px・{@code %}・
 * その 2 つの式だけで（{@link CssLength}・{@link LengthResolver.CompiledLength}）、ほかの単位を表せない。基準の揃わない所で解いた値は、次の段の
 * 鍵に理由が残らず、基準が変わっても直らないので、単位を後の段へ持ち越さない。</p>
 *
 * <p>何が壊れていたか: 換算が 5 か所に写されていた（ここの前身・詰めた長さの {@code resolveLength}・{@code CompiledLength#resolve}・SVG の長さ・
 * {@code line-height}）。ビューポートの単位だけは単位のまま後の段へ渡し、36 か所がそれぞれの基準で解いたので、基準を渡し忘れた所は 0 に
 * なった（{@code letter-spacing: 1vw}）。</p>
 */
public final class LengthUnits {
    private LengthUnits() { }

    /** 字形を測れないときの {@code ch}・{@code ex} の em に対する比（CSS Values 4 §6.1.1 の 0.5em）。 */
    private static final float GLYPH_FALLBACK_EM = 0.5f;

    /** ビットマップフォントの大文字の高さ（em 比）。{@code cap} の値。 */
    private static final float CAP_HEIGHT_EM = BitmapFontFace.DEFAULT_ASCENT / BitmapFontFace.DEFAULT_UNITS_PER_EM;

    /** {@code line-height: normal} の行の高さ（em 比）。{@code lh} の既定値。 */
    private static final float NORMAL_LINE_HEIGHT_EM = (BitmapFontFace.DEFAULT_ASCENT + BitmapFontFace.DEFAULT_DESCENT) / BitmapFontFace.DEFAULT_UNITS_PER_EM
            + BitmapFontFace.DEFAULT_LINE_GAP_RATIO;

    /** 字の大きさ {@code fontSize}（px）の {@code line-height: normal} の行の高さ（px）。 */
    public static float normalLineHeight(float fontSize) {
        return fontSize * NORMAL_LINE_HEIGHT_EM;
    }

    /** 字形を測れないときの、字の大きさ {@code fontSize}（px）の {@code ch}・{@code ex}（px）。 */
    public static float unmeasuredGlyph(float fontSize) {
        return fontSize * GLYPH_FALLBACK_EM;
    }

    /** 単位 {@code unit} の長さ {@code n} の px。長さの単位でない・知らない単位なら NaN。 */
    public static double px(double n, String unit, UnitBasis basis) {
        return px(n, CssUnits.of(unit), basis);
    }

    /**
     * 単位 {@code unit} の長さ {@code n} の px。長さの単位でない（null を含む）か、基準が分からない（{@code basis} が null で、絶対の長さでない）
     * なら NaN。倍精度のまま返し、丸めは使う側が 1 度だけ行う: CSS の長さは {@code float}（切りのよい値が、丸めの重なりで配置の 1/64px の境を
     * 跨がない）、SVG は倍精度のまま描く（{@code 80pt} の辺が、変換の後で隣の図形の辺とずれない）。
     */
    public static double px(double n, CssUnits.Unit unit, UnitBasis basis) {
        return unit == null || unit.category != CssUnits.Category.LENGTH ? Double.NaN : n * perUnit(unit, basis);
    }

    /**
     * 数式（{@code calc()}・{@code max()} ほか）の字句 {@code text} の値: 長さは px、単位の無い数はその数。{@code %} は {@code percentBase} に対して。
     * 数式でない・型の合わない式・基準の分からない単位は NaN。
     */
    public static double math(String text, double percentBase, UnitBasis basis) {
        List<CssSyntax.ComponentValue> values = CssSyntax.trim(CssSyntax.parseComponentValues(text));
        if (values.size() != 1 || !(values.getFirst() instanceof CssSyntax.Function f)) return Double.NaN;
        LengthResolver.Quantity q = CssMath.evaluate(f, new CssMath.Env((float) percentBase, basis, Map.of()));
        return q == null || q.dimension() != LengthResolver.Dimension.LENGTH && q.dimension() != LengthResolver.Dimension.NUMBER ? Double.NaN : q.value();
    }

    /**
     * 値の字句 {@code value} の中の、px のほかの長さの単位を基準 {@code basis} で px にした字句（無ければ {@code value} のまま。null は null）。
     * 要素の宣言は {@code ValueComputer} が算出する。算出を通らない値（名前で引く規則〔{@code NamedRules}〕と SVG の中の宣言）がここを呼ぶ。
     */
    public static String computed(String value, UnitBasis basis) {
        return value == null || !UnitText.hasAbsolutizableUnit(value) ? value : UnitText.absolutizeUnits(ParsedValue.parse(value), basis).text();
    }

    /**
     * 長さの単位 {@code u} の 1 つぶんの px。
     *
     * <p>ビューポートは動的なツールバーを持たないので、{@code sv*}・{@code lv*}・{@code dv*} は {@code v*} と同じ。{@code vi}・{@code vb} は要素の、
     * {@code cqi}・{@code cqb} はコンテナの書字方向で幅・高さに決まる。{@code cq*} はコンテナの寸法の 1% で、コンテナが答えられない軸は小ビュー
     * ポートの単位に戻る（CSS Contain 3 §7）。根の字の {@code rex}・{@code rch}・{@code rcap}・{@code ric} は根の字の大きさの比。</p>
     */
    public static double perUnit(CssUnits.Unit u, UnitBasis b) {
        if (u.basis == CssUnits.Basis.ABSOLUTE) return u.factor;
        if (b == null) return Double.NaN;
        return switch (u.basis) {
            case ABSOLUTE -> u.factor;
            case FONT -> switch (u.metric) {
                case EM, IC -> b.fontSize();
                case EX -> b.glyphs() != null ? b.glyphs().ex() : b.fontSize() * GLYPH_FALLBACK_EM;
                case CH -> b.glyphs() != null ? b.glyphs().ch() : b.fontSize() * GLYPH_FALLBACK_EM;
                case CAP -> b.fontSize() * CAP_HEIGHT_EM;
                case LH -> b.lineHeight();
            };
            case ROOT_FONT -> switch (u.metric) {
                case EM, IC -> b.rootFontSize();
                case EX, CH -> unmeasuredGlyph(b.rootFontSize());
                case CAP -> b.rootFontSize() * CAP_HEIGHT_EM;
                case LH -> b.rootLineHeight();
            };
            case VIEWPORT -> axisPercent(CssUnits.physical(u.axis, b.vertical()), b.viewportW(), b.viewportH());
            case CONTAINER -> axisPercent(CssUnits.physical(u.axis, b.containerVertical()),
                    Float.isNaN(b.containerW()) ? b.viewportW() : b.containerW(), Float.isNaN(b.containerH()) ? b.viewportH() : b.containerH());
        };
    }

    private static double axisPercent(CssUnits.Axis axis, double w, double h) {
        return switch (axis) {
            case WIDTH -> w / 100;
            case HEIGHT -> h / 100;
            case MIN -> Math.min(w, h) / 100;
            default -> Math.max(w, h) / 100;
        };
    }
}
