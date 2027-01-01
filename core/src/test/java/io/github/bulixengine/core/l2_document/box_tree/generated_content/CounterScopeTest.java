package io.github.bulixengine.core.l2_document.box_tree.generated_content;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * カウンタの実体と範囲（CSS Lists 3 §4。BX-345 ⑧）: 同じ宣言に同じ名前が並ぶときの扱い、自分か前の兄弟が作った実体の置き換え、
 * {@code display: contents} の要素、int の範囲、作者が増減する {@code list-item}。期待値は WPT（CSS2/lists の counter-increment-0xx・
 * css-lists の counter-set-001・counters-005・counter-*-display-contents・counter-reset-increment-overflow-underflow・
 * li-list-item-counter-001）と Blink・Gecko の表示に合わせる。
 */
class CounterScopeTest {

    private static SpikeView view(String css, String body) {
        return new SpikeView("<html><head><style>body{margin:0}" + css + "</style></head><body>" + body + "</body></html>", 600, 400);
    }

    private static BoxNode find(BoxNode b, HtmlNode n) {
        if (b.node == n && b.pseudo == BoxNode.Pseudo.NONE) return b;
        for (int i = 0; i < b.children.size(); i++) {
            BoxNode r = find(b.children.get(i), n);
            if (r != null) return r;
        }
        return null;
    }

    /** {@code id} の要素の {@code ::before} の文字。 */
    private static String before(SpikeView v, String id) {
        BoxNode b = find(v.boxRoot(), v.byId(id));
        assertNotNull(b, id);
        BoxNode p = b.pseudoChild(BoxNode.Pseudo.BEFORE);
        assertNotNull(p, id + "::before");
        return p.children.get(0).text;
    }

    /** {@code id} の要素のマーカーの文字。 */
    private static String marker(SpikeView v, String id) {
        BoxNode b = find(v.boxRoot(), v.byId(id));
        assertNotNull(b, id);
        BoxNode m = b.marker();
        assertNotNull(m, id + "::marker");
        return m.children.get(0).text.trim();
    }

    @Test
    void repeatedNamesAddUpInIncrementAndTheLastOneWinsInResetAndSet() {
        SpikeView v = view("body{counter-reset:one 7 two -2} #one::before{counter-increment:one -6;content:counter(one)}"
                        + " #two::before{counter-increment:dummy two 7 two two -4 silly 7;content:counter(two)}"
                        + " #twice{counter-increment:c c} #twice::before{content:counter(c)}"
                        + " #reset{counter-reset:r 8 r 7} #reset::before{content:counter(r)}"
                        + " #set{counter-set:s 8 s 7; counter-increment: s 2} #set::before{content:counter(s)}",
                "<span id=one></span><span id=two></span><span id=twice></span><span id=reset></span><span id=set></span>");
        v.frame();
        assertEquals("1", before(v, "one"));
        assertEquals("2", before(v, "two"), "-2 + 7 + 1 - 4");
        assertEquals("2", before(v, "twice"), "同じ名前を 2 度書けば 2 度増やす");
        assertEquals("7", before(v, "reset"), "counter-reset は最後の 1 つ");
        assertEquals("7", before(v, "set"), "counter-set は最後の 1 つ（増やしてから設定する）");
    }

    @Test
    void resetReplacesACounterOfAPreviousSiblingInsteadOfNestingInIt() {
        // css-lists/counter-set-001 の並び: 兄弟の span が作った n を、後の兄弟 x の counter-reset が置き換える（入れ子にしない）。
        // 親が作った n の中の counter-reset は入れ子にする
        SpikeView v = view("span::before{content:counters(n, '.')}",
                "<span id=a style='counter-set:n 7'></span>"
                        + "<x style='counter-reset:n 9'><span id=b style='counter-set:n 2'></span></x>"
                        + "<span id=c style='counter-increment:n'></span>"
                        + "<x style='counter-reset:n 9'><span id=d style='counter-set:n 2'></span>"
                        + "<x style='counter-reset:n 1'><span id=e style='counter-set:n 5'></span></x></x>"
                        + "<span id=f style='counter-increment:n'></span>");
        v.frame();
        assertEquals("7", before(v, "a"));
        assertEquals("2", before(v, "b"), "前の兄弟の n を置き換える");
        assertEquals("3", before(v, "c"), "置き換えた n は後ろの兄弟に見える");
        assertEquals("2", before(v, "d"));
        assertEquals("2.5", before(v, "e"), "親が作った n の中では入れ子にする");
        assertEquals("3", before(v, "f"));
    }

