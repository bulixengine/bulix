package io.github.bulixengine.core.l2_document.dom.element_definitions;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.dom.element_definitions.StandardElements;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRegistry;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.VoidElements;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import io.github.bulixengine.test_support.McTestHostElements;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ホストの語彙（{@code HostVocabulary}。BX-363A）: コアは具体名を持たず、独自要素は文脈へ明示して入れた分だけが効く（以前は
 * ServiceLoader の宣言がクラスパスにあるだけで全ての面に効いた）。語彙は解析の規則を変えない（BX-363B で独自の空要素を消した）。
 */
class HostVocabularyTest {

    private static final Path CORE = Path.of("core/src/main/java/io/github/bulixengine/core");

    @Test
    void vocabularyIsVisibleOnlyInTheContextThatInstalledIt() {
        McTestHostElements.run(() -> {
            for (String t : List.of("mc-fluid", "mc-entity", "mc-scene")) assertTrue(ElementRegistry.of(t, null).replaced().host(), t);
            assertFalse(find(HtmlParser.parse("<div><mc-slot>after</div>"), "mc-slot").children().isEmpty(),
                    "語彙は解析の規則を変えない（独自の空要素は無い。BX-363B）");
        });
        assertSame(StandardElements.GENERIC, ElementRegistry.of("mc-fluid", null), "global には入れていない");
        assertFalse(VoidElements.isVoid("mc-slot"));
        assertFalse(VoidElements.TAGS.contains("mc-slot"), "標準の空要素表にホスト名を入れない");
    }

    @Test
    void selfClosingCustomElementsFollowTheStandardParse() {
        var x = find(HtmlParser.parse("<div><x-gap/>after</div>"), "x-gap");
        assertEquals("after", x.getTextContent(), "自己終了の印は無視され、後続の文字は子になる（HTML の標準）");
        var fragment = HtmlParser.parseFragment("<x-gap/><b>b</b>", "div");
        assertEquals(1, fragment.children().size(), "断片の解析も同じ");
    }

    @Test
    void coreHoldsNoMinecraftTagLiteralsInRegistries() throws IOException {
        for (String f : List.of("l2_document/dom/element_definitions/StandardElements.java", "l2_document/dom/element_definitions/ElementRegistry.java", "l2_document/dom/html_parser/HtmlParser.java", "l4_paint/scene_traversal/SceneTraversal.java", "l4_paint/scene_traversal/WalkSupport.java",
                "l4_paint/scene_building/SceneEmitter.java", "l4_paint/box_painting/ControlPainter.java", "l3_layout/block_layout/ReplacedFlow.java")) {
            String s = Files.readString(CORE.resolve(f));
            for (String t : List.of("\"mc-fluid\"", "\"mc-entity\"", "\"mc-scene\"", "\"mc-slot\"", "\"mc-slot-grid\"",
                    "\"mc-inventory\"", "\"mc-bar\"", "startsWith(\"mc-\")")) {
                assertFalse(s.contains(t), f + " が " + t + " を直書きしている（文脈の語彙で入れる）");
            }
        }
    }

    @Test
    void elementTypeHasNoGameSpecificConstants() {
        for (var t : io.github.bulixengine.core.l4_paint.paint_item.ElementType.values()) {
            assertFalse(List.of("ITEM", "ENTITY", "FLUID").contains(t.name()), t.name());
        }
    }

    private static HtmlNode find(HtmlNode n, String tag) {
        if (tag.equals(n.tag)) return n;
        for (var ch : n.children()) {
            var r = find(ch, tag);
            if (r != null) return r;
        }
        return null;
    }
}
