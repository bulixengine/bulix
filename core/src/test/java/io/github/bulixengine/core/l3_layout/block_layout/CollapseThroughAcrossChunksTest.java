package io.github.bulixengine.core.l3_layout.block_layout;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChildren;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 素通しの箱（高さ 0 で上下の余白が隣り合う空の箱）がチャンク（{@link BoxChildren#CHUNK} 個ずつの子の塊）の頭にあるとき、その上端は前のチャンクの
 * 終わりの余白と相殺した位置に来る（CSS 2 §8.3.1: 下に枠線があるとしたときの位置）。以前はチャンクの上端（前の兄弟の border-box の下端）に
 * チャンクの中の位置を足すだけで、前の兄弟の下の余白を飛ばして上がった。末尾に足した要素の文字を消すと（足した子は新しいチャンクになる）
 * 最初から作った木と食い違い、33 個目の子が空の文書は最初から作っても違った（BX-312B のファズ {@code targeted} の種 36 で見つかった）。
 */
class CollapseThroughAcrossChunksTest {

    /** {@code dump} の行から {@code tag#id} の箱の上端と高さを読む。 */
    private static float[] box(List<String> dump, String key) {
        for (String line : dump) {
            String t = line.trim();
            if (!t.startsWith(key + " ")) continue;
            String[] f = t.split(" ");
            return new float[]{Float.parseFloat(f[1].split(",")[1]), Float.parseFloat(f[2].split("x")[1])};
        }
        throw new AssertionError(key + " が無い: " + dump);
    }

    @Test
    void emptyBlockAtTheHeadOfAChunkCollapsesWithThePreviousChunksMargin() {
        StringBuilder sb = new StringBuilder("<style>body{margin:0} .r{height:10px}</style><div id=p>");
        for (int i = 1; i < BoxChildren.CHUNK; i++) sb.append("<div class=r id=r").append(i).append("></div>");
        sb.append("<div class=r id=last style='margin-bottom:20px'></div><div id=e style='margin-top:5px'></div><div id=n>n</div></div>");
        SpikeView v = new SpikeView(sb.toString(), 400, 300);
        List<String> dump = SpikeView.dump(v.frame());
        float[] last = box(dump, "div#last"), e = box(dump, "div#e"), n = box(dump, "div#n");
        assertEquals(last[0] + last[1] + 20, n[0], 0.01, "次の流れの箱は相殺した余白の下");
        assertEquals(n[0], e[0], 0.01, "素通しの箱の上端も相殺した余白の下（前のチャンクの余白を飛ばさない）");
    }

    @Test
    void removingTheTextOfAnAppendedBlockMatchesAFreshBuild() {
        for (String doc : new String[]{"<p>x</p>", "<div style='margin-bottom:20px'>x</div>", "<ul><li>x</li></ul>"}) {
            SpikeView v = new SpikeView(doc, 400, 300);
            v.frame();
            HtmlNode body = bodyOf(v.doc.root);
            HtmlElement z = HtmlElement.create("div");
            z.setAttribute("id", "z");
            z.updateTextContent("n");
            body.appendChild(z);
            assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(v.frame()), doc + ": 足した後");
            z.removeChild(z.children().getFirst());
            assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(v.frame()), doc + ": 文字を消した後（空の箱が前の余白と相殺する）");
        }
    }

    private static HtmlNode bodyOf(HtmlNode root) {
        for (HtmlNode c : root.children()) {
            if ("body".equals(c.tag)) return c;
            HtmlNode found = c.children().isEmpty() ? null : bodyOf(c);
            if (found != null) return found;
        }
        return null;
    }
}
