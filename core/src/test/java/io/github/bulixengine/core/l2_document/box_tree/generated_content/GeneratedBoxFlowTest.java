package io.github.bulixengine.core.l2_document.box_tree.generated_content;

import io.github.bulixengine.core.l3_layout.FormattingEngines;
import io.github.bulixengine.core.l3_layout.FragmentPipeline;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StyleSource;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 生成した箱（疑似要素・マーカーとその中身）が置かれた流れの書字方向（BX-399B）: 内在サイズの記憶の鍵は、箱が流れの書字方向を持つことに頼る
 * （{@code MinMaxContext#forBox}）。持ち主が自分の {@code writing-mode} を宣言して値が変わらなくても、置かれた流れが変われば測り直す。
 */
class GeneratedBoxFlowTest {
    private static final String IMAGE = "url(\"data:image/svg+xml,%3Csvg xmlns=%22http://www.w3.org/2000/svg%22 width=%2230%22 height=%2210%22/%3E\")";

    @Test
    void generatedBoxesFollowTheFlowTheyArePlacedIn() {
        String[] samples = {
                ".s::before{content:'aa bb cc';display:inline-block;padding:0 20px}",
                ".s::after{content:'aa bb cc';display:inline-flex;padding:0 20px}",
                ".s::before{content:'aa bb cc';display:inline-table;padding:0 20px}",
                ".s::before{content:" + IMAGE + ";padding:0 20px}",
                ".s::before{content:'aa' " + IMAGE + " 'bb';display:inline-flex;border-left:7px solid}",
                ".s::before{content:'aa';display:inline-block;width:40px;height:10px}",
                ".s{display:inline list-item;list-style:inside '#abc '}.s::marker{font-size:20px}",
                ".s::before{content:'aa';display:list-item;list-style:inside '#abc '}",
                ".s::before{content:'aa';float:left;padding:0 20px}",
                ".s::before{content:'aa bb';position:absolute;padding:0 20px}",
                ".s{display:inline-block}.s::first-letter{font-size:30px;padding:0 20px}",
                ".s{display:inline-block}.s::first-letter{float:left;padding:0 20px}"};
        List<String> failed = new ArrayList<>();
        for (String css : samples) {
            for (String pinned : new String[]{"horizontal-tb", "vertical-rl", "vertical-lr"}) {
                for (String[] change : new String[][]{{"vertical-rl", "horizontal-tb"}, {"horizontal-tb", "vertical-rl"}, {"horizontal-tb", "vertical-lr"}}) {
                    follow(css, pinned, change[0], change[1], failed);
                }
            }
        }
        assertEquals("", String.join("\n", failed));
    }

    private static void follow(String css, String pinned, String from, String to, List<String> failed) {
        String html = "<html><head><style>body{margin:0;font:14px sans-serif}.s{writing-mode:" + pinned + "}" + css
                + "</style></head><body><div style='width:200px;height:200px'><div id=d style='writing-mode:" + from
                + "'>x <span class=s>in</span> y</div></div></body></html>";
        Document doc = DocumentLoader.parseDocument(html, null, 400, 300);
        InteractionState state = new InteractionState();
        ((HtmlDocument) doc.root).setInteractionState(state);
        FragmentPipeline p = new FragmentPipeline(new StyleSource(doc.sheet, state, null, 400, 300, FontResolver.FALLBACK), FormattingEngines.session(FontResolver.FALLBACK));
        state.changeLedger().freeze();
        p.frame(doc.root, state.changeLedger(), 400, 300);
        ((HtmlElement) ((HtmlDocument) doc.root.nodeDocument()).getElementById("d")).setAttribute("style", "writing-mode:" + to);
        state.changeLedger().freeze();
        LayoutFragment inc = p.frame(doc.root, state.changeLedger(), 400, 300);
        LayoutFragment fresh = new FragmentPipeline(new StyleSource(doc.sheet, state, null, 400, 300, FontResolver.FALLBACK),
                FormattingEngines.session(FontResolver.FALLBACK)).frame(doc.root, null, 400, 300);
        if (!SpikeView.dump(fresh).equals(SpikeView.dump(inc))) failed.add(css + " " + pinned + " " + from + " -> " + to);
    }
}
