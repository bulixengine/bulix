package io.github.bulixengine.core.l1_base.text.font;

import io.github.bulixengine.core.l1_base.text.text_types.FallbackFontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import io.github.bulixengine.core.l1_base.text.text_types.TextMemo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 行を組む側が語を範囲のまま測る口（{@link FontFace#advance(String, int, int, FontStyle)}。BX-336）が、部分文字列を作って測る口と同じ
 * 値を返すこと（成形する書体・しない書体・簡易書体、字間、双方向の書式文字、代用対、記憶に当たる・外れる順）と、記憶の範囲の照会
 * （{@link TextMemo#get(String, int, int, Object)}）が同じ文字の並びの値だけを返すこと。
 */
class RangeAdvanceTest {

    private static final OutlineFontFace SHAPE_TEST = new OutlineFontFace(new SystemFonts(List.of(new SystemFonts.Face(
            Path.of("core/src/test/resources/fonts/shaping/shape-test.ttf").toAbsolutePath(), 0, Set.of("shape test"), "Shape Test",
            400, false, 5)), Locale.ENGLISH), List.of("shape test"), List.of());

    private static final String[] TEXTS = {
            "Row item #12 alpha beta gamma delta", " fi af ia á fi ", "x‏y‫z abc", "😀 emoji 😀",
            "office waffle", "a", "#", "あいう kana", "f­i f‌i"};

    private static List<FontFace> faces() {
        List<FontFace> out = new ArrayList<>(List.of(SHAPE_TEST, FallbackFontFace.INSTANCE));
        SystemFonts system = SystemFonts.system();
        if (system.hasFamily("Arial")) out.add(system.resolve("Arial"));
        return out;
    }

    @Test
    @DisplayName("範囲で測る幅は部分文字列で測る幅と同じ（記憶に外れた初めの照会でも、当たった後でも）")
    void rangeAdvanceMatchesSubstring() {
        for (FontFace face : faces()) {
            for (float spacing : new float[]{0f, 1.5f}) {
                for (boolean bold : new boolean[]{false, true}) {
                    FontStyle st = new FontStyle(15f, bold, false, spacing);
                    for (String t : TEXTS) {
                        for (int a = 0; a < t.length(); a++) {
                            for (int b = a + 1; b <= t.length(); b++) {
                                if (Character.isLowSurrogate(t.charAt(a)) || b < t.length() && Character.isLowSurrogate(t.charAt(b))) continue;
                                float range = face.advance(t, a, b, st); // 先に範囲で（外れて覚える）
                                float sub = face.advance(t.substring(a, b), st);
                                float again = face.advance(t, a, b, st); // 当たる
                                String where = face + " \"" + t.substring(a, b) + "\" bold=" + bold + " spacing=" + spacing;
                                assertEquals(sub, range, 0f, where);
                                assertEquals(sub, again, 0f, where);
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("記憶の範囲の照会は、同じ文字の並び・同じ指定の値だけを返す（長さ・字・指定の違いは外れ）")
    void memoRangeLookupMatchesOnlyTheSameText() {
        TextMemo<String, Integer> memo = new TextMemo<>(16);
        memo.put("abc", "s", 1);
        assertEquals(1, memo.get("xabcx", 1, 4, "s"));
        assertEquals(1, memo.get("abc", 0, 3, "s"));
        assertNull(memo.get("xabdx", 1, 4, "s"), "字が違う");
        assertNull(memo.get("xabcdx", 1, 5, "s"), "長さが違う");
        assertNull(memo.get("xabcx", 1, 4, "t"), "指定が違う");
        assertNull(memo.get("xabcx", 0, 3, "s"), "位置が違う");
        memo.put("bcd", "s", 2);
        assertEquals(2, memo.get("abcde", 1, 4, "s"));
        assertEquals(1, memo.get("zabcz", 1, 4, "s"), "別の語を入れても前の語に当たる（組の 2 列）");
    }
}