    @Test
    void theRootPseudoElementsCounterIsReplacedByTheBodysReset() {
        // CSS2/generated-content/counters-root-000: html::before は body の前の兄弟
        SpikeView v = view("html{counter-reset:c 0 c 4 c 0;counter-increment:c 1 c 3} html::before{content:' ';counter-reset:c 9999;counter-increment:c 9999}"
                + " body{counter-reset:c 3;counter-increment:c 5} span.c::before{content:counters(c, '.')}", "<span id=s class=c></span>");
        v.frame();
        assertEquals("4.8", before(v, "s"));
    }

    @Test
    void aBeforeCounterScopesOverItsOwnersChildrenOnly() {
        // css-lists/counters-005: .ib::before が作った c は .ib の子（::before の後ろの兄弟）にだけ見え、.r の counter-reset は置き換える
        SpikeView v = view(".i{counter-increment:c 1} .ib::before{counter-increment:c 1;content:'B'} .r{counter-reset:c 0} .u::before{content:counters(c, '.')}",
                "<div><span class=ib><span id=u1 class=u></span><span class=r><span id=u2 class=u></span></span></span>"
                        + "<span class=i><span id=u3 class=u></span><span class=r><span id=u4 class=u></span></span></span></div>");
        v.frame();
        assertEquals("1", before(v, "u1"));
        assertEquals("0", before(v, "u2"));
        assertEquals("1", before(v, "u3"));
        assertEquals("1.0", before(v, "u4"));
    }

    @Test
    void displayContentsNeitherCountsNorClosesTheScope() {
        SpikeView v = view(".counted{counter-increment:section} .counted::before{content:counter(section)}"
                        + " .inc{counter-increment:x} .reset-6{counter-reset:x 6} .reset-666{counter-reset:x 666} .set-666{counter-set:x 666}"
                        + " .contents{display:contents} .result::before{content:counter(x)}",
                "<div class=contents><div id=one class=counted>One</div></div>"
                        + "<div class=contents><div id=two class=counted>Two</div></div>"
                        + "<div class=contents><div id=three class=counted>Three</div></div>"
                        + "<div><span class=reset-6></span><span class='contents reset-666 inc'></span><span class='contents set-666'></span>"
                        + "<span id=r class='inc result'></span></div>");
        v.frame();
        assertEquals(List.of("1", "2", "3"), List.of(before(v, "one"), before(v, "two"), before(v, "three")),
                "contents の子は親の子の並びの兄弟として数える");
        assertEquals("7", before(v, "r"), "contents の要素の counter-* は当てない");
    }

    @Test
    void valuesStayInsideIntAndIncrementsThatWouldLeaveItAreSkipped() {
        SpikeView v = view(".o{counter-reset:o 2000000000} .o h3::before{counter-increment:o 50000000;content:counter(o)}"
                        + " .u{counter-reset:u -2000000000} .u h3::before{counter-increment:u -50000000;content:counter(u)}"
                        + " #big{counter-reset:b 99999999999} #big::before{content:counter(b)}",
                "<div class=o><h3 id=o1></h3><h3 id=o2></h3><h3 id=o3></h3></div>"
                        + "<div class=u><h3 id=u1></h3><h3 id=u2></h3><h3 id=u3></h3></div><span id=big></span>");
        v.frame();
        assertEquals(List.of("2050000000", "2100000000", "2100000000"), List.of(before(v, "o1"), before(v, "o2"), before(v, "o3")));
        assertEquals(List.of("-2050000000", "-2100000000", "-2100000000"), List.of(before(v, "u1"), before(v, "u2"), before(v, "u3")));
        assertEquals("2147483647", before(v, "big"), "範囲の外の整数は端に収める");
    }

