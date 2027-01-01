package io.github.bulixengine.core.l2_document.box_tree.generated_content;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LinePiece;
import io.github.bulixengine.core.l3_layout.inline_layout.InlineTextTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-181: 引用符（{@code quotes}・{@code open-quote} / {@code close-quote}。CSS Generated Content 3 §2.1）。{@code <q>} の引用符は UA の規則
 * （HTML §15.3.4）で出る。UA のスタイルシートには置かず {@code StyleResolver} が補う（置くと全ての文書で疑似要素のカスケードを解くことになり、
 * 確保が数倍に増えた。{@code costGate} で検出）ので、規則の無い文書と、作者が同じ規則を書いた文書（文書順に数える道）の両方で確かめる。
 */
class QuotesTest {
    /** {@code id} の行の文字片を空白を除いて繋げた文字列（片の間の空白は片に入らない）。 */
    private static String text(SpikeView v, String id) {
        LayoutFragment f = InlineTextTest.frag(v.frame(), id);
        assertNotNull(f, id);
        StringBuilder sb = new StringBuilder();
        for (LineFragment l : f.lines) for (LinePiece p : l.pieces()) sb.append(p.string());
        return sb.toString().replace(" ", "");
    }

    private static SpikeView view(String css, String body) {
        return new SpikeView("<html><head><style>body{width:600px}" + css + "</style></head><body>" + body + "</body></html>", 800, 600);
    }

    private static final String DECLARED = "q::before{content:open-quote} q::after{content:close-quote}";

    @Test
    void nestedQElementsAlternateTheQuotePairs() {
        for (String css : new String[]{"", DECLARED}) {
            SpikeView v = view(css, "<p id=p><q>a <q>b <q>c</q></q> d</q><q>e</q></p>");
            assertEquals("“a‘b‘c’’d”“e”", text(v, "p"), css);
            assertEquals(!css.isEmpty(), v.doc.sheet.rules().usesCounters(), "UA の引用符だけの文書は全体を作り直さない");
        }
    }

    @Test
    void quotesPropertyChoosesThePairsAndNoneHidesThem() {
        assertEquals("<<a[b]c>>", text(view("p{quotes:'<<' '>>' '[' ']'}", "<p id=p><q>a <q>b</q> c</q></p>"), "p"));
        assertEquals("ab", text(view("p{quotes:none}", "<p id=p><q>a</q> <q>b</q></p>"), "p"));
        // 組が足りない深さは最後の組
        assertEquals("«a«b»c»", text(view("p{quotes:'«' '»'}", "<p id=p><q>a <q>b</q> c</q></p>"), "p"));
    }

    @Test
    void documentOrderDepthWhenTheDocumentUsesCounters() {
        // カウンタを使う文書は文書順の深さ: 前の兄弟の閉じない open-quote も数える
        String css = "body{counter-reset:x} .o::before{content:open-quote} .c::after{content:close-quote} .k::before{content:counter(x)}";
        assertEquals("“a‘b’”", text(view(css, "<p id=p><span class=o>a</span><span class=o>b</span><span class=c></span><span class=c></span>"
                + "<span class=k></span></p>"), "p").replace("0", ""));
    }

    @Test
    void depthCarriesAcrossElementsInDocumentOrder() {
        // BX-345 ⑪（WPT CSS2/generated-content/content-159）: span1::before が開いた引用符の中の span2 は 2 段目。以前は祖先の q の数で
        // 近似し（q でない span は 0 段）、span2 も 1 段目の " を出した
        String css = "div{quotes:'\"' '\"' \"'\" \"'\"} .s::before{content:open-quote} .s::after{content:close-quote} #s2::after{content:no-close-quote}";
        assertEquals("\"'\"", text(new SpikeView("<html><head><style>body{width:600px}" + css + "</style></head><body><div id=d>"
                + "<span id=s1 class=s><span id=s2 class=s></span></span></div></body></html>", 800, 600), "d"));
        // no-open-quote も深さを 1 段進めるので、続く close-quote は 1 段目の閉じ（content-157）
        String css2 = "div{quotes:'\"' '\"' \"'\" \"'\"} div::before{content:no-open-quote} div::after{content:close-quote}";
        assertEquals("\"", text(new SpikeView("<html><head><style>body{width:600px}" + css2 + "</style></head><body><div id=d></div></body></html>",
                800, 600), "d"));
    }

