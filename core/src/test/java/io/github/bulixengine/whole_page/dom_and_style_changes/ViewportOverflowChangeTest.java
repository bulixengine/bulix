package io.github.bulixengine.whole_page.dom_and_style_changes;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * ルート要素の変化と、ビューポートへの {@code overflow} の伝播（CSS Overflow 3 §3.3。BX-370 の無作為の試験が見つけた）: ルート要素の文字色だけが変わると
 * body が継承し直しで伝播の印を失い、{@code body{overflow:hidden}} の文書がスクロールできた。ルート要素の {@code overflow} が変わって body が伝えるかが
 * 替わっても、整形の記憶が前の箱（整形の文脈を作るか）のままだった。
 */
class ViewportOverflowChangeTest {
    @Test
    void classChangesOnTheRootMatchAFreshBuild() {
        String[] css = {"html.k{color:green} body{overflow:hidden}", "html.k{font-size:20px} body{overflow:hidden}", "html.k{overflow:hidden} body{overflow:scroll}",
                "html.k{overflow:hidden} body{overflow:hidden;color:red}", "html.k{overflow:hidden;color:green} body{overflow:clip}", "html.k{contain:layout} body{overflow:hidden}"};
        for (String c : css) {
            try (MutationScenario.NoDraw none = new MutationScenario.NoDraw(); StandaloneHost v = new StandaloneHost("<!DOCTYPE html><html><head><style>" + c
                    + "</style></head><body><p>x</p></body></html>", 400, 300, FontResolver.FALLBACK)) {
                v.clock(new Clock.Manual());
                v.frame(1000, none, true);
                HtmlNode html = ((HtmlDocument) v.root()).querySelector("html");
                String[] classes = {"k", "", "k"};
                for (int i = 0; i < classes.length; i++) {
                    html.setAttribute("class", classes[i]);
                    v.frame(1016 + i * 16, none, true);
                    assertNull(FrameOracle.firstDifference(v), c + " の " + i + " 回目");
                }
            }
        }
    }
}
