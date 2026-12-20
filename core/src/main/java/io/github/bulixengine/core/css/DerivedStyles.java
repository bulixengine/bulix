package io.github.bulixengine.core.css;

import java.util.Map;
import java.util.Objects;

/** {@link ComputedStyle} の派生スタイル（::marker・::first-line・サイズ上書き）構築ヘルパ。 */
final class DerivedStyles {

    private DerivedStyles() {}

    static final Object KEY_MARKER_OWNER = new Object(), KEY_MARKER_DECLARED = new Object();
    private static final String[] FIRST_LINE_PROPS = {
            CssProperty.COLOR, CssProperty.FONT_FAMILY, CssProperty.FONT_SIZE, CssProperty.FONT_STYLE,
            CssProperty.FONT_WEIGHT, CssProperty.FONT_KERNING, CssProperty.LETTER_SPACING, CssProperty.LINE_HEIGHT,
            CssProperty.TEXT_TRANSFORM, CssProperty.TEXT_DECORATION, CssProperty.TEXT_SHADOW, CssProperty.VERTICAL_ALIGN,
            CssProperty.WEBKIT_TEXT_STROKE_WIDTH, CssProperty.WEBKIT_TEXT_STROKE_COLOR};

    /**
     * マーカーのスタイル（UA の {@code ::marker} の規則: 外側は {@code inline-block}・{@code white-space: pre}・{@code text-transform: none}）。
     * {@code text-align}・{@code text-align-last} は {@code ::marker} に当たらず（CSS Pseudo 4 §3.5 の表に無い）、持ち主から継がずに初期値にする
     * （WPT css-pseudo/marker-text-align-001。複数行のマーカー〈{@code list-style-type: "[m]\A longtext"}〉の行の揃えが項目の揃えに依らない）。
     * {@code text-indent} も同じく当たらず継がない（css-pseudo/marker-content-023。M8-16 ⑪。以前は項目の字下げをマーカーの行に当てた）。
     */
    static ComputedStyle markerFromOwner(ComputedStyle parent) {
        StyleTable tbl = CascadeState.start(parent.typed(), null); // 継承する値は ofOwned が親の型付きの群から写す
        tbl.putText(CssPropertyIndex.DISPLAY, "inline-block");
        tbl.putText(CssPropertyIndex.WHITE_SPACE, "pre");
        tbl.putText(CssPropertyIndex.TEXT_TRANSFORM, "none");
        tbl.putText(CssPropertyIndex.TEXT_ALIGN, "start");
        tbl.putText(CssPropertyIndex.TEXT_ALIGN_LAST, "auto");
        tbl.putText(CssPropertyIndex.TEXT_INDENT, "0");
        return ComputedStyle.ofOwned(tbl, parent.fontSizePx(), parent.rootFontSizePx(), parent.typed(), false);
    }

    /**
     * 作者の {@code ::marker} の規則があるときのマーカーのスタイル。UA の {@code white-space: pre}・{@code text-transform: none} は宣言の側
     * （{@code StyleResolver} の疑似要素の解決）が作者の宣言の無いときだけ足すので、ここでは作者の値を上書きしない（M8-16 ⑯。WPT css-pseudo の
     * marker-text-transform-uppercase・marker-hyphens）。{@code ::marker} に当たらないプロパティ（表示型・揃え・字下げ）は従来どおり決める。
     */
    static ComputedStyle markerFromDeclared(ComputedStyle declared) {
        Map<String, String> m = declared.typed().toCssMap();
        m.remove(CssProperty.CONTENT);
        m.put(CssProperty.DISPLAY, "inline-block");
        m.put(CssProperty.TEXT_ALIGN, "start");
        m.put(CssProperty.TEXT_ALIGN_LAST, "auto");
        m.put(CssProperty.TEXT_INDENT, "0");
        return new ComputedStyle(m, declared.fontSizePx(), declared.rootFontSizePx(), declared.typed().inherited.language);
    }

    static ComputedStyle firstLineChild(ComputedStyle base, ComputedStyle ownerStyle, ComputedStyle firstLineStyle) {
        Map<String, String> m = null;
        boolean fontChanged = false;
        Style baseTyped = base.typed(), flTyped = firstLineStyle.typed(), parTyped = ownerStyle.typed();
        for (String p : FIRST_LINE_PROPS) {
            String fl = flTyped.cssProperty(p);
            String own = baseTyped.cssProperty(p);
            String par = parTyped.cssProperty(p);
            if (!Objects.equals(fl, own) && Objects.equals(own, par)) {
                if (m == null) m = baseTyped.toCssMap();
                if (fl == null) m.remove(p); else m.put(p, fl);
                if (CssProperty.FONT_SIZE.equals(p)) fontChanged = true;
            }
        }
        if (m == null) return base;
        float fs = fontChanged ? firstLineStyle.fontSizePx() : base.fontSizePx();
        return new ComputedStyle(m, fs, base.rootFontSizePx(), baseTyped.inherited.language);
    }

    static ComputedStyle withSizingOverrides(ComputedStyle base, String w, String h, String minW, String maxW, String minH, String maxH) {
        Map<String, String> m = base.typed().toCssMap();
        if (w != null) m.put(CssProperty.WIDTH, w); if (h != null) m.put(CssProperty.HEIGHT, h);
        if (minW != null) m.put(CssProperty.MIN_WIDTH, minW); if (maxW != null) m.put(CssProperty.MAX_WIDTH, maxW);
        if (minH != null) m.put(CssProperty.MIN_HEIGHT, minH); if (maxH != null) m.put(CssProperty.MAX_HEIGHT, maxH);
        return new ComputedStyle(m, base.fontSizePx(), base.rootFontSizePx(), base.typed().inherited.language);
    }
}
