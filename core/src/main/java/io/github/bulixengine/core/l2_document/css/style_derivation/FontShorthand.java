package io.github.bulixengine.core.l2_document.css.style_derivation;

import io.github.bulixengine.core.l2_document.css.element_state.ContainerBox;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import io.github.bulixengine.core.l2_document.css.property_grammar.ComputedShorthandForms;
import io.github.bulixengine.core.l2_document.css.property_grammar.ShorthandExpanders;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.ValueComputer;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssNumbers;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.ParsedValue;
import io.github.bulixengine.core.l2_document.css.property_values.text_and_font.FontValues;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthUnits;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitBasis;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.function.Supplier;

/**
 * 要素の宣言の外に書く {@code font} の一括指定（{@code CanvasRenderingContext2D.font}。HTML §4.12.5.1.4）を解いた書体。CSS の宣言と同じ展開
 * （{@link ShorthandExpanders#font}）と、同じ換算（{@link FontValues}・{@link LengthUnits}）で読み、大きさは px、行の高さは {@code normal} にする。
 *
 * @param cssText 書体の書き出し（{@code bold 20px serif}。大きさは px）
 * @param sizePx  字の大きさ（px。正）
 * @param weight  太さ（1〜1000）
 * @param italic  {@code font-style} が {@code normal} でないか
 * @param family  書体名の並び（書いたまま）
 */
public record FontShorthand(String cssText, float sizePx, int weight, boolean italic, String family) {

    /**
     * 相対の値の基準: 要素の算出値と、文書の根・ビューポート・問い合わせコンテナ。
     *
     * @param units  単位の基準（{@code em} は要素の字の大きさ）
     * @param weight 要素の太さ（{@code bolder}・{@code lighter} の基準）
     */
    public record Source(UnitBasis units, int weight) {

        /** 基準の要素が無い（文書に無い・描かれていない）ときの字の大きさ（HTML §4.12.5.1.4: 既定の {@code 10px sans-serif}）。 */
        private static final float DEFAULT_SIZE = 10;

        /**
         * 要素 {@code element}（算出値。無ければ null）の基準。{@code root} は根の要素の算出値（無ければ null）、{@code fonts} は {@code ch}・{@code ex}
         * を測る書体の解決。
         */
        public static Source of(@Nullable Style element, @Nullable Style root, int viewportW, int viewportH, ContainerBox container,
                                @Nullable FontResolver fonts) {
            float size = element != null ? element.inherited.fontSize : DEFAULT_SIZE;
            float rootSize = root != null ? root.inherited.fontSize : UnitBasis.DEFAULT_FONT_SIZE;
            float rootLine = root != null ? ValueComputer.lineHeightPx(root.inherited, rootSize) : LengthUnits.normalLineHeight(rootSize);
            ValueComputer.Context ctx = new ValueComputer.Context(element, size, rootSize, viewportW, viewportH, container.width(), container.height(),
                    rootLine, container.vertical(), fonts, element != null ? element.inherited.language : null);
            boolean vertical = element != null && WritingModes.isVertical(WritingModes.flowOf(element.inherited.writingMode));
            return new Source(ValueComputer.parentBasis(ctx, vertical), element != null ? element.inherited.fontWeight : FontStyle.NORMAL_WEIGHT);
        }
    }

    /** {@code css} を読む。{@code source} は、相対の値があるときだけ引く基準。{@code font} として読めない・大きさが正でないなら null。 */
    public static @Nullable FontShorthand parse(@Nullable String css, Supplier<Source> source) {
        if (css == null) return null;
        Map<String, ParsedValue> longhands = ShorthandExpanders.font(ParsedValue.parse(css.trim()));
        if (longhands.isEmpty()) return null;
        Source[] found = new Source[1];
        Supplier<Source> once = () -> found[0] != null ? found[0] : (found[0] = source.get());

        ParsedValue size = longhands.get("font-size");
        float px = (float) sizePx(size, once);
        if (!(px > 0) || !Float.isFinite(px)) return null;
        String weightText = longhands.get("font-weight").text();
        int weight = FontValues.weight(weightText, FontValues.isRelativeWeight(weightText) ? once.get().weight() : FontStyle.NORMAL_WEIGHT);
        if (FontValues.isRelativeWeight(weightText) || weightText.indexOf('(') >= 0) weightText = Integer.toString(weight);
        String computedWeight = weightText;
        String text = ComputedShorthandForms.font(name -> switch (name) {
            case "font-size" -> CssNumbers.px(px);
            case "font-weight" -> computedWeight;
            case "line-height" -> "normal";
            default -> longhands.get(name).text();
        });
        return new FontShorthand(text, px, weight, !longhands.get("font-style").text().equalsIgnoreCase("normal"), longhands.get("font-family").text());
    }

    /** 大きさの px。px だけの字句（ほとんどの指定）は要素の基準を引かない（引くと、未反映の変更を反映することになる）。 */
    private static double sizePx(ParsedValue size, Supplier<Source> source) {
        CssSyntax.Token t = CssSyntax.soleToken(CssSyntax.trim(size.values()));
        if (t != null && t.type() == CssSyntax.Type.DIMENSION) {
            double absolute = LengthUnits.px(t.number(), t.unit(), null); // 基準の要る単位は NaN
            if (!Double.isNaN(absolute)) return absolute;
        } else if (t != null && FontValues.isAbsoluteSize(size.text())) {
            return FontValues.sizePx(size.text(), UnitBasis.initial(0, 0));
        }
        return FontValues.sizePx(size.text(), source.get().units());
    }
}
