package io.github.bulixengine.core.l3_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StyleSource;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * 親の継承する値だけが変わった節で、写しと導出値を作り直さない段（BX-278。計画書 §3.5a）。
 *
 * <ul>
 *   <li>{@code Style#reinherit} は親の変わった群だけを作り直す（色だけなら書体の群は前回の参照、描画だけの群が変われば導出値
 *       {@code StyleFacts} を共有）。文字の節のスタイルも同じ。</li>
 *   <li>文字の節の中身（空白の処理・{@code text-transform}）は、節の文字列が台帳に載らず 2 つの値が前回と同じなら前回のまま。</li>
 *   <li>状態の擬似クラスの規則が掛かるか（{@code DomValues#interactive}）は、規則を引き直した要素だけ照合し直す（UA の {@code :focus-visible}
 *       は全ての要素に掛かるので、今のシートでは値が変わらない。比べるのは写しの残りの値）。</li>
 *   <li>属性の写し（{@code PopoverLink}・{@code ReplacedInput}）は、継承し直しただけで部分木が台帳に載っていない要素は前回のまま。</li>
 * </ul>
 *
 * <p>正しさは、同じフレームに継承する色の変化と写しの入力の変化（文字・選択肢の文字・class・属性・空白の扱い・大文字化）を重ね、最新の箱の木が
 * 同じ DOM から最初から作った木と、写しと導出値まで同じであることで見る。</p>
 */
class ReinheritSnapshotTest {
    private static final String HTML = "<html><head><style>body{margin:4px} li{font-size:90%} ul{border-bottom:1px solid currentcolor}"
            + " .hov:hover{color:red} [popover]::backdrop{background:#0004}</style></head><body><div id=\"top\" style=\"color:#111\"><ul>"
            + "<li id=\"a\">alpha <b id=\"b\">beta</b></li>"
            + "<li id=\"c\"><span id=\"s\">  spaced   text  </span></li>"
            + "<li id=\"d\"><select id=\"sel\"><option id=\"o1\">one</option><option>two</option></select></li>"
            + "<li id=\"e\"><div id=\"p\">popover candidate</div></li>"
            + "<li id=\"f\" style=\"color:#224\">own color</li>"
            + "</ul></div></body></html>";

    private static int color;

    /** 継承する色を変える（毎回違う値）。 */
    private static void recolor(SpikeView v) {
        color += 0x111;
        ((HtmlElement) v.byId("top")).setAttribute("style", String.format("color:#%06x", color & 0xFFFFFF));
    }

    private static void step(SpikeView v, String what, Consumer<SpikeView> change) {
        change.accept(v);
        recolor(v);
        v.frame();
        FragmentPipeline fresh = new FragmentPipeline(new StyleSource(v.doc.sheet, v.state, null, v.vw, v.vh, FontResolver.FALLBACK),
                FormattingEngines.session(FontResolver.FALLBACK));
        fresh.frame(v.doc.root, null, v.vw, v.vh);
        same(v.boxRoot(), fresh.boxRoot(), what + ": root");
    }

    private static void same(BoxNode p, BoxNode z, String path) {
        assertSame(z.node, p.node, path);
        assertEquals(z.kind, p.kind, path);
        assertEquals(z.text, p.text, path + ": 文字の中身");
        assertEquals(z.style, p.style, path + ": 算出スタイル");
        assertEquals(z.values, p.values, path + ": 描画が読む DOM の値");
        assertEquals(z.popover(), p.popover(), path + ": ポップオーバーの写し");
        assertEquals(z.replaced(), p.replaced(), path + ": 置換要素の入力");
        assertEquals(z.backdrop(), p.backdrop(), path + ": ::backdrop");
        assertEquals(z.flow.size(), p.flow.size(), path);
        for (int i = 0; i < p.flow.size(); i++) same(p.flow.get(i), z.flow.get(i), path + "/" + i);
    }

    @Test
    void snapshotsOfReinheritedNodesMatchAFreshTree() {
        SpikeView v = new SpikeView(HTML, 480, 320);
        v.frame();
        step(v, "色だけ", x -> { });
        step(v, "文字", x -> ((HtmlText) x.byId("b").children().get(0)).setData("gamma delta"));
        step(v, "選択肢の文字", x -> ((HtmlText) x.byId("o1").children().get(0)).setData("a much longer option"));
        step(v, "class", x -> ((HtmlElement) x.byId("b")).setAttribute("class", "hov"));
        step(v, "popover", x -> ((HtmlElement) x.byId("p")).setAttribute("popover", ""));
        step(v, "popover の id", x -> ((HtmlElement) x.byId("p")).setAttribute("id", "p2"));
        step(v, "空白の扱い", x -> ((HtmlElement) x.byId("c")).setAttribute("style", "white-space:pre"));
        step(v, "大文字化", x -> ((HtmlElement) x.byId("a")).setAttribute("style", "text-transform:uppercase"));
        step(v, "class を外す", x -> ((HtmlElement) x.byId("b")).removeAttribute("class"));
    }

    @Test
    void aColorOnlyChangeRebuildsOnlyThePaintGroupAndSharesTheDerivedFacts() {
        SpikeView v = new SpikeView(HTML, 480, 320);
        v.frame();
        BoxNode li0 = find(v.boxRoot(), v.byId("a")), text0 = li0.flow.get(0);
        recolor(v);
        v.frame();
        BoxNode li1 = find(v.boxRoot(), v.byId("a")), text1 = li1.flow.get(0);
        assertNotSame(li0.style, li1.style, "色が変わった");
        assertSame(li0.style.inherited, li1.style.inherited, "書体の群（font-size を宣言した要素）は作り直さない");
        assertSame(li0.style.facts, li1.style.facts, "導出値は共有する");
        assertNotSame(text0.style, text1.style);
        assertSame(text0.style.facts, text1.style.facts, "文字の節の導出値も共有する");
        assertSame(text0.text, text1.text, "文字の中身は前回のまま");
        // 書体が変われば作り直す
        ((HtmlElement) v.byId("top")).setAttribute("style", "color:#123;font-size:20px");
        v.frame();
        BoxNode li2 = find(v.boxRoot(), v.byId("a"));
        assertNotSame(li1.style.inherited, li2.style.inherited, "親の書体が変われば書体の群を作り直す");
        assertEquals(18f, li2.style.inherited.fontSize, 1e-3f, "90% of 20px");
    }

    private static BoxNode find(BoxNode b, HtmlNode n) {
        if (b.node == n && b.pseudo == BoxNode.Pseudo.NONE) return b;
        for (int i = 0; i < b.flow.size(); i++) {
            BoxNode r = find(b.flow.get(i), n);
            if (r != null) return r;
        }
        return null;
    }
}
