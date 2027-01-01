package io.github.bulixengine.core.l2_document.box_tree.generated_content;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.BoxTreeCompiler;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StyleSource;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l3_layout.FormattingEngines;
import io.github.bulixengine.core.l3_layout.FragmentPipeline;
import io.github.bulixengine.core.l3_layout.layout_fragment.BoxTreeCompilerTest;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CSS のカウンタを使う文書の、1 要素の変化（BX-412）。以前は台帳に 1 件でもあれば全ての節を解き直した（要素 16,000 の頁で、リンクの
 * {@code :hover} が替わるたびに 0.3 秒）。番号を動かさない変化は変わった要素だけを、番号を動かす変化は変わった要素を解き直してから、組み終えた
 * 箱の木の上で番号だけを数え直す。どの手も、同じ DOM を最初から組んだ結果と、全ての断片・生成内容の文字が一致する。
 */
class CounterRecountTest {
    private static final int ROWS = 2_000;
    /** 番号を読む一覧（{@code ::before}）と、読まない中身。 */
    private static final String LIST = "ul { counter-reset: n } li { counter-increment: n } li::before { content: counter(n) '. ' }"
            + " li:hover { background: #eef } b:hover { color: red } .open { display: none } li:hover .open { display: block }";

    @Test
    void hoveringAnElementThatReadsNoNumberRestylesOnlyThatElement() {
        SpikeView v = list("<b id=b%1$d>row</b> %1$d");
        step(v, "b へ乗る", () -> v.state.setHoveredNode(v.byId("b1500")), 12);
        step(v, "別の b へ移る", () -> v.state.setHoveredNode(v.byId("b7")), 12);
        step(v, "離れる", () -> v.state.setHoveredNode(null), 12);
        step(v, "中の要素の style", () -> element(v, "b900").setAttribute("style", "font-weight:normal"), 12);
        step(v, "id だけ", () -> element(v, "b900").setAttribute("title", "t"), 12);
    }

    @Test
    void anElementThatReadsANumberKeepsItsNumberWhenItIsRestyled() {
        SpikeView v = list("row %1$d");
        BoxNode before = box(v, "r1500").pseudoChild(BoxNode.Pseudo.BEFORE);
        step(v, "li へ乗る", () -> v.state.setHoveredNode(v.byId("r1500")), 12);
        assertEquals("1501. ", before(v, "r1500"));
        assertSame(before, box(v, "r1500").pseudoChild(BoxNode.Pseudo.BEFORE), "同じ番号・同じスタイルの疑似要素は前回の箱のまま");
        step(v, "li の class", () -> element(v, "r3").setAttribute("class", "k"), 12);
        assertEquals("4. ", before(v, "r3"));
    }

    @Test
    void insertingAndRemovingAnItemRenumbersTheRestWithoutRestylingIt() {
        SpikeView v = list("row %1$d");
        HtmlNode ul = v.byId("list");
        BoxNode kept = box(v, "r1");
        HtmlElement added = HtmlElement.create("li");
        added.setAttribute("id", "added");
        added.updateTextContent("added");
        step(v, "途中へ足す", () -> ul.insertBefore(added, v.byId("r2")), 12);
        assertEquals("3. ", before(v, "added"));
        assertEquals("4. ", before(v, "r2"));
        assertEquals("2001. ", before(v, "r1999"));
        assertSame(kept, box(v, "r1"), "前の項目の箱は前回の参照");
        step(v, "除く", () -> ul.removeChild(added), 12);
        assertEquals("3. ", before(v, "r2"));
        step(v, "項目の番号の増やし方", () -> element(v, "r10").setAttribute("style", "counter-increment:n 100"), 12);
        assertEquals("110. ", before(v, "r10"));
        assertEquals("111. ", before(v, "r11"));
        step(v, "箱を消す", () -> element(v, "r10").setAttribute("style", "display:none"), 12);
        assertEquals("11. ", before(v, "r11"), "箱を作らない要素は数えない");
        step(v, "文字の書き換え", () -> element(v, "r20").updateTextContent("x"), 12);
    }