    @Test
    void markerQuotesUseTheMarkersQuotesAndDepth() {
        // css-lists/marker-quotes: ::marker の引用符はマーカー自身の quotes（以前は項目の quotes を読んだ）
        SpikeView v = new SpikeView("<html><head><style>ol{quotes:'[' ']'} ::marker{content:open-quote counter(list-item) close-quote ' '}"
                + " #b::marker{quotes:'«' '»'}</style></head><body><ol><li id=a>a<li id=b>b</ol></body></html>", 800, 600);
        v.frame();
        assertEquals("[1] ", markerText(v, "a"));
        assertEquals("«2» ", markerText(v, "b"));
    }

    /** 期待値は Chrome 159 の実測（引用符は q の親の言語で決まる。WPT css-content/quotes-030）。 */
    @Test
    void automaticQuotesFollowTheLanguageAroundTheElement() {
        for (String[] c : new String[][]{{"en", "“x‘y’”"}, {"de", "„x‚y‘“"}, {"fr", "«x«y»»"}, {"fr-CH", "«x‹y›»"}, {"ja-JP", "「x『y』」"}, {"SV", "”x’y’”"}, {"ru", "«x„y“»"}, {"xx", "“x‘y’”"}}) {
            assertEquals(c[1], text(view("", "<p id=p lang=" + c[0] + "><q>x<q>y</q></q></p>"), "p"), c[0]);
        }
        assertEquals("“a‘b『c』’”", text(view("", "<p id=p lang=en><q>a<q lang=ja>b<q lang=fr>c</q></q></q></p>"), "p"));
        assertEquals("«a", text(view("#s::before{content:open-quote}", "<p id=p lang=en><span id=s lang=fr>a</span></p>"), "p"), "q でない要素は自分の言語");
    }

    @Test
    void authorRulesReplaceTheUaQuotes() {
        String nested = "<p id=p><q>a<q>b</q></q><q>c</q></p>";
        SpikeView reset = view("q:before,q:after{content:'';content:none}", nested);
        assertEquals("abc", text(reset, "p"));
        assertFalse(reset.doc.sheet.rules().usesCounters(), "両側を消すリセットの規則は全体を作り直させない");
        assertEquals("“a‘b’”“c”", text(view(".x::before{content:'!'} q{color:red}", nested), "p"), "関わらない規則は引用符を変えない");
        assertEquals("“a‘b..‘c.", text(view("q::after{content:'.'}", nested), "p"), "閉じない引用符は、後ろの引用符を深くする");
    }

    /** 引用符だけの文書は要素ごとに作り直す: 囲む {@code q}・言語・{@code quotes} の変化が、中と後ろの引用符に届く。 */
    @Test
    void uaQuotesFollowChangesAroundThem() {
        SpikeView v = view("", "<div id=d lang=en><p id=p><span id=s><q id=a>a<q id=b>b</q></q></span></p><p id=z><q>z</q></p></div>");
        v.frame();
        for (String[] c : new String[][]{{"d", "lang", "ja", "「a『b』」", "「z」"}, {"s", "lang", "fr", "«a«b»»", "「z」"}, {"a", "lang", "de", "«a‚b‘»", "「z」"},
                {"a", "style", "quotes:'<' '>' '(' ')'", "<a(b)>", "「z」"}, {"d", "style", "quotes:none", "<a(b)>", "z"}}) {
            ((HtmlElement) v.byId(c[0])).setAttribute(c[1], c[2]);
            assertEquals(c[3], text(v, "p"), c[0] + " " + c[1] + "=" + c[2]);
            assertEquals(c[4], text(v, "z"));
            assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(v.frame()));
        }
        v = view("", "<p id=p><span id=s><q id=a>a</q></span></p>");
        v.frame();
        HtmlElement q = HtmlElement.create("q");
        v.byId("p").insertBefore(q, v.byId("s"));
        q.appendChild(v.byId("s"));
        assertEquals("“‘a’”", text(v, "p"), "囲む q へ移した要素の中の深さ");
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(v.frame()));
    }

    private static String markerText(SpikeView v, String id) {
        io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode m = markerOf(v.boxRoot(), v.byId(id));
        assertNotNull(m, id);
        return m.children.get(0).text;
    }

    private static io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode markerOf(io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode b,
                                                                       io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode n) {
        if (b.node == n && b.pseudo == io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode.Pseudo.NONE) return b.marker();
        for (int i = 0; i < b.children.size(); i++) {
            var r = markerOf(b.children.get(i), n);
            if (r != null) return r;
        }
        return null;
    }

    @Test
    void insertedQuoteMatchesAFreshBuild() {
        SpikeView v = view("", "<p id=p><q id=outer>a</q></p>");
        v.frame();
        HtmlElement inner = HtmlElement.create("q");
        inner.updateTextContent("b");
        v.byId("outer").appendChild(inner);
        assertEquals("“a‘b’”", text(v, "p"));
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(v.frame()));
    }
}
