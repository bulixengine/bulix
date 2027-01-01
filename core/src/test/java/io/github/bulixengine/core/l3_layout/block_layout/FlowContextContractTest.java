package io.github.bulixengine.core.l3_layout.block_layout;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-326 ③: 箱の木が箱に渡す文脈（書字方向の根・インラインの中の float）を、増分と全組みで同じに決める番人。どれも増分と全組みの
 * 差分のファズ（書字方向・display・位置・float・% の高さ・比を変える 80,000 フレーム）で見つけ、縮めた文書。
 */
class FlowContextContractTest {
    private static String doc(String body) {
        return "<html><body style='margin:0'><div style='height:300px'>" + body + "</div></body></html>";
    }

    /** {@code body} を組み、{@code changes}（id と style の組）を 1 つずつ当てて組み直し、毎回の増分が全組みと同じか。 */
    private static SpikeView assertIncrementalMatchesScratch(String body, String... changes) {
        SpikeView v = new SpikeView(doc(body), 600, 400);
        v.frame();
        for (int k = 0; k + 1 < changes.length; k += 2) {
            ((HtmlElement) v.byId(changes[k])).setAttribute("style", changes[k + 1]);
            List<String> inc = SpikeView.dump(v.frame());
            assertEquals(SpikeView.dump(v.scratch()), inc, "after " + changes[k] + " -> " + changes[k + 1]);
        }
        return v;
    }

    private static List<String> lines(SpikeView v, String id) {
        return SpikeView.dump(v.frame()).stream().filter(l -> l.contains("div#" + id + " ")).map(String::strip).toList();
    }

    @Test
    void positionedHorizontalBoxUnderAVerticalAncestorIsAWritingRoot() {
        // 横書きの親の中の横書きの位置指定の箱でも、包含ブロックが縦書きなら書字方向の根（親の流れと包含ブロックの軸が違う）。
        // 以前は直前の親だけを見て根にせず、縦書きの包含ブロックの軸で横書きの箱を組んでいた（全組みでも誤り）
        String body = "<div id=n0 style='writing-mode:vertical-lr;position:absolute;width:200px;height:300px'>"
                + "<div id=n1 style='writing-mode:horizontal-tb'><div id=n2 style='position:absolute'>ab cd</div>t</div></div>";
        SpikeView v = new SpikeView(doc(body), 600, 400);
        List<String> n2 = lines(v, "n2");
        assertEquals(2, n2.size(), "根は外（親の軸）と内（自分の軸）の 2 枚の断片: " + n2);
        assertEquals("18.406x56.891", n2.get(0).split(" ")[2], "外は縦書きの軸");
        assertEquals("56.891x18.406", n2.get(1).split(" ")[2], "内は自分の横書きの軸");
        // 祖先の書字方向を変えても、増分は全組みと同じ根の判定になる
        assertIncrementalMatchesScratch(body.replace("vertical-lr", "horizontal-tb"),
                "n0", "writing-mode:vertical-lr;position:absolute;width:200px;height:300px",
                "n0", "writing-mode:vertical-rl;position:absolute;width:200px;height:300px",
                "n0", "position:absolute;width:200px;height:300px");
    }

    @Test
    void floatInsideAnInlineIsPlacedAsAFloat() {
        SpikeView v = new SpikeView(doc("<span>a<div id=f style='float:left;width:50px'><div id=b>block</div></div>b</span>"), 600, 400);
        LayoutFragment root = v.frame();
        float[] f = SpikeView.find(root, "f");
        float[] b = SpikeView.find(root, "b");
        assertNotNull(f);
        assertNotNull(b);
        assertEquals(50, f[2], 0.02f, "float の幅");
        assertEquals(f[0], b[0], 0.02f, "中のブロックは float の中にある（以前は float を置かずに外の流れへ持ち出していた）");
        assertEquals(50, b[2], 0.02f);
        assertEquals(List.of(), SpikeView.dump(root).stream().filter(l -> l.contains("{div#f")).toList(),
                "float はインラインの箱として行に並ばない");
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(root));
    }

    @Test
    void floatInsideDisplayContentsIsPlacedAsAFloat() {
        float[] f = SpikeView.find(new SpikeView(doc("x<div style='display:contents'><div id=f style='float:right;width:40px;height:10px'></div></div>"),
                600, 400).frame(), "f");
        assertNotNull(f);
        assertEquals(560, f[0], 0.02f, "右へ寄る");
        assertEquals(40, f[2], 0.02f);
    }

    @Test
    void floatInsideAnInlineKeepsItsOwnWritingModeAcrossFrames() {
        // 以前は float の中の表を外の横書きの流れでも組み、その内在サイズの記憶が縦書きの float の中の問い合わせに当たっていた
        assertIncrementalMatchesScratch("<div id=n0 style='display:inline'><div id=n1 style='writing-mode:vertical-lr;float:left'>"
                + "<div id=n2 style='writing-mode:vertical-rl;display:table-cell'><div id=n3 style='aspect-ratio:2/1'></div></div></div></div>",
                "n0", "display:block", "n0", "display:inline");
        assertIncrementalMatchesScratch("<div id=n0 style='display:inline;'><div id=n1 style='writing-mode:vertical-lr;float:left;'><div id=n2>"
                        + "<div id=n3 style='aspect-ratio:2/1;'></div><div id=n4></div></div></div><div id=n5></div></div>",
                "n2", "writing-mode:vertical-rl;display:table-cell;", "n0", "");
    }
}