    @Test
    void openingAMenuInsideAnItemCountsTheItemsThatAppear() {
        SpikeView v = list("row <span class=open><i style='counter-increment:n 5'>m</i></span>%1$d");
        step(v, "メニューを開く", () -> v.state.setHoveredNode(v.byId("r4")), 24);
        assertEquals("5. ", before(v, "r4"));
        assertEquals("11. ", before(v, "r5"), "出てきた箱の counter-increment は後ろの番号に効く");
        step(v, "閉じる", () -> v.state.setHoveredNode(null), 24);
        assertEquals("6. ", before(v, "r5"));
    }

    /** 作者のカウンタのある文書では、{@code ol} の番号・{@code value}・{@code start}・{@code reversed} も同じ数え方をする。 */
    @Test
    void listMarkersFollowTheirAttributes() {
        SpikeView v = view("body{counter-reset:x} h2::before{counter-increment:x;content:counter(x)} .d{list-style:disc} .r{list-style:upper-roman}",
                "<h2 id=h>t</h2><ol id=o><li id=a>a<li id=b>b<ol id=in><li id=c>c</ol><li id=d>d</ol><h2 id=h2>u</h2>");
        assertEquals(List.of("1. ", "2. ", "1. ", "3. "), List.of(marker(v, "a"), marker(v, "b"), marker(v, "c"), marker(v, "d")));
        step(v, "value", () -> element(v, "b").setAttribute("value", "7"), 8);
        assertEquals(List.of("7. ", "8. "), List.of(marker(v, "b"), marker(v, "d")));
        step(v, "start", () -> element(v, "o").setAttribute("start", "5"), 8);
        assertEquals("5. ", marker(v, "a"));
        step(v, "value を除く", () -> element(v, "b").removeAttribute("value"), 8);
        step(v, "start を除いて reversed", () -> {
            element(v, "o").removeAttribute("start");
            element(v, "o").setAttribute("reversed", "");
        }, 8);
        assertEquals(List.of("3. ", "2. ", "1. ", "1. "), List.of(marker(v, "a"), marker(v, "b"), marker(v, "d"), marker(v, "c")));
        step(v, "記号を disc へ", () -> element(v, "b").setAttribute("class", "d"), 8);
        step(v, "記号を番号へ戻す", () -> element(v, "b").setAttribute("class", "r"), 8);
        assertEquals("II. ", marker(v, "b"));
        step(v, "項目でなくす", () -> element(v, "a").setAttribute("style", "display:block"), 8);
        step(v, "見出しの数え始め", () -> element(v, "h").setAttribute("style", "counter-reset:x 9"), 8);
    }

    @Test
    void quotesFollowTheDepthThatChangesBeforeThem() {
        SpikeView v = view("div{quotes:'<' '>' '(' ')'} .o::before{content:open-quote} .c::after{content:close-quote} .k:hover{color:red} .n::before{content:no-open-quote}",
                "<div><p id=p class='o c'>p <b id=b class='o c k'>b</b></p><p id=q class='o c'>q</p><q id=u>u<q id=w>w</q></q></div>");
        step(v, "中の要素へ乗る", () -> v.state.setHoveredNode(v.byId("b")), 8);
        step(v, "閉じない引用符にする", () -> element(v, "b").setAttribute("class", "o k"), 8);
        assertEquals("(", before(v, "q"), "前の閉じない引用符の分だけ深い");
        step(v, "引用符を開かない", () -> element(v, "b").setAttribute("class", "k"), 8);
        assertEquals("<", before(v, "q"));
        step(v, "深さだけを進める", () -> element(v, "b").setAttribute("class", "n"), 8);
        assertEquals("(", before(v, "q"));
    }

    /** 箱を作らない疑似要素は数えない（CSS Lists 3 §4.5）。数え直しは箱の木だけを読む。 */
    @Test
    void aPseudoElementWithoutABoxDoesNotCount() {
        SpikeView v = view("body{counter-reset:x} p::after{content:counter(x)} #a::before{content:'a';display:none;counter-increment:x 5}", "<p id=a>a</p><p id=b>b</p>");
        assertEquals("0", text(box(v, "b").pseudoChild(BoxNode.Pseudo.AFTER)));
    }

