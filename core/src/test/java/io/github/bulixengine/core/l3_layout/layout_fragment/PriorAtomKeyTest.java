package io.github.bulixengine.core.l3_layout.layout_fragment;

import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * 行の組み直しで前回の原子を引く鍵（{@code InlineLineBuilder#priorAtom}。BX-330 ⑤・§1.5 ⑩）。同じ要素の {@code ::before}・{@code ::after} の
 * 原子は持ち主の節が同じなので、節だけを鍵にすると互いの前回の断片を引き、変わっていない側まで組み直す。
 */
class PriorAtomKeyTest {

    private static final String HTML = "<html><head><style>"
            + "body{margin:0;font:16px monospace}"
            + "p::before{content:'B';display:inline-block;width:30px;padding:2px}"
            + "p::after{content:'A';display:inline-block;width:50px;padding:3px}"
            + "</style></head><body><p id=p>text <span id=s>one</span> tail</p></body></html>";

    @Test
    void pseudoAtomsKeepTheirOwnPriorWhenTheLineIsRebuilt() {
        SpikeView v = new SpikeView(HTML, 600, 400);
        LayoutCache cache = v.layout.session().cache();
        cache.trackPerBox(true);
        v.frame();
        ((HtmlText) v.byId("s").children().get(0)).setData("a longer text that changes the line");
        v.frame();
        List<BoxNode> atoms = new ArrayList<>();
        collect(v.boxRoot, atoms);
        assertEquals(2, atoms.size(), "::before と ::after の原子");
        for (BoxNode b : atoms) {
            assertEquals(0, cache.perBox(b)[0], b.pseudo + " の原子は変わっていないのに組み直した");
        }
        assertFalse(cache.stats().layoutComputes == 0, "段落は組み直す");
    }

    private static void collect(BoxNode b, List<BoxNode> out) {
        if (b.kind == BoxKind.INLINE_BLOCK && (b.pseudo == BoxNode.Pseudo.BEFORE || b.pseudo == BoxNode.Pseudo.AFTER)) out.add(b);
        for (int i = 0, n = b.flow.size(); i < n; i++) collect(b.flow.get(i), out);
    }
}
