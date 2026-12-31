package io.github.bulixengine.core.l2_document.dom.html_parser;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/** 名前付きの文字参照（HTML §13.2.5.73）を、WHATWG の表の全ての項目と、最長一致の境目で確かめる。 */
class CharacterReferencesTest {

    private static Map<String, String> entities() throws IOException {
        Map<String, String> out = new TreeMap<>();
        try (var in = CharacterReferences.class.getResourceAsStream("/io/github/bulixengine/core/l2_document/dom/entities.txt")) {
            for (String line : new String(in.readAllBytes(), StandardCharsets.US_ASCII).lines().toList()) {
                if (line.startsWith("#")) continue;
                String[] p = line.split(" ");
                StringBuilder chars = new StringBuilder();
                for (String hex : p[1].split(",")) chars.appendCodePoint(Integer.parseInt(hex, 16));
                out.put(p[0], chars.toString());
            }
        }
        return out;
    }

    @Test
    void everyNameInTheTableIsDecoded() throws IOException {
        Map<String, String> all = entities();
        assertEquals(2231, all.size());
        for (var e : all.entrySet()) {
            assertEquals(e.getValue(), CharacterReferences.decode("&" + e.getKey(), false), e.getKey());
            assertEquals("a" + e.getValue() + " b", CharacterReferences.decode("a&" + e.getKey() + " b", true), e.getKey());
        }
    }

    /** 名前の途中まで・名前の続きのある文字列は、書き出しに含まれるいちばん長い名前で解く。 */
    @Test
    void theLongestNameThatStartsTheTextWins() throws IOException {
        Map<String, String> all = entities();
        for (String name : all.keySet()) {
            for (String text : new String[]{name.substring(0, name.length() - 1), name + "x", name + ";", name + "é"}) {
                String expected = "&" + text;
                for (int n = text.length(); n > 0; n--) {
                    String chars = all.get(text.substring(0, n));
                    if (chars == null) continue;
                    expected = chars + text.substring(n);
                    break;
                }
                assertEquals(expected, CharacterReferences.decode("&" + text, false), text);
            }
        }
    }

    @Test
    void aNameWithoutASemicolonIsLeftAloneInAnAttribute() {
        assertEquals("?a=1&copy=2", CharacterReferences.decode("?a=1&copy=2", true));
        assertEquals("&copyx", CharacterReferences.decode("&copyx", true));
        assertEquals("©x", CharacterReferences.decode("&copyx", false));
        assertEquals("¬it; ∉", CharacterReferences.decode("&notit; &notin;", false));
        assertEquals("&", CharacterReferences.decode("&", false));
        assertEquals("& &; &zz;", CharacterReferences.decode("& &; &zz;", false));
        assertEquals("&lt;", CharacterReferences.decode("&amp;lt;", false));
    }
}
