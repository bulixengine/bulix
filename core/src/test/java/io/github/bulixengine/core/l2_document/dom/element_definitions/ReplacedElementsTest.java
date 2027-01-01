package io.github.bulixengine.core.l2_document.dom.element_definitions;

import io.github.bulixengine.architecture_guards.RatchetSupport;
import io.github.bulixengine.core.l2_document.box_tree.box_types.Display;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRegistry;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ReplacedContent;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ReplacedKind;
import io.github.bulixengine.test_support.McTestHostElements;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** 置換要素の台帳（Minecraft 固有タグの SPI 化）。 */
class ReplacedElementsTest {
    private static void reg(String tag, io.github.bulixengine.core.l2_document.dom.element_definitions.CustomElementPainter p) {
        io.github.bulixengine.core.l5_host.engine_context.EngineContext.global().updateHost(h -> h.document(d -> d.withReplacedElement(tag, p)));
    }

    private static void reg(String tag, io.github.bulixengine.core.l2_document.dom.element_definitions.ReplacedKind kind) {
        if (kind == null) throw new IllegalArgumentException("tag/kind");
        reg(tag, new io.github.bulixengine.core.l2_document.dom.element_definitions.CustomElementPainter() {
            @Override public io.github.bulixengine.core.l2_document.dom.element_definitions.ReplacedKind kind() { return kind; }
        });
    }


    private static final Path CORE = Path.of("core/src/main/java/io/github/bulixengine/core");

    @AfterEach
    void reset() {
        io.github.bulixengine.core.l5_host.engine_context.EngineContext.global().updateHost(h -> h.document(d -> d.withReplacedElements(null)));
    }

    @Test
    void defaultsKeepTheExistingBehaviour() {
        McTestHostElements.run(ReplacedElementsTest::existingBehaviour);
    }

    private static void existingBehaviour() {
        for (String t : List.of("img", "canvas", "svg", "input", "select", "button", "progress", "mc-fluid", "mc-entity", "mc-scene")) {
            assertTrue(ElementRegistry.of(t, null).atomic(), t);
        }
        assertFalse(ElementRegistry.of("div", null).atomic());
        assertFalse(ElementRegistry.of("mc-slot", null).atomic());
        assertTrue((ElementRegistry.of("mc-fluid", null).replaced() == ReplacedContent.HOST_IMAGE));
        assertTrue((ElementRegistry.of("mc-entity", null).replaced() == ReplacedContent.HOST_IMAGE));
        assertFalse((ElementRegistry.of("mc-scene", null).replaced() == ReplacedContent.HOST_IMAGE));
        assertTrue((ElementRegistry.of("mc-scene", null).replaced() == ReplacedContent.HOST_SCENE));
        assertFalse(ElementRegistry.of("img", null).replaced().host(), "HTML 標準タグはホスト登録ではない");
    }

    @Test
    void hostCanRegisterItsOwnReplacedElement() {
        assertFalse(ElementRegistry.of("x-gauge", null).atomic());
        reg("x-gauge", ReplacedKind.IMAGE_LIKE);
        assertTrue(ElementRegistry.of("x-gauge", null).atomic());
        assertTrue((ElementRegistry.of("x-gauge", null).replaced() == ReplacedContent.HOST_IMAGE));
        io.github.bulixengine.core.l5_host.engine_context.EngineContext.global().updateHost(h -> h.document(d -> d.withReplacedElements(null)));
        assertFalse(ElementRegistry.of("x-gauge", null).atomic());
    }

    @Test
    void invalidRegistrationIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> reg("", ReplacedKind.SCENE));
        assertThrows(IllegalArgumentException.class, () -> reg(null, ReplacedKind.SCENE));
        assertThrows(IllegalArgumentException.class, () -> reg("x-a", (ReplacedKind) null));
    }

    @Test
    void registeredTagBehavesAsInlineReplacedInLayout() {
        reg("x-gauge", ReplacedKind.IMAGE_LIKE);
        var node = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("x-gauge");
        var style = new io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle(java.util.Map.of());
        assertEquals(Display.INLINE, Display.of(node, style.typed()));
        assertEquals(io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind.INLINE_BLOCK, io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind.of(node, style.typed(), false),
                "登録したホストの要素はインライン水準の原子");
        io.github.bulixengine.core.l5_host.engine_context.EngineContext.global().updateHost(h -> h.document(d -> d.withReplacedElements(null)));
        // 登録の無い要素も display の初期値の inline（BX-323C: 以前は描画の Display が名前の表に無い要素をブロックにし、レイアウトの BoxKind と食い違っていた）
        assertEquals(Display.INLINE, Display.of(node, style.typed()));
        assertEquals(io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind.INLINE, io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind.of(node, style.typed(), false));
    }

    @Test
    void layoutAndPaintNoLongerHardcodeHostTags() throws IOException {
        for (String f : List.of("l4_paint/scene_building/scene_query/SceneHitTest.java", "l4_paint/scene_building/scene_query/SceneQuery.java", "l4_paint/scene_traversal/WalkBox.java",
                "l3_layout/grid_layout/GridFlow.java", "l3_layout/flex_layout/FlexFlow.java",
                "l3_layout/block_layout/BlockFlow.java", "l3_layout/block_layout/ReplacedFlow.java")) {
            String s = Files.readString(CORE.resolve(f));
            for (String t : List.of("\"mc-fluid\"", "\"mc-entity\"")) {
                assertFalse(s.contains(t), f + " が " + t + " を直書きしている（ReplacedElements 経由にする）");
            }
        }
        String painter = Files.readString(RatchetSupport.source("SceneTraversal")) + Files.readString(RatchetSupport.source("WalkSupport"))
                + Files.readString(RatchetSupport.source("SceneEmitter"));
        assertFalse(painter.contains("\"mc-"), "描画にホスト固有タグを直書きしない");
    }
}
