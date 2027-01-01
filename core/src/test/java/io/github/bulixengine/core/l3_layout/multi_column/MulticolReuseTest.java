package io.github.bulixengine.core.l3_layout.multi_column;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

/**
 * BX-309 ①: 段組の容器を組み直すとき、前回の断片（列に置いた流れ。塊の元を持たない 1 つの塊）から変わっていない子を引いて使い回す。以前は
 * 子のチャンクごとに前回の流れの先頭から先読みの幅だけ探したので、最初のチャンクより後ろの子が全て外れ、段組の中身を毎回組み直していた
 * （入れ子の段組を外側の列の高さで組み直す二分探索で、その費用が手数倍になって表に出た）。
 */
class MulticolReuseTest {
    private static String doc(String inner) {
        StringBuilder sb = new StringBuilder("<style>body{margin:0;font:16px/20px monospace} p{margin:0}</style><div id=m style='columns:3;width:600px'>");
        if (inner != null) sb.append(inner);
        for (int i = 0; i < 200; i++) sb.append("<p id=p").append(i).append(">line ").append(i).append("</p>");
        if (inner != null) sb.append("</div>");
        return sb.append("</div>").toString();
    }

    private static void assertReusesUntouchedParagraphs(String inner) {
        SpikeView v = new SpikeView(doc(inner), 700, 500);
        v.frame();
        ((HtmlElement) v.byId("p190")).setAttribute("style", "height:30px");
        LayoutFragment inc = v.frame();
        int computes = v.cacheStats().layoutComputes();
        // 組み直すのは祖先の鎖（文書の根・html・body・段組の容器〔入れ子なら外側の釣り合わせの手数ぶん〕）と変えた段落・列で切った段落だけ
        assertTrue(computes < 60, "変えていない段落まで組み直した: " + v.cacheStats());
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc));
    }

    @Test
    void editingOneParagraphReusesTheOthers() {
        assertReusesUntouchedParagraphs(null);
    }

    @Test
    void editingOneParagraphInANestedMulticolReusesTheOthers() {
        assertReusesUntouchedParagraphs("<div style='columns:2;column-gap:8px'>");
    }
}
