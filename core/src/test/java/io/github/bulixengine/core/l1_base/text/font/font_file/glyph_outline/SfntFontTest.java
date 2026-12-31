package io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.text.font.font_file.SfntFont;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.ColorTables;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.FaceMetrics;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.FontData;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.FontVariations;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.MalformedFontException;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.TestFonts;
import io.github.bulixengine.core.l1_base.text.font.font_file.woff_decoding.Woff;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** BX-215: 純 Java の sfnt の読み手。試験の中で組み立てた書体（{@link TestFonts}）の値を、仕様から決まる値と比べる。 */
class SfntFontTest {

    private static SfntFont open(byte[] bytes, long index) {
        SfntFont f = SfntFont.open(FontData.wrap(bytes), index);
        assertNotNull(f);
        return f;
    }

    private static float[][] points(GlyphOutline o) {
        float[][] p = new float[o.points][];
        for (int i = 0; i < o.points; i++) p[i] = new float[]{o.x(i), o.y(i)};
        return p;
    }

    private static void assertPoints(float[][] expected, GlyphOutline o) {
        assertEquals(expected.length, o.points, "点の数");
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i][0], o.x(i), 1e-3, "点 " + i + " の x");
            assertEquals(expected[i][1], o.y(i), 1e-3, "点 " + i + " の y");
        }
    }

    @Test
    void readsMetricsNamesAndCharacterMap() {
        SfntFont f = open(TestFonts.trueType(), 0);
        FaceMetrics m = f.metrics;
        assertEquals(1000, m.unitsPerEm);
        assertEquals(800, m.hheaAscender);
        assertEquals(-200, m.hheaDescender);
        assertEquals(90, m.hheaLineGap);
        assertEquals(750, m.typoAscender);
        assertEquals(500, m.xHeight);
        assertEquals(700, m.capHeight);
        assertEquals(-100, m.underlinePosition);
        assertEquals(50, m.underlineThickness);
        assertEquals(260, m.strikeoutPosition);
        assertEquals(400, m.weightClass);
        assertFalse(m.useTypoMetrics());
        assertFalse(m.italic());
        assertEquals("Test Sans", f.familyName());
        assertEquals("Regular", f.styleName());
        assertTrue(f.scalable());
        // (3,10) の形式 12 を (3,1) の形式 4 より先に選ぶ: BMP の外の字は形式 12 にだけある
        assertEquals(1, f.glyph('A'));
        assertEquals(3, f.glyph('C'));
        assertEquals(2, f.glyph(0x1F600));
        assertEquals(0, f.glyph('Z'));
        assertEquals(700, f.advance(1));
        assertEquals(900, f.advance(3));
    }

    @Test
    void readsSimpleQuadraticAndCompositeGlyphs() {
        SfntFont f = open(TestFonts.trueType(), 0);
        GlyphOutline square = f.outline(1);
        assertPoints(new float[][]{{100, 0}, {100, 700}, {600, 700}, {600, 0}}, square);
        assertArrayEquals(new float[]{100, 0, 600, 700}, square.controlBox());
        GlyphOutline hill = f.outline(2);
        assertEquals(GlyphOutline.ON, hill.tag(0));
        assertEquals(GlyphOutline.QUAD, hill.tag(1));
        // 合成: 四角を半分にして (50, 10) へ（位置は拡縮しない）
        assertPoints(new float[][]{{100, 10}, {100, 360}, {350, 360}, {350, 10}}, f.outline(3));
        assertTrue(f.outline(0).isEmpty(), "空の字形");
        assertTrue(f.outline(99).isEmpty(), "範囲の外の字形");
    }

    @Test
    void collectionAndWoffOpenTheSameFaces() {
        Map<String, byte[]> second = TestFonts.trueTypeTables();
        second.put("name", TestFonts.name(1, "Test Two", 2, "Bold"));
        byte[] ttc = TestFonts.ttc(0x00010000, List.of(TestFonts.trueTypeTables(), second));
        assertEquals(2, SfntFont.faceCount(FontData.wrap(ttc)));
        assertEquals("Test Sans", open(ttc, 0).familyName());
        assertEquals("Test Two", open(ttc, 1).familyName());
        assertNull(SfntFont.open(FontData.wrap(ttc), 2), "無い面");

        byte[] woff = TestFonts.woff(TestFonts.trueType());
        assertTrue(Woff.isWoff(FontData.wrap(woff)));
        SfntFont w = open(Woff.decode(FontData.wrap(woff)), 0);
        assertEquals(1, w.glyph('A'));
        assertArrayEquals(points(open(TestFonts.trueType(), 0).outline(3)), points(w.outline(3)));
    }

    @Test
    void cffCharStringsUseSubroutinesAndCubicCurves() {
        SfntFont f = open(TestFonts.cff(), 0);
        assertTrue(f.scalable());
        assertEquals("Test CFF", f.familyName());
        // 移動・線・大域の下請け（0 200）・局所の下請け（-200 0）。閉じる線は点を足さない
        assertPoints(new float[][]{{100, 100}, {300, 100}, {300, 300}, {100, 300}}, f.outline(f.glyph('A')));
        GlyphOutline curve = f.outline(f.glyph('B'));
        assertPoints(new float[][]{{0, 0}, {50, 100}, {150, 100}, {200, 0}}, curve);
        assertEquals(GlyphOutline.CUBIC, curve.tag(1));
        assertEquals(GlyphOutline.CUBIC, curve.tag(2));
        assertEquals(GlyphOutline.ON, curve.tag(3));
    }

    @Test
    void variableInstanceAppliesGlyphVariationsWithInterpolation() {
        byte[] var = TestFonts.variable(false);
        SfntFont base = open(var, 0);
        assertNull(base.normalizedCoords(), "既定の形は可変の座標を持たない");
        assertPoints(new float[][]{{100, 0}, {100, 700}, {600, 700}, {600, 0}}, base.outline(1));
        assertEquals(700, base.advance(1));

        List<FontVariations.Axis> axes = FontVariations.axes(base.face());
        assertEquals(1, axes.size());
        assertEquals(FontData.tag("wght"), axes.get(0).tag());
        assertEquals(1, FontVariations.instances(base.face()).size());

        SfntFont bold = open(var, 1L << 16); // 名前付きインスタンス 1（wght 700 → 0.6）
        assertArrayEquals(new float[]{0.6f}, bold.normalizedCoords(), 1e-4f);
        // ① 全点 x+10×0.6 ② 点 0 だけ y+50 → 触れない点は IUP で同じだけ動く（×0.6 = 30）
        assertPoints(new float[][]{{106, 30}, {106, 730}, {606, 730}, {606, 30}}, bold.outline(1));
        assertEquals(712, bold.advance(1), "右の幻の点 +20×0.6");
        assertEquals("Test Var", bold.familyName());
    }

    @Test
    void avarRemapsTheNormalizedCoordinate() {
        SfntFont bold = open(TestFonts.variable(true), 1L << 16);
        assertEquals(0.84f, bold.normalizedCoords()[0], 1e-3f, "0.5 → 0.8 の区分線形で 0.6 → 0.84");
        assertPoints(new float[][]{{108, 42}, {108, 742}, {608, 742}, {608, 42}}, bold.outline(1));
        assertEquals(717, bold.advance(1));
    }

    @Test
    void unitsPerEmOutsideTheSpecifiedRangeIsRejected() {
        for (int upem : new int[]{0, 8, 15, 16385}) {
            java.util.Map<String, byte[]> t = TestFonts.trueTypeTables();
            t.put("head", TestFonts.head(upem, 1, 0));
            byte[] bytes = TestFonts.sfnt(0x00010000, t);
            assertThrows(MalformedFontException.class, () -> SfntFont.open(FontData.wrap(bytes), 0), "unitsPerEm " + upem);
        }
    }

    @Test
    void colorLayersAndPaletteAreRead() {
        SfntFont f = open(TestFonts.colorV0(), 0);
        ColorTables c = f.color();
        assertNotNull(c);
        assertEquals(2, c.paletteSize());
        assertEquals(0xFFFF0000, c.color(0), "CPAL は BGRA");
        assertEquals(0x800000FF, c.color(1));
        assertArrayEquals(new int[][]{{1, 0}, {2, 1}}, c.layers(3));
        assertNull(c.layers(1), "層の無い字形");
    }

    /**
     * BX-307: 縦書きの計量。{@code vhea} の長い計量の数 2 の {@code vmtx}（字形 0・1 は表の値、2 以降は最後の値）と、{@code VORG}（字形 1 だけ表に
     * あり、他は既定の値）。表の無い書体は -1・{@code Integer#MIN_VALUE}（呼ぶ側が ascent + descent と中央寄せで代える）。
     */
    @Test
    void readsVerticalMetricsAndVerticalOrigins() {
        Map<String, byte[]> t = TestFonts.trueTypeTables();
        t.put("vhea", TestFonts.hhea(880, -120, 0, 2));
        t.put("vmtx", TestFonts.hmtx(new int[]{1000, 50}, new int[]{900, 80}));
        t.put("VORG", new TestFonts.Buf().u16(1).u16(0).u16(860).u16(1).u16(1).u16(830).get());
        SfntFont f = open(TestFonts.sfnt(0x00010000, t), 0);
        assertTrue(f.hasVerticalMetrics());
        assertEquals(1000, f.verticalAdvance(0));
        assertEquals(900, f.verticalAdvance(1));
        assertEquals(900, f.verticalAdvance(3), "表の外は最後の長い計量");
        assertEquals(830, f.verticalOriginY(1), "VORG の表の字形");
        assertEquals(860, f.verticalOriginY(2), "表に無い字形は既定の原点");

        t.remove("VORG"); // VORG が無ければ vmtx の上の余白と字形の上端から（yMax + topSideBearing）
        SfntFont noOrigin = open(TestFonts.sfnt(0x00010000, t), 0);
        GlyphOutline g1 = noOrigin.outline(1);
        float top = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < g1.points; i++) top = Math.max(top, g1.y(i));
        assertEquals(Math.round(top) + 80, noOrigin.verticalOriginY(1));

        SfntFont plain = open(TestFonts.trueType(), 0);
        assertFalse(plain.hasVerticalMetrics());
        assertEquals(-1, plain.verticalAdvance(1));
        assertEquals(Integer.MIN_VALUE, plain.verticalOriginY(1));
    }
}
