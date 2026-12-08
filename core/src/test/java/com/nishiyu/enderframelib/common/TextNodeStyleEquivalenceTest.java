package com.nishiyu.enderframelib.common;

import static org.junit.jupiter.api.Assertions.*;

import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.dom.node.NodeType;
import com.nishiyu.enderframelib.core.layout.model.ScrollState;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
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
 * M1c: テキストの節の算出スタイル（{@link ComputedStyle#derivedTextChild}）が、
 * 要素と同じ経路（カスケード＋算出）と同じ結果になり、{@code inherited} 群が親と参照共有されること。
 */
class TextNodeStyleEquivalenceTest {
    private static final int W = 800, H = 600;
    /** WPT のスモークの組（M8-3。今の版の WPT の段の全ての仕様から選んだもの）。 */
    private static final Path WPT = Path.of("core/src/test/resources/wpt/smoke");
    private static final Path UI = Path.of("mod/src/main/resources/data/enderframelib/enderframe_ui");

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
            UiDocumentCompiler c = new UiDocumentCompiler();
            Document doc = c.parseDocument(html, "", W, H);
            com.nishiyu.enderframelib.core.dom.InteractionState state = new com.nishiyu.enderframelib.core.dom.InteractionState();
            TestBoxes.Box root = TestBoxes.root(c.layoutDocument(doc, W, H, Map.of(), new ScrollState(), FontResolver.FALLBACK, state));
            List<TestBoxes.Box> textBoxes = new ArrayList<>();
            collect(root, textBoxes);
            for (int i = 0; i < textBoxes.size(); i++) {
                TestBoxes.Box b = textBoxes.get(i);
                boolean generated = b.paintParent() != null && b.paintParent().node != null && b.paintParent().node.isPseudoNode();
                ComputedStyle domParent = !generated && b.node != null && b.node.parent() != null ? state.computedStyleOf(b.node.parent()) : null;
                ComputedStyle parentStyle = domParent != null ? domParent : (b.paintParent() != null ? b.paintParent().style() : null);
                if (parentStyle == null) continue;
                compared++;
                ComputedStyle full = com.nishiyu.enderframelib.core.css.StyleResolver.finalizeComputedStyle(
                        com.nishiyu.enderframelib.core.css.StyleResolver.resolveDeclarations(
                                b.node, parentStyle.typed(), doc.sheet, state),
                        doc.sheet, Map.of(), parentStyle.typed(), parentStyle.fontSizePx(),
                        parentStyle.typed().inherited.rootFontSizePx, root.style().lineHeightPx(), W, H,
                        com.nishiyu.enderframelib.core.css.model.ContainerBox.NONE_SIZE);
                assertSame(parentStyle.typed().inherited, b.style().typed().inherited, "継承群の参照共有: " + p + " #" + i);
                var parentBidi = parentStyle.typed().rare.unicodeBidi;
                if (parentBidi != null && parentBidi != com.nishiyu.enderframelib.core.css.model.PropertyKeywords.UnicodeBidi.NORMAL) {
                    // 文字の節は親の unicode-bidi だけを持つ（M8-6。描画の並べ替えが読む）。ほかの群は全体のカスケードと同じ
                    assertSame(parentBidi, b.style().typed().rare.unicodeBidi, "文字の節が親の unicode-bidi を持つ: " + p + " #" + i);
                    assertEquals(full.typed().inherited, b.style().typed().inherited);
                    continue;
                }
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
