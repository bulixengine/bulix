package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords;
import io.github.bulixengine.core.l2_document.css.element_state.StateLookup;
import io.github.bulixengine.core.l2_document.css.selector_matching.PseudoType;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.LogicalProperties;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.StyleTable;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssPropertyIndex;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.ImageLayers;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import java.util.Map;

/**
 * 生成内容（{@code ::before} / {@code ::after}・CSS のカウンタ）のスタイル側の入口（Engine v3 BX-181）。css の外の層（{@code core/l2_document/box_tree}）が
 * {@link PseudoType}・{@link StyleSheet.StyleRule} の入れ子型に触れずに使うためのトップレベルの関数。
 */
public final class GeneratedContentStyles {
    private GeneratedContentStyles() { }

    /**
     * 疑似要素のスタイルを解く入力（規則・状態の参照先・環境変数・{@code rem} と {@code rlh} の基準・ビューポート）。{@code glyphFonts} は
     * {@code ch}・{@code ex} を測るビューの書体（要素と同じ。BX-345 ⑲。以前は疑似要素だけ渡らず、{@code ch} がいつも 0.5em だった）。
     */
    public record Inputs(StyleSheet sheet, StateLookup lookup, Map<String, String> env, float rootFontSize, float rootLineHeight,
                         int viewportW, int viewportH, FontResolver glyphFonts) { }

    /**
     * {@code ::before}（{@code after} なら {@code ::after}）の算出スタイル（{@link StyleResolver#resolvePseudoStyle} そのまま）。
     * 箱を作らない（{@code content} が none / normal・{@code display: none}・規則が無い）なら null。{@code animated} は宣言に重ねる遷移・
     * キーフレームの今の値（疑似要素の補間。無ければ空。BX-329 ②）。
     */
    public static ComputedStyle resolve(HtmlNode owner, boolean after, ComputedStyle ownerStyle, Inputs in, Map<String, String> animated) {
        return StyleResolver.resolvePseudoStyle(owner, after ? PseudoType.AFTER : PseudoType.BEFORE, ownerStyle, in, animated);
    }

    /**
     * {@link #resolve} の {@code @starting-style} の規則を加えた版（初めて箱を作る疑似要素の遷移の始まり。BX-329 ④）。当たる規則が無ければ null。
     */
    public static ComputedStyle resolveStarting(HtmlNode owner, boolean after, ComputedStyle ownerStyle, Inputs in) {
        return StyleResolver.resolveStartingPseudoStyle(owner, after ? PseudoType.AFTER : PseudoType.BEFORE, ownerStyle, in);
    }

    /**
     * {@code ::marker} の規則が宣言したスタイル（{@link StyleResolver#resolvePseudoStyle} の MARKER。規則が無ければ null）。
     * 箱のスタイルは持ち主の {@link ComputedStyle#derivedMarker} で UA の上書きを掛けて作る。
     */
    public static ComputedStyle markerDeclared(HtmlNode owner, ComputedStyle ownerStyle, Inputs in) {
        return StyleResolver.resolvePseudoStyle(owner, PseudoType.MARKER, ownerStyle, in, Map.of());
    }

    /** {@link #markerDeclared} の、{@code ::before}（{@code after} なら {@code ::after}）のマーカー（{@code ::before::marker}）。{@code pseudoStyle} は疑似要素のスタイル。 */
    public static ComputedStyle pseudoMarkerDeclared(HtmlNode owner, boolean after, ComputedStyle pseudoStyle, Inputs in) {
        return StyleResolver.resolvePseudoStyle(owner, after ? PseudoType.AFTER_MARKER : PseudoType.BEFORE_MARKER, pseudoStyle, in, Map.of());
    }

    /** {@code ::first-line} の規則が宣言したスタイル（{@link StyleResolver#resolvePseudoStyle} の FIRST_LINE。規則が無ければ null）。 */
    public static ComputedStyle firstLineDeclared(HtmlNode owner, ComputedStyle ownerStyle, Inputs in) {
        return StyleResolver.resolvePseudoStyle(owner, PseudoType.FIRST_LINE, ownerStyle, in, Map.of());
    }

