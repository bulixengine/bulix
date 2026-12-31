package io.github.bulixengine.core.l1_base.text.font;

import io.github.bulixengine.core.l1_base.text.font.opentype_shaping.OtLayout;
import io.github.bulixengine.core.l1_base.text.text_types.FontFeatures;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 成形（BX-308 ③）: GSUB の合字・文脈・代わりの字・縦書きの字形、GPOS のマーク、{@code font-variant-ligatures}・
 * {@code font-feature-settings}・字間で合字を止める規則。書体は {@code fonts/shaping/shape-test.ttf}（1000 単位/em。f 300・i 250・
 * 合字 f_i 500・a 500・a.alt 520・結合アキュートはマーク。{@code liga} f i → f_i〔latn の TRK には無い〕、{@code calt} a' f → a.alt、{@code ss01} a → a.alt、
 * {@code vert} U+3002 → 縦の字形、{@code mark} a の錨 (250, 600) にマークの錨 (-100, 550)）。
 */
class OtShaperTest {

    private static final int F_I = 4, A_ALT = 6, IDEO_STOP_VERT = 9;

    private static final OutlineFontFace FACE = new OutlineFontFace(new SystemFonts(List.of(new SystemFonts.Face(
            Path.of("core/src/test/resources/fonts/shaping/shape-test.ttf").toAbsolutePath(), 0, Set.of("shape test"), "Shape Test",
            400, false, 5)), Locale.ENGLISH), List.of("shape test"), List.of());

    private static FontStyle style(String features, float letterSpacing) {
        return new FontStyle(100f, false, false, letterSpacing, 400, true, 100f, features);
    }

    @Test
    @DisplayName("liga: f i を合字 1 字にし、幅・字の位置・描く字形が同じ成形を読む")
    void ligature() {
        FontStyle st = style(null, 0);
        assertEquals(50f, FACE.advance("fi", st), 1e-3, "合字の送り幅 500 単位");
        ShapedText s = FACE.shaped("fi", st);
        assertNotNull(s);
        assertEquals(1, s.length());
        assertEquals(F_I, s.glyph(0));
        assertArrayEquals(new float[]{0f, 25f, 50f}, FACE.positions("fi", st), 1e-3f, "合字の中の字の境目は等分");
    }

    @Test
    @DisplayName("font-variant-ligatures: none と字間は合字を止める（CSS Text 3 §8.2）")
    void ligaturesCanBeTurnedOff() {
        assertEquals(55f, FACE.advance("fi", style(FontFeatures.of(null, "none", null, false), 0)), 1e-3);
        assertEquals(55f, FACE.advance("fi", style(FontFeatures.of(null, null, "\"liga\" off", false), 0)), 1e-3);
        assertEquals(55f + 2 * 3f, FACE.advance("fi", style(null, 3f)), 1e-3, "字間が 0 でなければ合字にしない");
    }

    @Test
    @DisplayName("既定で無視する字（SHY）は字形を置かず、前後の字の合字を妨げない。ZWNJ は合字を止める")
    void ignorablesDoNotBreakShaping() {
        FontStyle st = style(null, 0);
        assertEquals(50f, FACE.advance("f­i", st), 1e-3);
        assertArrayEquals(new float[]{0f, 25f, 25f, 50f}, FACE.positions("f­i", st), 1e-3f, "SHY は次の字の位置");
        assertEquals(55f, FACE.advance("f‌i", st), 1e-3);
    }

    @Test
    @DisplayName("@font-face の font-feature-settings は面に掛かり、プロパティの値が後から勝つ")
    void faceDescriptorFeatures() {
        OutlineFontFace off = new OutlineFontFace(new SystemFonts(List.of(new SystemFonts.Face(
                Path.of("core/src/test/resources/fonts/shaping/shape-test.ttf").toAbsolutePath(), 0, Set.of("shape off"), "Shape Off",
                400, false, 5, null, null, FontFeatures.of(null, null, "\"liga\" off", false))), Locale.ENGLISH), List.of("shape off"), List.of());
        assertEquals(55f, off.advance("fi", style(null, 0)), 1e-3);
        assertEquals(50f, off.advance("fi", style(FontFeatures.of(null, null, "\"liga\" on", false), 0)), 1e-3);
    }

    @Test
    @DisplayName("強い字の無い並び（数字・記号）は latn で成形する（リストの番号と本文で字形をそろえる）")
    void commonOnlyRunUsesLatin() {
        assertEquals(OtLayout.tag("latn"), OtShaper.scriptOf("1. ", 0, 3));
        assertEquals(OtLayout.tag("hani"), OtShaper.scriptOf("1.漢", 0, 3));
    }

    @Test
    @DisplayName("font-language-override: 言語の札の LangSys（TRK は liga を持たない）を選ぶ")
    void languageOverride() {
        assertEquals(55f, FACE.advance("fi", style(FontFeatures.of(null, null, null, false, "\"TRK\""), 0)), 1e-3);
        assertEquals(50f, FACE.advance("fi", style(FontFeatures.of(null, null, null, false, "\"SRB\""), 0)), 1e-3, "無い札は既定");
        assertEquals("@lng=TRK ", FontFeatures.of(null, null, null, false, "'TRK'"));
    }

