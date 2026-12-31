package io.github.bulixengine.core.l1_base.text.font;

import io.github.bulixengine.core.l2_document.css.selector_matching.CascadeOrigin;
import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** {@code @font-face} の記述子と書体の照合（CSS Fonts 4 §4.5・§5.2。BX-308 ③）。 */
class FontMatchingTest {

    @Test
    @DisplayName("unicode-range: 1 字・範囲・? の桁を解き、重なりをまとめる。有効な範囲が無ければ null")
    void unicodeRange() {
        UnicodeRange r = UnicodeRange.parse("U+0020, u+0061");
        assertTrue(r.contains(0x20));
        assertTrue(r.contains('a'));
        assertFalse(r.contains('b'));
        UnicodeRange wild = UnicodeRange.parse("U+4??");
        assertTrue(wild.contains(0x400));
        assertTrue(wild.contains(0x4FF));
        assertFalse(wild.contains(0x500));
        UnicodeRange span = UnicodeRange.parse("U+0-7F, U+40-FF, U+3000-303F");
        assertEquals(UnicodeRange.parse("U+0-FF, U+3000-303F"), span, "重なる範囲はまとめる");
        assertTrue(span.contains(0x3010));
        assertFalse(span.contains(0x100));
        assertNull(UnicodeRange.parse("U+XYZ, U+20-10, nonsense"), "無効な項目だけなら記述子が無いのと同じ");
        assertTrue(UnicodeRange.parse("U+110000-1FFFFF") == null || !UnicodeRange.parse("U+110000-1FFFFF").contains(0x110000));
    }

    @Test
    @DisplayName("font-stretch のキーワードと百分率")
    void stretchValues() {
        assertEquals(75f, FontStyle.stretchPercent("condensed"));
        assertEquals(150f, FontStyle.stretchPercent("extra-expanded"));
        assertEquals(87.5f, FontStyle.stretchPercent("87.5%"));
        assertEquals(100f, FontStyle.stretchPercent("normal"));
        assertEquals(100f, FontStyle.stretchPercent(null));
    }

    @Test
    @DisplayName("幅の照合: 通常以下を求めれば狭い側から、広い側は後（CSS Fonts 4 §5.2 の 4a）")
    void stretchMatching() {
        List<SystemFonts.Face> family = List.of(face(3), face(5), face(7));
        assertEquals(3, SystemFonts.match(family, 400, false, 75f).face().widthClass());
        assertEquals(5, SystemFonts.match(family, 400, false, 100f).face().widthClass());
        assertEquals(3, SystemFonts.match(family, 400, false, 87.5f).face().widthClass(), "87.5% は狭い 75% を先に選ぶ");
        assertEquals(7, SystemFonts.match(family, 400, false, 112.5f).face().widthClass(), "112.5% は広い 125% を先に選ぶ");
        assertEquals(5, SystemFonts.match(List.of(face(5), face(7)), 400, false, 75f).face().widthClass(), "狭い面が無ければ広い側の最も近い面");
    }

    @Test
    @DisplayName("@media の条件が偽の @font-face は登録しない（@supports も同じ）")
    void fontFaceUnderFalseConditionIsIgnored() {
        List<String> seen = new ArrayList<>();
        // 受け手は文脈の差し込み口（BX-337）
        var ctx = new io.github.bulixengine.core.l5_host.engine_context.EngineContext(
                io.github.bulixengine.core.l5_host.engine_context.EngineContext.global().host().base(b -> b.withFontFaceRules(seen::add)));
        io.github.bulixengine.core.l5_host.engine_context.EngineContext.runWith(ctx, () -> CssParser.parse("@media not all { @font-face { font-family: hidden; src: url(a.woff) } }"
                            + "@supports (display: nonsense) { @font-face { font-family: unsupported; src: url(b.woff) } }"
                            + "@media all { @font-face { font-family: shown; src: url(c.woff) } }",
                    CssParser.MediaEnvironment.of(320, 200), CascadeOrigin.AUTHOR));
        assertEquals(1, seen.size());
        assertTrue(seen.get(0).contains("shown"));
        assertFalse(seen.get(0).contains("hidden"));
        assertFalse(seen.get(0).contains("unsupported"));
    }

    private static SystemFonts.Face face(int widthClass) {
        return new SystemFonts.Face(null, widthClass, Set.of("f"), "F" + widthClass, 400, false, widthClass);
    }
}
