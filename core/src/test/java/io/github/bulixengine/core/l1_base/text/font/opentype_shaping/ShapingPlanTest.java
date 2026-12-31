package io.github.bulixengine.core.l1_base.text.font.opentype_shaping;

import io.github.bulixengine.core.l1_base.text.font.LoadedFace;
import io.github.bulixengine.core.l1_base.text.font.OtShaper;
import io.github.bulixengine.core.l1_base.text.font.OutlineFontFace;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 成形の要求ごとの「当たるために並びに要る字形」（{@link OtShaper.Plan}）と lookup の要約（{@link GlyphDigest}）の試験（BX-336）。
 * 成形は、どの lookup も当たらない並び（{@link OtShaper#untouched}）を成形せずに cmap の字形と字ごとの送り幅で測る。その判定が
 * 「成形しても変わらない」の必要条件だけを使っていること（判定が真なら、判定を通さない成形 {@link OtShaper#shapeWith} の結果が
 * 字ごとの経路と同じ {@link OutlineFontFace#sameAsCmap}）を、試験の書体（liga・calt・ss01・mark・vert）と OS の書体で確かめる。
 */
class ShapingPlanTest {

    private static final Path SHAPE_TEST = Path.of("core/src/test/resources/fonts/shaping/shape-test.ttf").toAbsolutePath();
    private static final FontStyle STYLE = new FontStyle(16f, false, false, 0f);

    private static LoadedFace shapeTestFace() {
        OutlineFontFace face = new OutlineFontFace(new SystemFonts(List.of(new SystemFonts.Face(SHAPE_TEST, 0, Set.of("shape test"),
                "Shape Test", 400, false, 5)), Locale.ENGLISH), List.of("shape test"), List.of());
        return face.primaryFace(STYLE);
    }

    private static OtShaper.Plan plan(LoadedFace face, String text, String features, boolean spaced) {
        return face.layout().lookups(OtShaper.scriptOf(text, 0, text.length()), features, false, spaced);
    }

    private static boolean untouched(LoadedFace face, String text, String features) {
        OtShaper.Plan p = plan(face, text, features, false);
        return p == null || OtShaper.untouched(face, text, 0, text.length(), p);
    }

    /**
     * 判定が真の並びは、判定を通さずに成形しても字ごとの経路と同じ（{@code sameAsCmap}）。判定が真になった並びの数を返す（試験が空振り
     * していないことを呼ぶ側が確かめる）。
     */
    private static int assertUntouchedMeansCmap(LoadedFace face, List<String> texts, String features, boolean spaced) {
        int untouched = 0;
        for (String text : texts) {
            OtShaper.Plan p = plan(face, text, features, spaced);
            if (p == null || !OtShaper.untouched(face, text, 0, text.length(), p)) continue;
            untouched++;
            OtShaper.Shaped full = OtShaper.shapeWith(face, p, text, 0, text.length(), 16f, true);
            assertTrue(OutlineFontFace.sameAsCmap(face, text, 0, text.length(), full, 16f, true),
                    () -> "当たる lookup が無いと判定した並びを成形すると字ごとの経路と違う: \"" + text + "\" features=" + features);
        }
        return untouched;
    }

    /** 書体の字（試験の書体の字・合字・マーク・文脈の字・空白・幅 0 の字）を混ぜた並び。 */
    private static List<String> corpus(String alphabet, int count, long seed) {
        Random r = new Random(seed);
        List<String> out = new ArrayList<>();
        int[] cps = alphabet.codePoints().toArray();
        for (int i = 0; i < count; i++) {
            StringBuilder sb = new StringBuilder();
            for (int n = 1 + r.nextInt(8); n > 0; n--) sb.appendCodePoint(cps[r.nextInt(cps.length)]);
            out.add(sb.toString());
        }
        return out;
    }

    @Test
    @DisplayName("試験の書体: 合字（liga f i）と文脈（calt a' f）は 2 字がそろう並びだけを成形に回し、片方だけの並びは成形しない")
    void pairLookupsNeedBothGlyphs() {
        LoadedFace face = shapeTestFace();
        assertTrue(untouched(face, "a", null), "calt は a の後に f が要る");
        assertTrue(untouched(face, "f", null), "liga は f の後に i が要る");
        assertTrue(untouched(face, "ia", null));
        assertFalse(untouched(face, "af", null), "calt の a' f");
        assertFalse(untouched(face, "f\u00ADi", null), "SHY をはさんでも f と i がそろう（成形は SHY に字形を置かず合字にする）");
        assertFalse(untouched(face, "a\u00AD", null), "幅 0 の字（SHY・ZWJ・ZWNJ）は成形に回す（成形は字形を置かない・置いて詰めを切らない）");
        assertFalse(untouched(face, "a\u200D", null));
        assertFalse(untouched(face, "á", null), "マーク（GDEF の種類）は送り幅を 0 にするので成形に回す");
        assertFalse(untouched(face, "a", "ss01=1"), "ss01 は 1 字で当たる");
        assertFalse(untouched(face, "f­i", null), "幅 0 の字（SHY）は成形に回す（前後の字の合字を妨げない）");
        assertTrue(untouched(face, "fi", "liga=0"), "liga を止めた要求では f i の組を数えない");
    }

    @Test
    @DisplayName("試験の書体: 当たる lookup が無いと判定した並びは、どの要求でも成形の結果が字ごとの経路と同じ")
    void untouchedRunsShapeAsCmapInTheTestFont() {
        LoadedFace face = shapeTestFace();
        List<String> texts = corpus("fiaf iá。x", 3000, 13);
        int total = 0;
        for (String features : new String[]{null, "liga=0", "ss01=1", "calt=0", "liga=0,calt=0"}) {
            total += assertUntouchedMeansCmap(face, texts, features, false);
            total += assertUntouchedMeansCmap(face, texts, features, true);
        }
        assertTrue(total > 1000, "判定が真の並びが少なすぎる（試験が空振り）: " + total);
    }

    @Test
    @DisplayName("OS の書体（Arial・Segoe UI・Calibri ほか）: 判定が真の並びは成形しても字ごとの経路と同じ。英文の語は成形しない")
    void untouchedRunsShapeAsCmapInSystemFonts() {
        SystemFonts system = SystemFonts.system();
        String alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789 .,#-fiflffi"
                + "́̇̈ıالאָकि्षあ漢";
        List<String> texts = corpus(alphabet, 4000, 7);
        texts.add("Row item #12 alpha beta gamma delta epsilon zeta eta theta iota kappa");
        texts.add("i̇");
        int checked = 0;
        for (String family : new String[]{"Arial", "Segoe UI", "Calibri", "Times New Roman", "Yu Gothic", "DejaVu Sans", "Liberation Sans", "Noto Sans"}) {
            if (!system.hasFamily(family) || !(system.resolve(family) instanceof OutlineFontFace f)) continue;
            LoadedFace face = f.primaryFace(STYLE);
            assertUntouchedMeansCmap(face, texts, null, false);
            assertUntouchedMeansCmap(face, texts, "liga=0", false);
            assertUntouchedMeansCmap(face, texts, null, true);
            checked++;
        }
        Assumptions.assumeTrue(checked > 0, "OS の書体が無い");
        if (system.hasFamily("Arial") && system.resolve("Arial") instanceof OutlineFontFace arial) {
            LoadedFace face = arial.primaryFace(STYLE);
            assertTrue(untouched(face, "Row item #12 alpha beta gamma delta epsilon zeta eta theta iota kappa", null),
                    "Arial の ccmp（i・j の後の上付きのマーク）は英文の語に当たらない");
            assertFalse(untouched(face, "i̇", null), "i と上付きのマークは ccmp に当たる");
        }
    }

    @Test
    @DisplayName("lookup の要約は集合の字形を「無い」と言わない（偽の陰性が無い）")
    void digestHasNoFalseNegatives() {
        Random r = new Random(5);
        for (int round = 0; round < 200; round++) {
            long[] d = new long[GlyphDigest.WORDS];
            GlyphSet exact = new GlyphSet();
            for (int k = 1 + r.nextInt(6); k > 0; k--) {
                int lo = r.nextInt(65536), hi = Math.min(65535, lo + (r.nextBoolean() ? r.nextInt(4) : r.nextInt(3000)));
                GlyphDigest.addRange(d, 0, lo, hi);
                exact.add(lo, hi);
            }
            long[] set = exact.build();
            for (int g = 0; g < 65536; g++) {
                if (GlyphSet.has(set, g)) assertTrue(GlyphDigest.mayHave(d, 0, g), "要約が集合の字形 " + g + " を落とした");
            }
        }
    }

    @Test
    @DisplayName("字形の集合: 範囲・集合の和・全ての字形を足せ、空の集合はどの字形も持たない")
    void glyphSetBuildsExactSets() {
        GlyphSet s = new GlyphSet();
        assertFalse(GlyphSet.has(s.build(), 0));
        s.add(3, 5);
        s.add(130, 130);
        GlyphSet t = new GlyphSet();
        t.add(s.build());
        t.add(64, 64);
        long[] built = t.build();
        for (int g = 0; g < 200; g++) {
            boolean want = g >= 3 && g <= 5 || g == 64 || g == 130;
            assertEquals(want, GlyphSet.has(built, g), "字形 " + g);
        }
        t.addAll();
        assertNull(t.build(), "全ての字形は null");
        assertTrue(GlyphSet.has(null, 65535));
    }
}