    /** でたらめな変更の列。1 手ごとに、最初から組んだ結果と比べる。 */
    @Test
    void randomEditsMatchAFreshBuild() {
        String css = "body{counter-reset:s} h3{counter-increment:s;counter-reset:t} h3::before{content:counter(s) ' '} p{counter-increment:t}"
                + " p::before{content:counters(t,'-') '/' counter(s,upper-roman)} .q::before{content:open-quote} .q::after{content:close-quote}"
                + " .i{display:list-item} .w{contain:style} .c{display:contents} .h{display:none} .g{list-style-type:georgian} .m::marker{content:counter(s) '>'}"
                + " .l::before{content:'x';display:list-item;counter-increment:t 2} .z{counter-set:t 4} .f::first-letter{color:red} .v::before{content:no-close-quote}"
                + " *:hover{background:#eee} .nest>*{counter-reset:t 3}"
                + " .tb{display:table;counter-increment:s} .tr{display:table-row} .td{display:table-cell} .td::before{content:counter(s)} .tb::after{content:counter(t)}";
        String[] classes = {"", "q", "i", "w", "c", "h", "g", "m", "l", "z", "f", "v", "nest", "q i", "w nest", "i m", "c nest", "f q",
                "tb", "tr", "td", "tb q", "td i"};
        String[] styles = {"", "counter-increment:s 2", "counter-reset:t 7 s", "display:none", "color:red", "counter-set:s 3", "quotes:'[' ']'", "display:list-item"};
        for (int seed = 0; seed < 60; seed++) {
            Random r = new Random(seed);
            SpikeView v = view(css, "<div id=d0><h3 id=e1>a</h3><p id=e2>b<b id=e3>c</b></p><ol id=e4><li id=e5>d</li><li id=e6>e<ul id=e7><li id=e8>f</li></ul></li></ol></div>"
                    + "<div id=d9><h3 id=e10>g</h3><p id=e11><q id=e12>h<q id=e13>i</q></q></p><ol id=e14 start=3><li id=e15>j</li></ol><p id=e16>k</p></div>");
            StringBuilder log = new StringBuilder("seed " + seed);
            for (int step = 0; step < 40; step++) {
                List<HtmlElement> all = new ArrayList<>();
                elements(v.byId("d0").parent(), all);
                HtmlElement t = all.get(r.nextInt(all.size()));
                int op = r.nextInt(8);
                String what = op + " #" + t.getAttribute("id");
                switch (op) {
                    case 0, 1 -> t.setAttribute("class", classes[r.nextInt(classes.length)]);
                    case 2 -> t.setAttribute("style", styles[r.nextInt(styles.length)]);
                    case 3 -> v.state.setHoveredNode(t);
                    case 4 -> {
                        HtmlElement add = HtmlElement.create(new String[]{"li", "p", "q", "h3", "ol", "span"}[r.nextInt(6)]);
                        add.setAttribute("id", "n" + step);
                        add.setAttribute("class", classes[r.nextInt(classes.length)]);
                        add.updateTextContent("n" + step);
                        t.insertBefore(add, t.children().isEmpty() ? null : t.children().get(r.nextInt(t.children().size())));
                    }
                    case 5 -> {
                        if (all.size() > 8 && t.getAttribute("id").startsWith("n")) t.parent().removeChild(t);
                    }
                    case 6 -> {
                        String name = new String[]{"value", "start", "reversed"}[r.nextInt(3)];
                        if (r.nextBoolean()) t.setAttribute(name, "" + r.nextInt(9));
                        else t.removeAttribute(name);
                    }
                    default -> {
                        HtmlElement to = all.get(r.nextInt(all.size()));
                        if (!t.contains(to)) to.appendChild(t); // 移す
                    }
                }
                log.append(" | ").append(what).append(" class=").append(t.getAttribute("class")).append(" style=").append(t.getAttribute("style"));
                LayoutFragment inc = v.frame();
                same(generated(fresh(v)), generated(v.boxRoot()), log.toString());
                same(SpikeView.dump(v.scratch()), SpikeView.dump(inc), log.toString());
            }
        }
    }

    // ---- 補助 ----

