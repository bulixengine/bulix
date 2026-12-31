package io.github.bulixengine.core.l1_base.text.font;

import org.junit.jupiter.api.*;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FontFaceRulesTest {

    @AfterEach void reset() { io.github.bulixengine.core.l5_host.engine_context.EngineContext.global().updateHost(h -> h.base(b -> b.withFontReader(null))); }

    @Test @DisplayName("書体名は引用符を外して小文字にする")
    void clean() {
        assertEquals("segoe ui", FontFaceRules.cleanFamilyName("  \"Segoe UI\" "));
        assertEquals("", FontFaceRules.cleanFamilyName(null));
        assertTrue(FontFaceRules.isWebSansSerifFamily("'Helvetica Neue'"));
        assertFalse(FontFaceRules.isWebSansSerifFamily("Comic Sans"));
    }

    @Test @DisplayName("font-weight 記述子")
    void weight() {
        assertEquals(700, io.github.bulixengine.core.l1_base.text.text_types.FontStyle.weight("bold"));
        assertEquals(400, io.github.bulixengine.core.l1_base.text.text_types.FontStyle.weight("normal"));
        assertEquals(100, io.github.bulixengine.core.l1_base.text.text_types.FontStyle.weight("100 900"));
        assertEquals(400, io.github.bulixengine.core.l1_base.text.text_types.FontStyle.weight("weird"));
    }

    @Test @DisplayName("@font-face を解いて取り除き、sink へ渡す。src の無いものは捨てる")
    void extract() {
        String css = "a{color:red} @font-face { font-family: 'My Font'; src: url(\"mod:fonts/my.woff2\"); font-weight: bold; font-style: italic }"
                + " @font-face { font-family: Broken } b{x:y}";
        List<FontFaceRules.FaceDecl> got = new ArrayList<>();
        String rest = FontFaceRules.extractAndRegister(css, got::add);
        assertEquals("a{color:red}   b{x:y}", rest);
        assertEquals(1, got.size());
        var d = got.get(0);
        assertEquals("my font", d.family());
        assertEquals("mod:fonts/my.woff2", d.src());
        assertEquals(700, d.weight());
        assertTrue(d.italic());
        assertEquals("a{}", FontFaceRules.extractAndRegister("a{}", null));
    }

    @Test @DisplayName("書体の形でない名前は読み手を呼ばない。ns:path は font/ を挟んだ置き場も試す。WOFF・WOFF2 も読む（BX-308 ③）")
    void readerCandidates() {
        List<String> asked = new ArrayList<>();
        io.github.bulixengine.core.l5_host.engine_context.EngineContext.global().updateHost(h -> h.base(b -> b.withFontReader(s -> { asked.add(s); return null; })));
        FontFaceRules.extractAndRegister("@font-face{font-family:a;src:url(x:f.json)}", null);
        assertTrue(asked.isEmpty());
        FontFaceRules.extractAndRegister("@font-face{font-family:b;src:url(x:f.ttf)}", null);
        assertEquals(List.of("x:f.ttf", "x:font/f.ttf"), asked);
        asked.clear();
        FontFaceRules.extractAndRegister("@font-face{font-family:c;src:url(x:f.woff2)}", null);
        assertEquals(List.of("x:f.woff2", "x:font/f.woff2"), asked);
    }

    @Test @DisplayName("src の並びは読める形の url() を順に試す（local()・知らない format() は飛ばす。BX-308 ③）")
    void sourceList() {
        assertEquals(List.of("a.woff2", "b.woff", "c"), FontFaceRules.parseSources(
                "local(Foo), url(a.woff2) format('woff2'), url(x.svg#f) format('svg'), url(b.woff), url(c) format(\"truetype\"), url(d.eot) format(\"embedded-opentype\")"));
        assertEquals(List.of(), FontFaceRules.parseSources("local(Foo)"));
        List<String> asked = new ArrayList<>();
        io.github.bulixengine.core.l5_host.engine_context.EngineContext.global().updateHost(h -> h.base(b -> b.withFontReader(s -> { asked.add(s); return null; })));
        FontFaceRules.extractAndRegister("@font-face{font-family:d;src:url(first.woff2) format('woff2'), url(second.ttf)}", null);
        assertEquals(List.of("first.woff2", "second.ttf"), asked, "読めなければ次の候補");
    }

    @Test @DisplayName("宣言は引用符と括弧の外の ; で割る（data: の URL の ; ・ , で割らない。BX-308 ③）")
    void dataUrlSource() {
        String data = "data:font/woff2;base64,d09GMgABAAAA";
        FontFaceRules.FaceDecl d = FontFaceRules.parseFontFaceBlock("font-family: x; src: url(\"" + data + "\") format(\"woff2\"); font-weight: 700");
        assertNotNull(d);
        assertEquals(List.of(data), d.sources());
        assertEquals(700, d.weight());
    }

    @Test @DisplayName("ホストが自分の書体と答えた名前はホストの書体で描き、答えない名前はホストの書体にしない")
    void prefersHostFont() {
        assertTrue(FontFaceRules.prefersHostFont("Zork Font", n -> n.equals("zork font")), "ホストの名前（小文字で問う）");
        assertTrue(FontFaceRules.prefersHostFont("'Zork Font', serif", n -> n.equals("zork font")), "並びの先頭がホストの書体");
        assertFalse(FontFaceRules.prefersHostFont("host:default", n -> false), "名前の形（ns:path）をエンジンは判定しない（ホストの判定。BX-340）");
    }
}