    @Test
    @DisplayName("前後を見る文脈（calt）と font-feature-settings の代わりの字（ss01）")
    void contextualAndStylisticSets() {
        ShapedText calt = FACE.shaped("af", style(null, 0));
        assertEquals(A_ALT, calt.glyph(0), "a' f → a.alt");
        assertEquals(52f + 30f, calt.advance(), 1e-3);
        assertNull(FACE.shaped("ai", style(null, 0)), "後ろが f でなければ置き換えない（何も変わらない並びは成形の結果を持たず、字ごとの経路で測る）");
        ShapedText ss01 = FACE.shaped("ai", style(FontFeatures.of(null, null, "'ss01'", false), 0));
        assertEquals(A_ALT, ss01.glyph(0));
    }

    @Test
    @DisplayName("GPOS のマーク: 結合の字を基の字の錨に重ね、送り幅は 0")
    void markToBase() {
        ShapedText s = FACE.shaped("á", style(null, 0));
        assertEquals(2, s.length());
        assertEquals(50f, s.advance(), 1e-3, "マークは送らない");
        // 基の錨 x 250 − (マークの位置 500 + マークの錨 −100) = −150 単位、縦は 600 − 550 = 50 単位上
        assertEquals(50f - 15f, s.x(1), 1e-3);
        assertEquals(-5f, s.dy(1), 1e-3);
    }

    @Test
    @DisplayName("縦書きの正立は vert の字形（句読点の位置）")
    void verticalForms() {
        assertNull(FACE.shaped("。", style(null, 0)), "横書きでは置き換えない");
        assertEquals(IDEO_STOP_VERT, FACE.shaped("。", style(FontFeatures.vertical(null), 0)).glyph(0));
    }

    @Test
    @DisplayName("機能の値は札の順に並べた鍵にし、font-feature-settings が font-variant-ligatures に勝つ")
    void featureKey() {
        assertNull(FontFeatures.of(null, "normal", "normal", false));
        assertEquals("calt=0,clig=0,dlig=0,hlig=0,liga=1", FontFeatures.of(null, "none", "\"liga\" 1", false));
        assertEquals("kern=0", FontFeatures.of(null, null, null, true));
        assertFalse(style("kern=0", 0).kerning(), "kern=0 は詰めない");
        assertNull(FontFeatures.of(null, null, "\"toolong\" 1, \"ab\" 1, \"liga\" -1", false), "解けない項目は捨てる");
        assertEquals("vert=1", FontFeatures.vertical(null));
        assertEquals("c2sc=1,liga=0,smcp=1,tnum=1", FontFeatures.of(List.of("all-small-caps", "tabular-nums"), null, "\"liga\" 0", false),
                "font-variant の大文字・数字の語も機能にする");
    }

    /** 共有の面の表を読む、記憶の空の読み口（面の実体はプロセスで共有するので、記憶の数を数えるテストは自分の読み口を作る）。 */
    private static OtShaper.FaceLayout freshLayout() {
        OtShaper.FaceLayout shared = FACE.primaryFace(style(null, 0)).layout();
        return new OtShaper.FaceLayout(shared.gsub, shared.gpos);
    }

    @Test
    @DisplayName("lookup の記憶の鍵は解いた機能の札: 既定と同じに解ける値（liga 1・dlig 0・kern・空白の並び）は 1 件を共有する（BX-330 ③）")
    void lookupMemoKeyIsTheResolvedRequest() {
        OtShaper.FaceLayout fl = freshLayout();
        int latn = OtLayout.tag("latn");
        OtShaper.Plan base = fl.lookups(latn, null, false, false);
        assertNotNull(base);
        for (String f : new String[]{"liga=1", "dlig=0", "kern=0", "dlig=0,kern=0,liga=1", "ss01=1,ss01=0"}) {
            assertSame(base, fl.lookups(latn, f, false, false), f + " は既定と同じ要求");
        }
        assertEquals(1, fl.remembered(), "作者の文字列ごとに件を増やさない");
        assertNotSame(base, fl.lookups(latn, "liga=0", false, false), "値の違う札は別の要求");
        assertNotSame(base, fl.lookups(latn, null, true, false), "縦書きは vert の札で別の要求");
        assertNotSame(base, fl.lookups(latn, null, false, true), "字間は任意の合字の値 0 で別の要求");
        assertEquals(4, fl.remembered());
    }

    @Test
    @DisplayName("lookup の記憶は面ごとに上限で止まり、空にした後も同じ要求は同じ並びに解ける（BX-330 ③。以前は上限が無かった）")
    void lookupMemoIsBounded() {
        OtShaper.FaceLayout fl = freshLayout();
        int latn = OtLayout.tag("latn");
        OtShaper.Plan ss01 = fl.lookups(latn, "ss01=1", false, false);
        for (int i = 0; i < OtShaper.FaceLayout.LIMIT * 4; i++) {
            fl.lookups(latn, String.format(Locale.ROOT, "x%03d=1", i), false, false);
            assertTrue(fl.remembered() <= OtShaper.FaceLayout.LIMIT, "上限 " + OtShaper.FaceLayout.LIMIT + " を超えた: " + fl.remembered());
        }
        OtShaper.Plan again = fl.lookups(latn, "ss01=1", false, false);
        assertNotSame(ss01, again, "空にした後は解き直す");
        assertArrayEquals(ss01.sub, again.sub, "解き直した並びは同じ");
        assertArrayEquals(ss01.subValues, again.subValues);
        assertArrayEquals(ss01.marks, again.marks);
        assertArrayEquals(ss01.touched, again.touched, "当たるために要る字形も同じ");
        for (java.lang.reflect.Field f : OtShaper.FaceLayout.class.getDeclaredFields()) {
            assertFalse(java.lang.reflect.Modifier.isVolatile(f.getModifiers()), "直前の 1 件の volatile の層を戻さない: " + f.getName());
        }
    }
}
