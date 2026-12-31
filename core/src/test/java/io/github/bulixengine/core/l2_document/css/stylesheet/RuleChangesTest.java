package io.github.bulixengine.core.l2_document.css.stylesheet;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 掛かる規則の前後の比べと、当たる要素（BX-370。既定のシートを混ぜない）。 */
class RuleChangesTest {
    private static final HtmlNode DOC = HtmlParser.parse("<div id=a class=b><p id=c class=c></p><p id=d></p></div><p id=e class='c z'></p>");

    private static RuleChanges between(String before, String now) {
        StyleSheet a = CssParser.parse(before, 800), b = CssParser.parse(now, 800);
        return RuleChanges.between(a, active(a), b, active(b));
    }

    private static BitSet active(StyleSheet s) {
        BitSet out = new BitSet();
        for (int i = 0; i < s.rules().size(); i++) if (s.rules().get(i).mediaActive) out.set(i);
        return out;
    }

    /** 当たる要素の id。 */
    private static List<String> ids(String before, String now) {
        List<String> out = new ArrayList<>();
        between(before, now).elements(DOC, n -> { if (n.getId() != null) out.add(n.getId()); });
        return out;
    }

    @Test
    void reparsedRulesAreTheSame() {
        String css = "#a{color:red;margin:0} @layer x{.b>.c:not(.z){top:1px}} @container (min-width:1px){p{left:0}} @keyframes k{from{top:0}to{top:1px}}"
                + " @scope (.b){p{color:red}} p:nth-child(2n+1 of .c){top:0} [data-x=\"1\" i]:has(> p){top:0}";
        assertSame(RuleChanges.NONE, between(css, "/* x */ " + css.replace("{", " { ")));
    }

    @Test
    void onlyTheElementsOfTheChangedRulesAreListed() {
        assertEquals(List.of("c"), ids("p{top:0} .c{left:0}", "p{top:0} .c{left:0} .b .c{left:1px}"));
        assertEquals(List.of("d"), ids("p{top:0} #d{left:0}", "p{top:0}"));
        assertEquals(List.of("a"), ids("#a{top:0;margin:1px}", "#a{margin:1px;top:0}"), "宣言の順");
        assertEquals(List.of("a"), ids(".z{top:0} .b{top:0} .c{top:1px}", ".z{top:0} .c{top:1px} .b{top:0}"), "順の替わった規則だけ");
        assertEquals(List.of("a"), ids("@layer x{#a{top:0}}", "@layer y{#a{top:0}}"), "層");
        assertEquals(List.of(), ids("p{top:0}", "p{top:0} @starting-style{p{top:1px}} .none{top:0}"));
        assertEquals(List.of("c", "e"), ids("p:nth-child(9) ~ .c{top:0}", ""), "消えた位置の規則は主語の名前だけで当てる");
        assertEquals(List.of(), ids("", "p:nth-child(9) ~ .c{top:0}"));
    }

    /** 状態の規則は、主語のほかに、状態の付いた祖先・兄弟（当たり判定の印が替わる）も挙げる。 */
    @Test
    void stateRulesListTheElementsWhoseStateTheyRead() {
        assertEquals(List.of("a", "c"), ids("", ".b:hover .c{top:0}"));
        assertEquals(List.of("a", "c"), ids(".b:hover > .c{top:0}", ""));
        assertEquals(List.of("e"), ids("", "#e:hover{top:0}"));
    }

    @Test
    void atRulesThatReachEveryElementAreWhole() {
        assertTrue(between("", "@property --x{syntax:'<length>';inherits:true;initial-value:1px}").whole());
        assertTrue(between("", "@counter-style q{system:cyclic;symbols:'a'}").whole());
        assertTrue(between("", "p{counter-increment:n}").whole(), "番号の数え方が替わる");
        assertTrue(!between("p{counter-increment:n}", "p{counter-increment:n} #a{top:0}").whole());
        RuleChanges frames = between("@keyframes a{to{top:0}} @keyframes b{to{top:0}}", "@keyframes b{to{top:1px}} @keyframes c{to{top:0}}");
        assertEquals(Set.of("a", "b", "c"), frames.keyframes());
        assertTrue(!frames.whole());
    }
}
