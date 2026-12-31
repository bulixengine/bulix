package io.github.bulixengine.core.l3_layout;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StyleSource;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.svg.SvgSnapshot;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * {@code <svg>} の写しの鍵は、中の木が使う文書の値だけを持つ（BX-399B）: 使わない値の変化では同じ写しを使い回し（描き直さない）、使う値の変化では
 * 署名が変わる。
 */
class SvgSnapshotReuseTest {
    @Test
    void onlyTheValuesTheTreeUsesAreInTheKey() {
        for (String used : new String[]{"font-size:30px", "line-height:50px", "--w:9px", ""}) {
            SvgSnapshot[] s = snapshots("<rect width=10 height=10 fill=red />", used);
            assertSame(s[0], s[1], used);
        }
        for (String[] c : new String[][]{{"2em", "font-size:30px"}, {"1lh", "line-height:50px"}, {"var(--w)", "--w:9px"}}) {
            SvgSnapshot[] s = snapshots("<rect style='width:" + c[0] + "' height=10 fill=red />", c[1]);
            assertNotEquals(s[0].signature(), s[1].signature(), c[0]);
            s = snapshots("<rect style='width:" + c[0] + "' height=10 fill=red />", "opacity:0.5");
            assertSame(s[0], s[1], c[0] + " と関わりの無い変化");
        }
    }

    /** 最初の写しと、{@code <svg>} の親の {@code style} を替えた後の写し。 */
    private static SvgSnapshot[] snapshots(String content, String change) {
        Document doc = DocumentLoader.parseDocument("<html><body><div id=d><svg width=50 height=50>" + content + "</svg></div></body></html>", null, 400, 300);
        InteractionState state = new InteractionState();
        ((HtmlDocument) doc.root).setInteractionState(state);
        FragmentPipeline p = new FragmentPipeline(new StyleSource(doc.sheet, state, null, 400, 300, FontResolver.FALLBACK), FormattingEngines.session(FontResolver.FALLBACK));
        state.changeLedger().freeze();
        p.frame(doc.root, state.changeLedger(), 400, 300);
        SvgSnapshot before = svg(p.boxRoot());
        ((HtmlElement) ((HtmlDocument) doc.root.nodeDocument()).getElementById("d")).setAttribute("style", change);
        state.changeLedger().freeze();
        p.frame(doc.root, state.changeLedger(), 400, 300);
        return new SvgSnapshot[]{before, assertSvg(svg(p.boxRoot()))};
    }

    private static SvgSnapshot assertSvg(SvgSnapshot s) {
        assertNotNull(s);
        return s;
    }

    private static SvgSnapshot svg(BoxNode b) {
        if (b.values != null && b.values.svg() != null) return b.values.svg();
        for (int i = 0; i < b.children.size(); i++) {
            SvgSnapshot s = svg(b.children.get(i));
            if (s != null) return s;
        }
        return null;
    }
}
