package io.github.bulixengine.core.l2_document.css.style_derivation;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.test_support.TestDocuments;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * BX-166: テキストの節の算出スタイル（{@link ComputedStyle#derivedTextChild}）が、
 * 要素と同じ経路（カスケード＋算出）と同じ結果になり、{@code inherited} 群が親と参照共有されること。
 */
class TextNodeStyleEquivalenceTest {
    private static final int W = 800, H = 600;
    /** WPT のスモークの組（BX-324。今の版の WPT の段の全ての仕様から選んだもの）。 */
    private static final Path WPT = Path.of("core/src/test/resources/wpt/smoke");
    private static final Path UI = TestDocuments.DIR;

    @Test
    void textNodeStyleFromParentMatchesFullCascade() throws IOException {
        List<Path> docs = new ArrayList<>();
        for (String line : Files.readAllLines(WPT.resolve("smoke.tsv"))) {
            if (line.isBlank() || line.startsWith("#")) continue;
            docs.add(WPT.resolve("tree").resolve(line.split("\t")[1].replaceAll("[?#].*$", "")));
        }
        try (Stream<Path> s = Files.list(UI)) {
            s.filter(p -> p.toString().endsWith(".html")).forEach(docs::add);
        }
        docs.add(null);

        int compared = 0;
        List<String> mismatches = new ArrayList<>();
        for (Path p : docs) {
            String html = p == null
                    ? "<html style='font-size:20px;--a:2vw;color:red'> x <body style='font-size:1.5em;--b:var(--a);line-height:150%'>"
                    + " <div style='writing-mode:vertical-rl;font-size:2rem'> a <span style='font-size:calc(1em + 3px)'> b </span> </div>"
                    + " <p style='--c:3em;letter-spacing:var(--c)'> c <b> d </b> </p></body></html>"
                    : Files.readString(p, StandardCharsets.UTF_8);
            if (p != null && !Files.isRegularFile(p)) continue;
            Document doc = DocumentLoader.parseDocument(html, "", W, H);
            io.github.bulixengine.core.l2_document.dom.InteractionState state = new io.github.bulixengine.core.l2_document.dom.InteractionState();
            TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, W, H, Map.of(), new ScrollState(), FontResolver.FALLBACK, state).scene());
            List<TestBoxes.Box> textBoxes = new ArrayList<>();
            collect(root, textBoxes);
            for (int i = 0; i < textBoxes.size(); i++) {
                TestBoxes.Box b = textBoxes.get(i);
                boolean generated = b.paintParent() != null && b.paintParent().node != null && b.paintParent().node.isPseudoNode();
                ComputedStyle domParent = !generated && b.node != null && b.node.parent() != null ? state.computedStyleOf(b.node.parent()) : null;
                ComputedStyle parentStyle = domParent != null ? domParent : (b.paintParent() != null ? b.paintParent().style() : null);
                if (parentStyle == null) continue;
                compared++;
                ComputedStyle full = io.github.bulixengine.core.l2_document.css.StyleResolver.finalizeComputedStyle(
                        io.github.bulixengine.core.l2_document.css.StyleResolver.resolveDeclarations(
                                b.node, parentStyle.typed(), doc.sheet, state),
                        doc.sheet, Map.of(), parentStyle.typed(), parentStyle.fontSizePx(),
                        parentStyle.typed().inherited.rootFontSizePx, parentStyle.typed().inherited.rootLineHeightPx, W, H,
                        io.github.bulixengine.core.l2_document.css.element_state.ContainerBox.NONE_SIZE);
                assertSame(parentStyle.typed().inherited, b.style().typed().inherited, "継承群の参照共有: " + p + " #" + i);
                if (!b.style().typed().equals(full.typed())) {
                    mismatches.add(p + " #" + i + "\n  fast=" + b.style().asMap() + "\n  full=" + full.asMap());
                }
            }
        }
        assertTrue(compared > 1000, "compared " + compared);
        assertTrue(mismatches.isEmpty(), mismatches.size() + " mismatches, first:\n"
                + String.join("\n", mismatches.subList(0, Math.min(3, mismatches.size()))));
    }

    private static void collect(TestBoxes.Box box, List<TestBoxes.Box> out) {
        if (box.node != null && box.node.nodeType == NodeType.TEXT && !box.isAnonymous) out.add(box);
        for (TestBoxes.Box c : box.paintChildren()) collect(c, out);
    }
}
