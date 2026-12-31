package io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline;

import io.github.bulixengine.core.l1_base.text.font.font_file.SfntFont;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.FontData;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.MalformedFontException;
import io.github.bulixengine.core.l1_base.text.font.font_file.woff_decoding.Woff;
import io.github.bulixengine.core.l1_base.text.font.font_file.woff_decoding.Woff2;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-308 ③: WOFF2 を sfnt に戻す。資料（{@code core/src/test/resources/fonts/woff2}）は fontTools で作った小さな TrueType（単純・合成・空・命令
 * つき・重なりの印・三つ組の各大きさの座標・負の xMin）と、それを fontTools で WOFF2 にした 3 つ（glyf/loca の変換・hmtx の変換も・変換なし）。
 * 戻した書体の字形の輪郭・送り幅・左の余白・表の中身を元の TTF と比べる。
 */
class Woff2Test {
    private static final Path DIR = Path.of("core/src/test/resources/fonts/woff2");

    private static SfntFont open(byte[] sfnt) {
        SfntFont f = SfntFont.open(FontData.wrap(sfnt), 0);
        assertNotNull(f);
        return f;
    }

    private static byte[] read(String name) throws IOException {
        return Files.readAllBytes(DIR.resolve(name));
    }

    @Test
    void transformedAndNullWoff2DecodeToTheSameFont() throws IOException {
        SfntFont ttf = open(read("test.ttf"));
        for (String name : new String[]{"test-glyf.woff2", "test-hmtx.woff2", "test-null.woff2"}) {
            FontData woff2 = FontData.wrap(read(name));
            assertTrue(Woff2.isWoff2(woff2), name);
            assertFalse(Woff.isWoff(woff2), name);
            SfntFont got = open(Woff2.decode(woff2));
            assertEquals(ttf.unitsPerEm(), got.unitsPerEm(), name);
            for (int cp : new int[]{' ', 'A', 'B', 'C', 'D', 'E', 'Z'}) assertEquals(ttf.glyph(cp), got.glyph(cp), name + " cmap " + cp);
            for (int gid = 0; gid < 7; gid++) {
                assertEquals(ttf.advance(gid), got.advance(gid), name + " advance " + gid);
                assertOutline(ttf.outline(gid), got.outline(gid), name + " glyph " + gid);
            }
            assertTable(ttf, got, "hmtx", name);
            assertTable(ttf, got, "cmap", name);
            assertTable(ttf, got, "maxp", name);
        }
    }

    /** 変換なしの WOFF2 は glyf/loca もバイトまで同じ（変換したものは字形を組み直すので、印と座標の書き方が違ってよい）。 */
    @Test
    void nullTransformKeepsTheGlyfBytes() throws IOException {
        SfntFont ttf = open(read("test.ttf"));
        SfntFont got = open(Woff2.decode(FontData.wrap(read("test-null.woff2"))));
        assertTable(ttf, got, "glyf", "null");
        assertTable(ttf, got, "loca", "null");
    }

    /** 重なりの印（字形 E の最初の点の 0x40）は glyf の変換を通っても残る。 */
    @Test
    void overlapFlagSurvivesTheGlyfTransform() throws IOException {
        SfntFont got = open(Woff2.decode(FontData.wrap(read("test-glyf.woff2"))));
        assertTrue(got.outline(6).overlap());
        assertFalse(got.outline(5).overlap());
    }

    @Test
    void woffAndWoff2AreUnwrappedByOneEntry() throws IOException {
        FontData sfnt = Woff.toSfnt(FontData.wrap(read("test-glyf.woff2")));
        assertEquals(0x00010000, sfnt.tagAt(0));
        FontData ttf = FontData.wrap(read("test.ttf"));
        assertTrue(Woff.toSfnt(ttf) == ttf, "sfnt はそのまま");
    }

    /** 壊れた WOFF2 は {@link MalformedFontException} で断り、ほかの例外（配列の外など）を漏らさない。 */
    @Test
    void corruptedWoff2FailsCleanly() throws IOException {
        byte[] ok = read("test-hmtx.woff2");
        byte[] shortened = java.util.Arrays.copyOf(ok, ok.length - 10);
        assertThrows(MalformedFontException.class, () -> Woff2.decode(FontData.wrap(shortened)), "長さが宣言と違う");
        Random r = new Random(2);
        for (int i = 0; i < 2000; i++) {
            byte[] bad = ok.clone();
            for (int k = 0, n = 1 + r.nextInt(3); k < n; k++) bad[r.nextInt(bad.length)] ^= (byte) (1 << r.nextInt(8));
            try {
                Woff2.decode(FontData.wrap(bad));
            } catch (MalformedFontException expected) {
                // 断ってよい
            }
        }
    }

    private static void assertOutline(GlyphOutline a, GlyphOutline b, String what) {
        if (a == null || a.isEmpty()) {
            assertTrue(b == null || b.isEmpty(), what);
            return;
        }
        assertNotNull(b, what);
        assertEquals(a.points, b.points, what + " points");
        assertEquals(a.contours, b.contours, what + " contours");
        for (int i = 0; i < a.points; i++) {
            assertEquals(a.x(i), b.x(i), 1e-4, what + " x" + i);
            assertEquals(a.y(i), b.y(i), 1e-4, what + " y" + i);
            assertEquals(a.tag(i), b.tag(i), what + " tag" + i);
        }
    }

    private static void assertTable(SfntFont a, SfntFont b, String tag, String what) {
        assertArrayEquals(bytes(a.tableBuffer(tag)), bytes(b.tableBuffer(tag)), what + " " + tag);
    }

    private static byte[] bytes(ByteBuffer b) {
        assertNotNull(b);
        byte[] out = new byte[b.remaining()];
        b.duplicate().get(out);
        return out;
    }
}
