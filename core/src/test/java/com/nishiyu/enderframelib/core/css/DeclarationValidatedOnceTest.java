package com.nishiyu.enderframelib.core.css;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 宣言は解析のときに 1 回だけ確かめて前処理する（M7-5。{@link CompiledDeclarations.Builder}）。以前は解析のとき（{@code declare}）に
 * 文法で確かめた宣言を、最初のカスケードで字句から読み直してもう 1 度照合し、ショートハンドは確かめるときと前処理のときの 2 度展開して
 * いた。解析した規則は前処理を持って生まれ、セレクタのリストの規則はそれを共有する。
 */
class DeclarationValidatedOnceTest {

    private static CompiledDeclarations.Builder parse(String... decls) {
        CompiledDeclarations.Builder b = new CompiledDeclarations.Builder(null);
        for (int i = 0; i < decls.length; i += 2) {
            b.declare(new CssSyntax.Declaration(decls[i], CssSyntax.parseComponentValues(decls[i + 1]), false));
        }
        return b;
    }

    @Test
    void invalidDeclarationsAreDroppedAtParseTimeAndKeepTheEarlierOne() {
        CompiledDeclarations.Builder b = parse("width", "10px", "width", "10", "margin", "1px", "margin", "1px 2px 3px 4px 5px",
                "color", "red", "color", "notacolor", "--x", "anything");
        assertEquals("{width=10px, margin=1px, color=red, --x=anything}", b.texts().toString());
        CompiledDeclarations c = b.build();
        assertEquals(4, c.n);
        for (int i = 0; i < c.n; i++) assertFalse(c.invalid[i], c.names[i] + " は確かめ済み");
        assertNotNull(c.expanded[1], "ショートハンドは解析のときに展開してある");
        assertEquals("1px", c.expanded[1].values()[0].text);
    }

    @Test
    void laterDeclarationMovesToTheEndAndSubstitutionsWait() {
        CompiledDeclarations.Builder b = parse("color", "red", "width", "1px", "color", "blue", "margin", "var(--m)",
                "padding", "attr(data-p)", "border", "inherit", "background", "revert");
        assertEquals("{width=1px, color=blue, margin=var(--m), padding=attr(data-p), border=inherit, background=revert}",
                b.texts().toString());
        CompiledDeclarations c = b.build();
        assertNull(c.expanded[2], "var() は要素ごとに置き換えてから展開する");
        assertFalse(c.invalid[2]);
        assertTrue(c.invalid[3], "attr() だけのショートハンドは受け取るが、展開できないので適用で読み飛ばす");
        assertNotNull(c.expanded[4], "全域キーワードは全ロングハンドへ");
        assertNull(c.expanded[5], "revert は展開しない");
        assertTrue(c.mentionsRevert);
    }

    @Test
    void acceptsAgreesWithTheBuilder() {
        String[][] decls = {{"width", "calc(10px + 5%)"}, {"width", "10"}, {"flex", "1 10px 2"}, {"flex", "1 1 0"},
            {"background", "red url(a.png) no-repeat"}, {"background", "red red"}, {"will-change", "transform, opacity"},
            {"grid-area", "a / b / c / d / e"}, {"font", "bold 12px serif"}, {"font", "12px"}};
        for (String[] d : decls) {
            boolean kept = !parse(d[0], d[1]).isEmpty();
            assertEquals(CompiledDeclarations.accepts(d[0], d[1]), kept, d[0] + ": " + d[1]);
        }
    }

    @Test
    void parsedRulesAreBornCompiledAndSelectorListsShareIt() {
        StyleSheet sheet = CssParser.parse("a, b, i { color: red; margin: 1px 2px; width: 10 } p { color: blue !important }", 800);
        StyleSheet.StyleRule a = sheet.rules().get(0), b = sheet.rules().get(1), i = sheet.rules().get(2);
        assertSame(a.compiled(), b.compiled(), "セレクタのリストの規則は前処理を共有する");
        assertSame(a.compiled(), i.compiled());
        assertSame(a.properties, b.properties);
        assertEquals("{color=red, margin=1px 2px}", a.properties.toString(), "不正な width は解析のときに捨てた");
        assertThrows(UnsupportedOperationException.class, () -> a.properties.put("x", "y"));
        assertSame(a.compiled(), a.copy().compiled(), "写しも同じ前処理");
    }

    @Test
    void hostWrittenMapsAreCheckedOnceAtCompileTime() {
        Map<String, String> d = new LinkedHashMap<>();
        d.put("width", "10");
        d.put("height", "5px");
        CompiledDeclarations c = new StyleSheet.StyleRule("div", d).compiled();
        assertTrue(c.invalid[0], "確かめていない表の不正な値は印を付けて読み飛ばす");
        assertFalse(c.invalid[1]);
    }

    @Test
    void bindingOverlayReusesTheValidatedInlineDeclarations() {
        CompiledDeclarations base = parse("width", "10px", "color", "red", "flex", "1").build();
        Map<String, String> overlay = new LinkedHashMap<>();
        overlay.put("width", "50%");
        overlay.put("opacity", "0.5");
        overlay.put("height", "-1px");
        CompiledDeclarations c = CompiledDeclarations.overlaid(base, overlay, null);
        assertArrayEquals(new String[]{"width", "color", "flex", "opacity", "height"}, c.names, "同じ名前は元の位置、新しい名前は後ろ");
        assertEquals("50%", c.values[0].text);
        assertSame(base.values[1], c.values[1], "属性の宣言は前処理を使い回す");
        assertSame(base.expanded[2], c.expanded[2]);
        assertTrue(c.invalid[4], "書き込み値は確かめる");
        assertSame(base, CompiledDeclarations.overlaid(base, Map.of(), null));
        assertNull(CompiledDeclarations.overlaid(null, Map.of(), null));
    }
}