    /**
     * {@code ::first-letter} の規則が宣言したスタイル（{@link StyleResolver#resolvePseudoStyle} の FIRST_LETTER。規則が無ければ null）。照合は持ち主
     * {@code owner} で、継承元 {@code parentStyle} は最初の文字を中に持つ箱（CSS Pseudo 4 §3.6。持ち主の中のインライン要素のこともある）。
     */
    public static ComputedStyle firstLetterDeclared(HtmlNode owner, ComputedStyle parentStyle, Inputs in) {
        return StyleResolver.resolvePseudoStyle(owner, PseudoType.FIRST_LETTER, parentStyle, in, Map.of());
    }

    /** {@code ::backdrop} の規則が宣言したスタイル（{@link StyleResolver#resolvePseudoStyle} の BACKDROP。規則が無ければ null）。 */
    public static ComputedStyle backdropDeclared(HtmlNode owner, ComputedStyle ownerStyle, Inputs in) {
        return StyleResolver.resolvePseudoStyle(owner, PseudoType.BACKDROP, ownerStyle, in, Map.of());
    }

    /**
     * {@code <textarea>} の値の文字のスタイル（{@code field} は欄の、{@code prev} は前回の値か null）。値の空白と改行は {@code white-space} が
     * 畳む値でも保つ（折り返すかだけが効く。Chrome・Firefox と同じ。算出値は宣言のまま。WPT css-text/white-space の
     * textarea-always-preserves-spaces-001。BX-345 ⑳）。
     */
    public static Style valueText(Style field, Style prev) {
        var collapse = field.inherited.whiteSpaceCollapse;
        if (collapse == PropertyKeywords.WhiteSpaceCollapse.PRESERVE || collapse == PropertyKeywords.WhiteSpaceCollapse.BREAK_SPACES) {
            return Style.forTextChild(field, prev);
        }
        StyleTable tbl = CascadeState.start(field, null);
        tbl.putText(CssPropertyIndex.WHITE_SPACE_COLLAPSE, "preserve");
        return Style.forTextChild(ComputedStyle.derived(tbl, field).typed());
    }

    /** {@code list-style-image} の画像とマーカーの後ろの中身の間（px。書体の大きさに依らない。Chrome 159 の実測）。 */
    private static final String MARKER_IMAGE_GAP = "7px";

    /**
     * {@code list-style-image} のマーカーの中の画像のスタイル（BX-345 ㉓）: マーカー {@code marker} から継ぐ匿名の箱で、行の終わりの側に余白を持つ。
     * {@code gradient} はグラデーションの値（置換要素でないので、一辺 {@code size} の箱の背景にする。{@code url()} の画像なら null）。
     */
    public static Style markerImage(Style marker, ImageLayers gradient, float size) {
        StyleTable tbl = CascadeState.start(marker, null);
        tbl.put(LogicalProperties.physicalName("margin-inline-end", marker), MARKER_IMAGE_GAP);
        if (gradient != null) {
            tbl.putText(CssPropertyIndex.DISPLAY, "inline-block");
            tbl.putText(CssPropertyIndex.BACKGROUND_IMAGE, gradient.cssText());
            tbl.putText(CssPropertyIndex.WIDTH, size + "px");
            tbl.putText(CssPropertyIndex.HEIGHT, size + "px");
        }
        return ComputedStyle.derived(tbl, marker).typed();
    }

    /**
     * 固有の大きさを持たないマーカーの画像の一辺（px）: マーカーの書体の ascent の半分（Chrome 159 の実測。
     * 仕様〔CSS Lists 3 §3.1〕の既定は 1em の正方形）。{@code fonts} はビューの書体の解決（無ければ字の大きさから見積もる）。
     */
    public static float markerImageSize(Style marker, FontResolver fonts) {
        if (fonts == null) return marker.inherited.fontSize * 0.4f;
        return fonts.resolve(marker.inherited.fontFamily, marker.inherited.language).ascent(marker.facts.fontStyle) / 2f;
    }

    /** {@code list-style-position: inside}（マーカーを流れの中の原子にする）か。 */
    public static boolean markerInside(Style st) {
        return st.inherited.listStylePosition == io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.ListStylePosition.INSIDE;
    }
}
