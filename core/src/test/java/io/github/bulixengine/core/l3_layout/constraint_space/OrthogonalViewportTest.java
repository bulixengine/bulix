package io.github.bulixengine.core.l3_layout.constraint_space;

import io.github.bulixengine.core.l3_layout.FormattingEngines;
import io.github.bulixengine.core.l3_layout.FragmentPipeline;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StyleSource;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 直交する書字方向の根（横書きの中の縦書きなど）は、親のブロックの寸法が不定なら、行の長さを初期包含ブロックから取る（CSS Writing Modes 4
 * §7.3。疑似要素と表のセルは書字方向の根にしないので、ここには無い）。親の制約にも箱のスタイルにもビューの大きさは現れないので、大きさだけが変わったフレームで前回の断片が残らないかを見る（BX-399B）。
 */
class OrthogonalViewportTest {
    private static final String LONG = "aa bb cc dd ee ff gg hh ii jj kk ll mm nn oo pp qq rr ss tt uu vv ww xx yy zz ";
    private static final String V = "<div class=v>" + LONG + LONG + "</div>";

    private static final String[] SAMPLES = {
            "block|<div class=t>" + V + "</div>",
            "deep|<div class=t><div><div><div>" + V + "</div></div></div></div>",
            "flex|<div class=t style='display:flex'><div>a</div>" + V + "</div>",
            "flex column|<div class=t style='display:flex;flex-direction:column'><div>a</div>" + V + "</div>",
            "grid|<div class=t style='display:grid;grid-template-columns:auto auto'><div>a</div>" + V + "</div>",
            "table cell|<div class=t><table><tr><td>a</td><td>" + V + "</td></tr></table></div>",
            "vertical table|<div class=t><table class=v><tr><td>" + LONG + LONG + "</td><td>b</td></tr></table></div>",
            "shrink to fit|<div class=t><div style='float:left'>" + V + "</div></div>",
            "inline-block|<div class=t>x <span style='display:inline-block'>" + V + "</span> y</div>",
            "abspos|<div class=t style='position:relative'><div style='position:absolute'>" + V + "</div></div>",
            "multicol|<div class=t style='columns:2'>" + V + "</div>",
            "subgrid|<div class=t style='display:grid;grid-template-rows:auto auto;grid-template-columns:auto auto'><div class=v style='display:grid;"
                    + "grid-row:span 2;grid-column:span 2;grid-template-columns:subgrid;grid-template-rows:subgrid'><div>" + LONG + LONG
                    + "</div><div>b</div></div></div>"};

    @Test
    void theLineLengthOfAnOrthogonalRootFollowsTheViewport() {
        List<String> failed = new ArrayList<>();
        for (String sample : SAMPLES) sample(sample, failed);
        assertEquals("", String.join("\n", failed));
    }

    private static void sample(String sample, List<String> failed) {
        int bar = sample.indexOf('|');
        String name = sample.substring(0, bar), body = sample.substring(bar + 1);
        String css = "body{margin:0;font:14px sans-serif}.t{width:300px}.v{writing-mode:vertical-rl}";
        follow(failed, name + " (高さ)", css, body, new int[][]{{400, 900}, {400, 300}, {400, 700}, {400, 200}});
        // 縦書きの文書の中の横書き: 行の長さはビューの幅
        String turned = body.replace("class=v", "class=h");
        String vcss = "html{writing-mode:vertical-rl}body{margin:0;font:14px sans-serif}.t{height:300px}.h{writing-mode:horizontal-tb}";
        follow(failed, name + " (幅)", vcss, turned, new int[][]{{900, 400}, {300, 400}, {700, 400}, {200, 400}});
    }

    private static void follow(List<String> failed, String name, String css, String body, int[][] sizes) {
        int w = sizes[0][0], h = sizes[0][1];
        Document doc = DocumentLoader.parseDocument("<html><head><style>" + css + "</style></head><body>" + body + "</body></html>", null, w, h);
        InteractionState state = new InteractionState();
        ((HtmlDocument) doc.root).setInteractionState(state);
        FragmentPipeline p = new FragmentPipeline(new StyleSource(doc.sheet, state, null, w, h, FontResolver.FALLBACK), FormattingEngines.session(FontResolver.FALLBACK));
        state.changeLedger().freeze();
        List<String> first = SpikeView.dump(p.frame(doc.root, state.changeLedger(), w, h));
        List<String> last = first;
        for (int i = 1; i < sizes.length; i++) {
            w = sizes[i][0];
            h = sizes[i][1];
            doc.sheet.updateMediaEnvironment(doc.sheet.mediaEnvironment().withSize(w, h));
            p.restyleWith(new StyleSource(doc.sheet, state, null, w, h, FontResolver.FALLBACK));
            state.changeLedger().freeze();
            LayoutFragment inc = p.frame(doc.root, state.changeLedger(), w, h);
            if (p.compiler().stats().full()) failed.add(name + ": 全体を作り直した");
            LayoutFragment fresh = new FragmentPipeline(new StyleSource(doc.sheet, state, null, w, h, FontResolver.FALLBACK),
                    FormattingEngines.session(FontResolver.FALLBACK)).frame(doc.root, null, w, h);
            last = SpikeView.dump(fresh);
            if (!last.equals(SpikeView.dump(inc))) failed.add(name + " " + w + "x" + h + ": 最初から組んだ断片と違う");
        }
        if (inner(first).equals(inner(last))) failed.add(name + ": 見本がビューの大きさを映さない");
    }

    /** 文書の根・{@code html}・{@code body} の行（ビューの大きさをいつも映す）を除いた断片。 */
    private static List<String> inner(List<String> dump) {
        return dump.subList(3, dump.size());
    }
}
