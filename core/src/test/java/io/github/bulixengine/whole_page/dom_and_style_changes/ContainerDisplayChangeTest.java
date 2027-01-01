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
 * 寸法の封じ込めが効かない表示型（{@code display: inline} など）に変わった問い合わせコンテナ（CSS Conditional 5 §5.1: 寸法の問いは不明〔偽〕。BX-370 の
 * 無作為の試験が見つけた）: 前に測った寸法が残り、{@code @container} が真のままだった。
 */
class ContainerDisplayChangeTest {
    @Test
    void sizeQueriesStopWhenTheContainerCannotBeSizeContained() {
        String base = "#c{container-type:inline-size} @container (min-width:100px){p{color:red;width:50cqw} #c::before{content:'x';color:red}} ";
        String[] css = {"#c.k{display:inline}", "#c.k{display:contents}", "#c.k{display:none}", "#c{display:inline} #c.k{position:absolute;width:200px}",
                "#c{display:inline} #c.k{display:inline-block;width:200px}", "#c.k{display:table}", "#c.k{display:inline;container-name:n}"};
        for (String c : css) {
            try (MutationScenario.NoDraw none = new MutationScenario.NoDraw(); StandaloneHost v = new StandaloneHost("<!DOCTYPE html><html><head><style>" + base + c
                    + "</style></head><body><div id=c><p>x</p></div></body></html>", 400, 300, FontResolver.FALLBACK)) {
                v.clock(new Clock.Manual());
                v.frame(1000, none, true);
                HtmlNode box = ((HtmlDocument) v.root()).getElementById("c");
                String[] classes = {"k", "", "k"};
                for (int i = 0; i < classes.length; i++) {
                    box.setAttribute("class", classes[i]);
                    v.frame(1016 + i * 16, none, true);
                    assertNull(FrameOracle.firstDifference(v), c + " の " + i + " 回目");
                }
            }
        }
    }
}
