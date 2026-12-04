package com.nishiyu.enderframelib.api.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** {@link UiRules}: スタイルシートを規則ごとに分け、規則の差を名指しする（{@link UiDiff.Layer#RULES}）。 */
class UiRulesTest {

    private static List<String> diff(String a, String b) {
        return UiRules.diff(UiRules.parse(a), UiRules.parse(b));
    }

    /** 規則の鍵はセレクタか at 規則の頭。入れ子（@media・CSS Nesting）は外側をつなぐ。空白と注釈は比べない。同じ鍵の 2 つ目には (2)。 */
    @Test
    void rulesAreKeyedBySelectorAndNesting() {
        Map<String, List<String>> r = UiRules.parse("""
                /* 注釈 */ #a{color:red;  margin : 0 auto}
                @media (min-width: 600px) { #a { color: blue } }
                .card { padding: 4px; &:hover { color: green } }
                @keyframes k { from { opacity: 0 } 50%, 75% { opacity: .5 } to { opacity: 1 } }
                @import url("x.css");
                #a { color: red }
                """);
        assertEquals(List.of("#a", "@media (min-width: 600px) › #a", ".card", ".card › &:hover", "@keyframes k", "@import url(\"x.css\")", "#a (2)"),
                List.copyOf(r.keySet()));
        assertEquals(List.of("color: red", "margin: 0 auto"), r.get("#a"));
        assertEquals(List.of("from { opacity: 0 }", "50%,75% { opacity: .5 }", "to { opacity: 1 }"), r.get("@keyframes k"));
        assertEquals(List.of(), diff("#a{color:red}/* x */", "#a { color : red }"), "書き方だけの違いは差にしない");
    }

    /** 宣言はプロパティで対にし、キーフレームは位置で対にする。位置を動かした変更は 前 → 後 で 1 行になる。 */
    @Test
    void changesArePairedByPropertyOrKeyframe() {
        assertEquals(List.of("#a { color: red → blue; − margin: 0; + padding: 1px }"), diff("#a{color:red;margin:0}", "#a{color:blue;padding:1px}"));
        assertEquals(List.of("@keyframes reflex { 15% { transform: scale(.5) } → 40% { transform: scale(.5) } }"),
                diff("@keyframes reflex{0%{transform:scale(1)}15%{transform:scale(.5)}100%{transform:scale(1)}}",
                        "@keyframes reflex{0%{transform:scale(1)}40%{transform:scale(.5)}100%{transform:scale(1)}}"));
        assertEquals(List.of("@keyframes k { 50% { opacity: .5 } → 50% { opacity: .2 } }"),
                diff("@keyframes k{50%{opacity:.5}}", "@keyframes k{50%{opacity:.2}}"));
    }

    /** 片方にだけある規則は − / + で、中身ごと出す。 */
    @Test
    void addedAndRemovedRulesAreListedWithTheirContents() {
        assertEquals(List.of("− .old { color: red }", "+ .new { color: red }"), diff(".old{color:red}", ".new{color:red}"));
        assertTrue(diff("#a{}", "#a{}").isEmpty());
    }

    /** 写しを持たない側（前の形式の基準のファイル）とは比べない。 */
    @Test
    void aMissingSideIsNotCompared() {
        assertTrue(UiRules.diff(null, UiRules.parse("#a{color:red}")).isEmpty());
    }
}
