package io.github.bulixengine.core.l2_document.box_tree.box_node;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * BX-345: {@code ::first-letter} に入る文字の長さ（CSS Pseudo 4 §3.2.1）。期待値は仕様の規則から決めた（WPT の
 * {@code first-letter-punctuation-*}・{@code first-letter-trailing-punctuation} の参照と同じ切れ目）。
 */
class FirstLetterLengthTest {

    private static void expect(String text, String letter) {
        assertEquals(letter.length(), FirstLetterBoxes.letterLength(text), () -> "「" + text + "」の最初の文字は「" + letter + "」");
    }

    @Test
    void aPlainLetterIsOneCharacter() {
        expect("Test", "T");
        expect("\n   Test", "\n   T"); // 先頭の畳まれる空白は文字の箱に入る（行の始めで消える）
        expect("7 days", "7");
    }

    @Test
    void precedingAndFollowingPunctuationIsIncluded() {
        expect(")T)est", ")T)");
        expect("(T)est", "(T)");
        expect("\u201cT\u201dest", "\u201cT\u201d");
        expect("_T_est", "_T_"); // Pc
        expect("\u2013Test", "\u2013T"); // 先頭の Pd は入る
        expect("\u00ab\u00a0T\u00a0\u00bbest", "\u00ab\u00a0T"); // 先頭の句読点の後の空白は入る。後ろの語の区切り（NBSP）は入らない
        expect("\ud800\udd00T\ud800\udd00est", "\ud800\udd00T\ud800\udd00"); // 補助面の Po（エーゲ数字の語の区切り）
    }

    @Test
    void trailingOpeningPunctuationAndDashesBelongToTheNextWord() {
        expect("T(rail", "T");
        expect("T\u2013rail", "T");
    }

    @Test
    void trailingSpacesAreIncludedOnlyBeforePunctuation() {
        expect("T\u2003.est", "T\u2003."); // 全角でない文字の間の空白（em space）の後の句読点
        expect("T.\u2003est", "T.");
        expect("T .est", "T"); // 語の区切りの空白（U+0020）は挟めない
    }

    @Test
    void combiningMarksStayWithTheirBase() {
        expect("\u104e\u0300T\u0300\u104e\u0300est", "\u104e\u0300T\u0300\u104e\u0300");
        expect("e\u0301te", "e\u0301");
    }

    @Test
    void aLetterUnitIsAGraphemeClusterOrAConjunct() {
        expect("\ud83c\uddec\ud83c\udde7 UK flag", "\ud83c\uddec\ud83c\udde7"); // 地域指示子の 2 字で 1 つの国旗
        expect("\u0938\u094d\u0925\u0932\u094b\u0902", "\u0938\u094d\u0925"); // スタ（子音 + virama + 子音）
        expect("\u0915\u094d\u0937\u0923", "\u0915\u094d\u0937");
    }

    @Test
    void textWithoutALetter() {
        expect("   ", "");
        expect("", "");
        expect("\"", "\""); // 句読点だけの文字はその句読点が最初の文字（別の箱の文字へは続けない）
        expect("  \u201c ", "  \u201c ");
    }
}
