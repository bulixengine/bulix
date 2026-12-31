package io.github.bulixengine.core.l1_base.text.font.font_file.font_tables;

import java.util.List;

/**
 * COLR v1 の描き方の木の節。座標は設計単位（y が上向き）、角度は 180° を 1 とする値（反時計回り）。
 * 色は CPAL の番号（{@code 0xFFFF} は文字の色）と不透明度（0〜1）。変化量（Var 版の形式）は既定の値で読む。
 */
public sealed interface ColrPaint {

    /** 色の止め。 */
    record Stop(double offset, int paletteIndex, double alpha) {}

    /** 色の線（{@code extend}: 0 = pad、1 = repeat、2 = reflect）。 */
    record ColorLine(int extend, List<Stop> stops) {}

    record Layers(List<ColrPaint> layers) implements ColrPaint {}

    record Solid(int paletteIndex, double alpha) implements ColrPaint {}

    record LinearGradient(ColorLine line, double x0, double y0, double x1, double y1, double x2, double y2) implements ColrPaint {}

    record RadialGradient(ColorLine line, double x0, double y0, double r0, double x1, double y1, double r1) implements ColrPaint {}

    record SweepGradient(ColorLine line, double cx, double cy, double startAngle, double endAngle) implements ColrPaint {}

    /** 字形の輪郭で切り抜いて {@code paint} を描く。 */
    record Glyph(int glyphId, ColrPaint paint) implements ColrPaint {}

    /** 別の字形の描き方（COLR v1 の根）を描く。 */
    record ColrGlyph(int glyphId) implements ColrPaint {}

    /** {@code x' = xx·x + xy·y + dx}、{@code y' = yx·x + yy·y + dy} で写して描く。 */
    record Transform(double xx, double yx, double xy, double yy, double dx, double dy, ColrPaint paint) implements ColrPaint {}

    /** 2 枚を描いて {@code mode}（COLR の合成の番号）で重ねる。 */
    record Composite(ColrPaint source, int mode, ColrPaint backdrop) implements ColrPaint {}

    /** 何も描かない（読めない形式・深すぎる入れ子）。 */
    record None() implements ColrPaint {}

    ColrPaint NONE = new None();
}
