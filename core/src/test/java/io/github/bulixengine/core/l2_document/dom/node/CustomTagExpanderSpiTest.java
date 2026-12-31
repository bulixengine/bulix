package io.github.bulixengine.core.l2_document.dom.node;

import io.github.bulixengine.core.l2_document.dom.node.NodeBuild;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.dom.node.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.parser.HtmlParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import io.github.bulixengine.core.l5_host.context.EngineContext;
import io.github.bulixengine.core.l5_host.context.HostServices;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

/** CustomTagExpander は具体的なタグを持たず、ホストが登録したマクロだけを展開する。 */
class CustomTagExpanderSpiTest {

    /** 新しい文脈（global とは独立）で {@code body} を流す。タグマクロは文脈ごと（BX-107。以前は static の登録表と後始末）。 */
    private static void withContext(UnaryOperator<HostServices> host, Runnable body) {
        EngineContext ctx = new EngineContext();
        ctx.updateHost(host);
        EngineContext.runWith(ctx, body);
    }

    private static HtmlNode find(HtmlNode n, String tag) {
        if (tag.equals(n.tag)) return n;
        for (HtmlNode c : n.children()) {
            HtmlNode r = find(c, tag);
            if (r != null) return r;
        }
        return null;
    }

    private static HtmlNode expandedDoc(String html) {
        HtmlNode root = HtmlParser.parse(html);
        CustomTagExpander.expand(root, EngineContext.current().host().tagMacros());
        return root;
    }

    @Test
    void unregisteredTagIsLeftAlone() {
        assertNotNull(find(expandedDoc("<div><x-card></x-card></div>"), "x-card"));
    }

    @Test
    void registeredMacroReplacesTheSubtreeAndIsCaseInsensitive() {
        withContext(h -> h.withTagMacro("X-Card", src -> {
            HtmlNode d = HtmlElement.create("section");
            NodeBuild.putAttribute(d, "data-from", src.getAttributeOr("name", ""));
            return List.of(d);
        }), () -> {
            HtmlNode root = expandedDoc("<div><x-card name=\"a\"></x-card></div>");
            assertNull(find(root, "x-card"));
            HtmlNode s = find(root, "section");
            assertNotNull(s);
            assertEquals("a", s.getAttribute("data-from"));
            assertSame(find(root, "div"), s.parent(), "親が付け替わること");
        });
    }

    @Test
    void macroReturningNullKeepsTheElementAndExpandsInside() {
        withContext(h -> h.withTagMacro("x-keep", src -> null).withTagMacro("x-in", src -> List.of(HtmlElement.create("b"))), () -> {
            HtmlNode root = expandedDoc("<x-keep><x-in></x-in></x-keep>");
            assertNotNull(find(root, "x-keep"));
            assertNotNull(find(root, "b"));
        });
    }

    /** 登録は文脈ごと: 別の文脈（global・別の面）には効かず、後始末も要らない。 */
    @Test
    void registrationsAreScopedToTheirContext() {
        withContext(h -> h.withTagMacro("x-tmp", src -> List.of(HtmlElement.create("i"))), () -> {
            assertNotNull(find(expandedDoc("<x-tmp></x-tmp>"), "i"), "登録した文脈では展開される");
            withContext(h2 -> h2, () -> assertNotNull(find(expandedDoc("<x-tmp></x-tmp>"), "x-tmp"), "別の文脈には効かない"));
        });
        assertNotNull(find(expandedDoc("<x-tmp></x-tmp>"), "x-tmp"), "global にも効かない");
    }

    @Test
    void invalidRegistrationIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> HostServices.DEFAULTS.withTagMacro("", s -> null));
        assertThrows(IllegalArgumentException.class, () -> HostServices.DEFAULTS.withTagMacro("x-a", null));
    }

    @Test
    void coreExpanderHoldsNoMinecraftTagNames() throws IOException {
        String s = Files.readString(Path.of("core/src/main/java/io/github/bulixengine/core/l2_document/dom/node/CustomTagExpander.java"));
        assertFalse(s.contains("\"mc-"), "タグ名の直書きを戻さない（文脈の語彙の tagMacros 経由）");
        assertFalse(s.contains("mc-slot\""));
    }
}