    @Test
    void authorDeclaredListItemCountersNumberTheMarkers() {
        // css-lists/li-list-item-counter-001・li-value-reversed-021（作者の規則で書いた形）
        SpikeView v = view(".z li{counter-increment:list-item 0} .dec{counter-increment:list-item -1} .zero{counter-increment:list-item 1 list-item -1}"
                        + " .three{counter-increment:list-item -3}",
                "<ol class=z><li id=a>a<li id=b value=4>b<li id=c>c</ol>"
                        + "<ol><li id=d class=dec>a<li id=e value=4 class=dec>b<li id=f class=dec>c</ol>"
                        + "<ol><li id=g class=zero>a<li id=h class=zero>b</ol>"
                        + "<ol reversed start=5><li id=i class=three>Three<li id=j>Two<li id=k>One</ol>");
        v.frame();
        assertEquals(List.of("0.", "4.", "4."), List.of(marker(v, "a"), marker(v, "b"), marker(v, "c")));
        assertEquals(List.of("-1.", "4.", "3."), List.of(marker(v, "d"), marker(v, "e"), marker(v, "f")));
        assertEquals(List.of("0.", "0."), List.of(marker(v, "g"), marker(v, "h")));
        assertEquals(List.of("3.", "2.", "1."), List.of(marker(v, "i"), marker(v, "j"), marker(v, "k")),
                "reversed の既定の増分 -1 を作者の -3 が置き換える");
    }

    /** {@code contain: style} の中の増減・設定は外へ出ない（CSS Containment 2 §3.4。BX-345 ㉑）。引用符の深さも同じ。 */
    @Test
    void styleContainmentKeepsCountersAndQuotesInside() {
        SpikeView v = view(".i{counter-increment:n} .s::before{content:counter(n)} .o::before{content:open-quote}",
                "<body style='counter-reset:n'><span class=i></span><div id=box style='contain:style'><span class='i s' id=a></span><span class=o id=o1></span></div>"
                        + "<span class='i s' id=b></span><span class=o id=o2></span></body>");
        v.frame();
        assertEquals(List.of("1", "2"), List.of(before(v, "a"), before(v, "b")), "中の最初の増分は新しい実体を作り、外は中の増分を見ない");
        assertEquals(List.of("“", "“"), List.of(before(v, "o1"), before(v, "o2")));
        ((HtmlElement) v.byId("box")).setAttribute("style", "");
        v.frame();
        assertEquals(List.of("2", "3"), List.of(before(v, "a"), before(v, "b")));
        assertEquals(List.of("“", "‘"), List.of(before(v, "o1"), before(v, "o2")));
    }

    @Test
    void incrementalFramesMatchAFromScratchBuild() {
        SpikeView v = view("span::before{content:counters(n, '.')} .c{display:contents}",
                "<span id=a style='counter-set:n 7'></span><div id=box class=c><span style='counter-increment:n n'></span></div>"
                        + "<x style='counter-reset:n 9'><span id=b style='counter-set:n 2'></span></x><span id=z style='counter-increment:n'></span>");
        v.frame();
        assertEquals("3", before(v, "z"));
        HtmlElement inserted = HtmlElement.create("x");
        inserted.setAttribute("style", "counter-reset:n 1");
        v.byId("z").parent().insertBefore(inserted, v.byId("z"));
        List<String> inc = SpikeView.dump(v.frame());
        assertFalse(v.compiler.stats().full(), "番号は組み終えてから数え直す");
        assertEquals("2", before(v, "z"), "挿入した x の counter-reset が前の兄弟の n を置き換える");
        ((HtmlElement) v.byId("box")).setAttribute("class", "");
        inc = SpikeView.dump(v.frame());
        assertEquals("2", before(v, "z"));
        assertEquals(SpikeView.dump(v.scratch()), inc);
    }
}
