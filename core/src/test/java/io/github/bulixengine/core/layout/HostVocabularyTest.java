package io.github.bulixengine.core.layout;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.EngineContext;
import io.github.bulixengine.core.HostServices;
import io.github.bulixengine.core.dom.element.StandardElements;
import io.github.bulixengine.core.dom.node.ElementRegistry;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.VoidElements;
import io.github.bulixengine.core.dom.parser.HtmlParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ホストの語彙（{@code HostVocabulary}。M6f-5A）: コアは具体名を持たず、独自要素・空要素は文脈へ明示して入れた分だけが効く（以前は
 * ServiceLoader の宣言がクラスパスにあるだけで全ての面に効いた）。
 */
class HostVocabularyTest {

    private static final Path CORE = Path.of("core/src/main/java/io/github/bulixengine/core");

    @Test
    void vocabularyIsVisibleOnlyInTheContextThatInstalledIt() {
        McTestHostElements.run(() -> {
            for (String t : List.of("mc-fluid", "mc-entity", "mc-scene")) assertTrue(ElementRegistry.of(t, null).replaced().host(), t);
            for (String t : List.of("mc-fluid", "mc-entity", "mc-scene", "mc-slot", "mc-slot-grid", "mc-inventory", "mc-bar")) {
                assertTrue(VoidElements.isVoid(t, HtmlParser.hostVoidElements()), t);
            }
            assertTrue(VoidElements.isVoid("MC-SLOT", HtmlParser.hostVoidElements()), "大小文字を区別しない");
            assertTrue(find(HtmlParser.parse("<div><mc-slot>after</div>"), "mc-slot").children().isEmpty(), "文脈の空要素で解析する");
        });
        assertSame(StandardElements.GENERIC, ElementRegistry.of("mc-fluid", null), "global には入れていない");
        assertFalse(find(HtmlParser.parse("<div><mc-slot>after</div>"), "mc-slot").children().isEmpty(), "global では空要素でない");
        assertFalse(VoidElements.isVoid("mc-slot"), "直列化は標準の空要素だけ");
        assertFalse(VoidElements.TAGS.contains("mc-slot"), "標準の空要素表にホスト名を入れない");
    }

    @Test
    void hostVoidElementChangesParsing() {
        var before = find(HtmlParser.parse("<div><x-gap>after</div>"), "x-gap");
        assertFalse(before.children().isEmpty(), "未登録なら後続の文字は子になる");
        EngineContext ctx = new EngineContext();
        ctx.updateHost(h -> h.withVoidElement("X-Gap"));
        EngineContext.runWith(ctx, () -> {
            var gap = find(HtmlParser.parse("<div><x-gap>after</div>"), "x-gap");
            assertTrue(gap.children().isEmpty(), "空要素は子を持たない");
        });
    }

    @Test
    void invalidHostVoidRegistrationIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> HostServices.DEFAULTS.withVoidElement(""));
        assertThrows(IllegalArgumentException.class, () -> HostServices.DEFAULTS.withVoidElement(null));
    }

    @Test
    void coreHoldsNoMinecraftTagLiteralsInRegistries() throws IOException {
        for (String f : List.of("dom/element/StandardElements.java", "dom/node/ElementRegistry.java", "dom/parser/HtmlParser.java", "paint/SceneTraversal.java", "paint/WalkSupport.java",
                "paint/scene/SceneEmitter.java", "paint/ControlPainter.java", "layout/fragment/ReplacedFlow.java")) {
            String s = Files.readString(CORE.resolve(f));
            for (String t : List.of("\"mc-fluid\"", "\"mc-entity\"", "\"mc-scene\"", "\"mc-slot\"", "\"mc-slot-grid\"",
                    "\"mc-inventory\"", "\"mc-bar\"", "startsWith(\"mc-\")")) {
                assertFalse(s.contains(t), f + " が " + t + " を直書きしている（文脈の語彙で入れる）");
            }
        }
    }

    @Test
    void elementTypeHasNoGameSpecificConstants() {
        for (var t : io.github.bulixengine.core.paint.model.ElementType.values()) {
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
