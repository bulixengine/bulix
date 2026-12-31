package io.github.bulixengine.core.l1_base.text;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** UAX #9 による視覚順への並べ替え。 */
public class BidiTextTest {

    private static final String SHALOM = "שלום"; // שלום

    @Test
    void latinTextIsReturnedUntouched() {
        String text = "Hello, world";
        assertFalse(BidiText.hasRtl(text));
        assertSame(text, BidiText.toVisual(text, null));
        assertSame(text, BidiText.toVisual(text, true));
    }

    @Test
    void rtlRunIsReversedForLeftToRightDrawing() {
        assertTrue(BidiText.hasRtl(SHALOM));
        // 論理順 שלום は、左から描くとき ם ו ל ש の順
        assertEquals("םולש", BidiText.toVisual(SHALOM, null));
    }

    @Test
    void embeddedLatinKeepsItsDirectionInsideRtlText() {
        String logical = SHALOM + " abc " + SHALOM;
        String visual = BidiText.toVisual(logical, true);
        // 基底が右から左: 論理の最初の語が右端に来る。abc は左から右のまま
        String rev = new StringBuilder(SHALOM).reverse().toString();
        assertEquals(rev + " abc " + rev, visual);
    }

    @Test
    void baseDirectionDecidesWhereNeutralsGo() {
        String logical = "abc " + SHALOM;
        assertEquals("abc " + new StringBuilder(SHALOM).reverse(), BidiText.toVisual(logical, false));
        // 基底が右から左だと、論理の先頭の abc が右端になる
        assertEquals(new StringBuilder(SHALOM).reverse() + " abc", BidiText.toVisual(logical, true));
        // 向きを指定しない（最初の強い文字）: abc が先頭なので左から右
        assertEquals("abc " + new StringBuilder(SHALOM).reverse(), BidiText.toVisual(logical, null));
    }

    @Test
    void bracketsAreMirroredInsideRtlRuns() {
        String logical = "א(ב)"; // א(ב)
        assertEquals("(ב)א", BidiText.toVisual(logical, true));
    }

    @Test
    void digitsInsideRtlTextStayLeftToRight() {
        String logical = "א 123 ב";
        assertEquals("ב 123 א", BidiText.toVisual(logical, true));
    }

    /**
     * BX-223: {@link BidiText#hasRtl} は文字列を作業用の配列（以前は {@code ThreadLocal}）へ写さずに字ごとに判定する。
     * 全ての字（未割り当て・代用対の片方だけを含む）で {@link java.text.Bidi#requiresBidi} と同じ答えになること。
     */
    @Test
    void hasRtlMatchesRequiresBidiForEveryCodePoint() {
        java.util.List<String> bad = new java.util.ArrayList<>();
        for (int cp = 0; cp <= Character.MAX_CODE_POINT; cp++) {
            char[] one = Character.toChars(cp);
            String s = new String(one);
            boolean expected = java.text.Bidi.requiresBidi(one, 0, one.length);
            // 前後に判定を飛ばす字（ASCII・かな）を置いても同じ
            if (BidiText.hasRtl(s) != expected || BidiText.hasRtl("a" + s + "あ") != expected) {
                bad.add(Integer.toHexString(cp));
                if (bad.size() > 20) break;
            }
        }
        assertEquals(java.util.List.of(), bad, "requiresBidi と答えが違う字");
    }

    @Test
    void hasRtlMatchesRequiresBidiOnMixedStrings() {
        int[] pool = {'a', ' ', '1', 0x05D0, 0x0627, 0x0661, 0x2014, 0x201C, 0x202B, 0x202E, 0x2067, 0x200F, 0x200E,
                0xD800, 0xDC00, 0x1F600, 0x10900, 0x08A0, 0xFB1D, 0xFEFC, 0x3042, 0x05FF};
        java.util.Random rnd = new java.util.Random(9);
        for (int i = 0; i < 50_000; i++) {
            StringBuilder sb = new StringBuilder();
            int len = rnd.nextInt(8);
            for (int k = 0; k < len; k++) sb.appendCodePoint(pool[rnd.nextInt(pool.length)]);
            String s = sb.toString();
            char[] chars = s.toCharArray();
            assertEquals(java.text.Bidi.requiresBidi(chars, 0, chars.length), BidiText.hasRtl(s), () -> "入力: " + s.codePoints()
                    .mapToObj(Integer::toHexString).toList());
        }
    }

    // ---- BX-308: 双方向の書式文字は並べ替えの入力で、出力からは除く ----

    @Test
    void formattingCharactersAreRemovedFromTheVisualOutput() {
        assertEquals("ab", BidiText.toVisual("a\u200Eb", null)); // LRM だけ（並べ替え不要でも除く）
        assertEquals("ab", BidiText.toVisual("a\u202Ab\u202C", null));
        assertTrue(io.github.bulixengine.core.l1_base.text.text_types.BidiFormat.has("a\u2067b"));
        assertFalse(io.github.bulixengine.core.l1_base.text.text_types.BidiFormat.has("abc​")); // ZWSP は双方向の書式文字ではない
        String latin = "plain";
        assertSame(latin, BidiText.toVisual(latin, null));
    }

