package io.github.bulixengine.core.l2_document.css.property_values.color;

import io.github.bulixengine.core.l1_base.raster.canvas_2d.ColorSyntax;

/** {@link ColorSyntax}（L1 の窓口）の実装。{@link ColorParser} へ委譲する。ServiceLoader が生成する。 */
public final class CssColorSyntax implements ColorSyntax {
    @Override public boolean isColor(String css) { return ColorParser.isColor(css); }

    @Override public int parseColor(String css) { return ColorParser.parseColor(css); }
}