    private static SpikeView view(String css, String body) {
        SpikeView v = new SpikeView("<html><head><style>body{margin:0}" + css + "</style></head><body>" + body + "</body></html>", 800, 600);
        v.state.bindStyleSheet(v.doc.sheet); // 変化の及ぶ範囲を規則から引く（ビューと同じ）
        v.frame();
        return v;
    }

    /** {@code ROWS} 行の一覧（行 {@code i} の id は {@code r<i>}、中身は {@code item} に {@code i} を入れたもの）。 */
    private static SpikeView list(String item) {
        StringBuilder sb = new StringBuilder("<ul id=list>");
        for (int i = 0; i < ROWS; i++) sb.append("<li id=r").append(i).append('>').append(item.formatted(i)).append("</li>");
        return view(LIST, sb.append("</ul>").toString());
    }

    /** 1 手を加えてフレームを進め、全体を作り直さず、解き直した節が {@code most} 以下で、最初から組んだ結果と一致することを確かめる。 */
    private static void step(SpikeView v, String what, Runnable change, int most) {
        change.run();
        LayoutFragment inc = v.frame();
        BoxTreeCompiler.Stats st = v.compiler.stats();
        assertFalse(st.full(), what + ": 全体を作り直さない " + st);
        assertTrue(st.restyled() <= most, what + ": 変わった要素だけを解き直す " + st);
        same(generated(fresh(v)), generated(v.boxRoot()), what);
        same(SpikeView.dump(v.scratch()), SpikeView.dump(inc), what);
    }

    /** 行の列が同じか（違えば最初の行だけを出す）。 */
    private static void same(List<String> fresh, List<String> now, String what) {
        for (int i = 0; i < Math.min(fresh.size(), now.size()); i++) assertEquals(fresh.get(i), now.get(i), i + " 行目: " + what);
        assertEquals(fresh.size(), now.size(), what);
    }

    /** 同じ DOM と状態から、前回の木を使わずに組んだ箱の木。 */
    private static BoxNode fresh(SpikeView v) {
        FragmentPipeline p = new FragmentPipeline(new StyleSource(v.doc.sheet, v.state, null, v.vw, v.vh, FontResolver.FALLBACK), FormattingEngines.session(FontResolver.FALLBACK));
        p.frame(v.doc.root, null, v.vw, v.vh);
        return p.boxRoot();
    }

    /** 生成内容の文字を文書順に並べたもの（外側のマーカーは断片の並びに現れないので、箱から読む）。 */
    private static List<String> generated(BoxNode root) {
        List<String> out = new ArrayList<>();
        generated(root, out);
        return out;
    }

    private static void generated(BoxNode b, List<String> out) {
        String id = b.node.getAttribute("id");
        add(id, "marker", b.marker(), out);
        add(id, "before", b.pseudoChild(BoxNode.Pseudo.BEFORE), out);
        for (int i = 0; i < b.children.size(); i++) if (b.children.get(i).node.getAttribute("id") != null || b.children.get(i).children.size() > 0) generated(b.children.get(i), out);
        add(id, "after", b.pseudoChild(BoxNode.Pseudo.AFTER), out);
    }

    private static void add(String id, String name, BoxNode p, List<String> out) {
        if (p == null) return;
        out.add(id + "::" + name + " " + text(p));
        add(id, name + "::marker", p.marker(), out);
    }

    private static String text(BoxNode p) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < p.children.size(); i++) sb.append(p.children.get(i).text);
        return sb.toString();
    }

    private static void elements(HtmlNode n, List<HtmlElement> out) {
        for (HtmlNode c : n.children()) {
            if (c instanceof HtmlElement e && e.getAttribute("id") != null) out.add(e);
            elements(c, out);
        }
    }

    private static HtmlElement element(SpikeView v, String id) { return (HtmlElement) v.byId(id); }

    private static BoxNode box(SpikeView v, String id) { return BoxTreeCompilerTest.find(v.boxRoot(), v.byId(id)); }

    private static String before(SpikeView v, String id) { return text(box(v, id).pseudoChild(BoxNode.Pseudo.BEFORE)); }

    private static String marker(SpikeView v, String id) { return text(box(v, id).marker()); }
}