    @Test
    void rtlOverrideReversesLatinText() {
        // RLO abc PDF: 強い向きを持たない字でなくても、右から左の上書きで abc が逆順に並ぶ
        assertEquals("cba", BidiText.toVisual("\u202Eabc\u202C", null));
    }

    @Test
    void ltrOverrideKeepsHebrewInLogicalOrder() {
        assertEquals(SHALOM, BidiText.toVisual("\u202D" + SHALOM + "\u202C", true).replace("\u202D", ""));
    }

    @Test
    void rtlIsolateReordersItsContentOnly() {
        // a RLI בג PDI b: 分離の中だけが右から左で、前後の a と b は左から右のまま
        String visual = BidiText.toVisual("a\u2067בג\u2069b", false);
        assertEquals("aגבb", visual);
    }

    @Test
    void firstStrongIsolatePicksTheContentDirection() {
        assertEquals("xגבy", BidiText.toVisual("x\u2068בג\u2069y", false));
        assertEquals("x" + "ab" + "y", BidiText.toVisual("x\u2068ab\u2069y", false));
    }

    @Test
    void rlmMakesTrailingPunctuationBelongToTheRtlRun() {
        // 基底が左から右でも、RLM は直前の中立文字を右から左の側へ置く
        String logical = SHALOM + "!\u200F";
        String visual = BidiText.toVisual(logical, false);
        assertFalse(visual.contains("\u200F"));
        assertTrue(visual.startsWith("!"), visual);
    }

    // ---- BX-308: CSS の unicode-bidi の値の書式文字・段落の段・片の描く順 ----

    private static String wrap(String text, String mode, boolean rtl) {
        return BidiText.opening(mode, rtl) + text + BidiText.closing(mode);
    }

    @Test
    void bidiOverrideFollowsTheCssDirection() {
        String logical = "> ab > " + SHALOM;
        // direction: ltr + bidi-override: ヘブライ文字も論理順のまま左から右に並ぶ
        assertEquals(logical, BidiText.toVisual(wrap(logical, "bidi-override", false), true));
        // direction: rtl + bidi-override: 全体が右から左（ラテン文字も逆順）
        assertEquals("cba", BidiText.toVisual(wrap("abc", "bidi-override", true), true));
    }

    @Test
    void embedAndIsolateStartANestedLevel() {
        assertEquals("a" + new StringBuilder(SHALOM).reverse() + "b",
                BidiText.toVisual("a" + wrap(SHALOM, "embed", true) + "b", false));
        assertEquals("a" + new StringBuilder(SHALOM).reverse() + "b",
                BidiText.toVisual("a" + wrap(SHALOM, "isolate", true) + "b", false));
        assertEquals("ab", wrap("ab", "normal", false));
    }

    /** 段落の段: 左から右の段落の中の右から左の語は段 1、全て偶数なら null（並べ替えも鏡像化も要らない）。 */
    @Test
    void levelsMarkRtlRunsAndAreNullWithoutOddLevels() {
        byte[] lv = BidiText.levels("ab " + SHALOM, false);
        assertEquals(0, lv[0]);
        assertEquals(1, lv[3]);
        assertEquals(null, BidiText.levels("abc def", false));
        assertEquals(null, BidiText.levels(wrap("abc", "bidi-override", false), false)); // 段 2 は偶数
        // 段落の区切りの後ろは段落ごとに最初の強い文字で向きを決める（plaintext）
        byte[] two = BidiText.levels(SHALOM + "\u2029abc", null);
        assertEquals(1, two[0]);
        assertEquals(0, two[two.length - 1]);
    }

    /** 片の描く順: 右から左の片は逆順で対の括弧を反転し、書式文字を除く。左から右の片は書式文字を除くだけ。 */
    @Test
    void visualRunReversesRtlPiecesAndDropsFormatCharacters() {
        assertEquals("(" + new StringBuilder(SHALOM).reverse() + ")", BidiText.visualRun("(" + SHALOM + ")", true));
        assertEquals("ab", BidiText.visualRun("a\u200Eb", false));
        assertEquals("ba", BidiText.visualRun("a\u202Bb", true));
        String plain = "abc";
        assertEquals(plain, BidiText.visualRun(plain, false));
    }

    /** 右から左の片を逆順にしても、結合の字（マーク）は基の字の後ろのまま（UAX #9 L3。成形がマークを前の基の字に付ける。BX-308 ③）。 */
    @Test
    void visualRunKeepsCombiningMarksAfterTheirBase() {
        assertEquals("ב́א́̂", BidiText.visualRun("א́̂ב́", true));
        assertEquals("א́", BidiText.visualRun("́א", true), "前に基の無いマークは 1 字として並べる");
    }
}
