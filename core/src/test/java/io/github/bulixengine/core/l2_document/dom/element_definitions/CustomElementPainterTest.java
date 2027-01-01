package io.github.bulixengine.core.l2_document.dom.element_definitions;

import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRegistry;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ReplacedContent;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ReplacedKind;
import io.github.bulixengine.core.l2_document.dom.element_definitions.CustomElementPainter;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.McTestHostElements;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** ホスト置換要素の差し込み（CustomElementPainter）: 参照先の解決・シーン寸法・描画経路。 */
class CustomElementPainterTest {
    private static void reg(String tag, io.github.bulixengine.core.l2_document.dom.element_definitions.CustomElementPainter p) {
        io.github.bulixengine.core.l5_host.engine_context.EngineContext.global().updateHost(h -> h.document(d -> d.withReplacedElement(tag, p)));
    }

    private static void reg(String tag, io.github.bulixengine.core.l2_document.dom.element_definitions.ReplacedKind kind) {
        if (kind == null) throw new IllegalArgumentException("tag/kind");
        reg(tag, new io.github.bulixengine.core.l2_document.dom.element_definitions.CustomElementPainter() {
            @Override public io.github.bulixengine.core.l2_document.dom.element_definitions.ReplacedKind kind() { return kind; }
        });
    }


    @AfterEach
    void reset() {
        io.github.bulixengine.core.l5_host.engine_context.EngineContext.global().updateHost(h -> h.document(d -> d.withReplacedElements(null)));
    }

    private static List<TestItem> render(String html) {
        StandaloneHost view = new StandaloneHost(html, 320, 240, FontResolver.FALLBACK);
        view.ui().flushInvalidation();
        return TestItems.of(view.ui());
    }

    private static TestItem first(List<TestItem> items, ElementType t) {
        return items.stream().filter(i -> i.type() == t).findFirst().orElse(null);
    }

    @Test
    void defaultPaintersKeepTheMinecraftSrcRules() {
        McTestHostElements.run(CustomElementPainterTest::minecraftSrcRules);
        assertSame(io.github.bulixengine.core.l2_document.dom.element_definitions.StandardElements.GENERIC, ElementRegistry.of("mc-fluid", null),
                "文脈に入れていなければ性質を持たない要素（クラスパスにあるだけでは効かない。BX-363A）");
    }

    private static void minecraftSrcRules() {
        CustomElementPainter fluid = ElementRegistry.of("mc-fluid", null).host();
        assertEquals("fluid:minecraft:water", fluid.resolveSrc(Map.of("fluid", "minecraft:water"), ""));
        assertEquals("fluid:already", fluid.resolveSrc(Map.of("fluid", "x"), "fluid:already"));
        assertEquals("fluid:", fluid.resolveSrc(Map.of(), ""), "属性も src も無いとき（従来どおり接頭辞のみ）");
        CustomElementPainter entity = ElementRegistry.of("mc-entity", null).host();
        assertEquals("entity:@self", entity.resolveSrc(Map.of(), ""));
        assertEquals("entity:@target", entity.resolveSrc(Map.of("entity", "@target"), ""));
        assertNull(ElementRegistry.of("img", null).host());
    }

    @Test
    void hostPainterResolvesSrcForRendering() {
        reg("x-gauge", new CustomElementPainter() {
            @Override public ReplacedKind kind() { return ReplacedKind.IMAGE_LIKE; }
            @Override public String resolveSrc(Map<String, String> attrs, String src) {
                return "gauge:" + attrs.getOrDefault("kind", "none");
            }
        });
        TestItem img = first(render("<div><x-gauge kind=power style='width:20px;height:10px'></x-gauge></div>"), ElementType.IMAGE);
        assertNotNull(img, "IMAGE_LIKE として画像項目が出る");
        assertEquals("gauge:power", img.text());
    }

    @Test
    void hostSceneUsesPainterDimensions() {
        reg("x-view", new CustomElementPainter() {
            @Override public ReplacedKind kind() { return ReplacedKind.SCENE; }
            @Override public io.github.bulixengine.core.l2_document.dom.element_definitions.HostSize sceneSize(java.util.Map<String, String> attributes) {
                return new io.github.bulixengine.core.l2_document.dom.element_definitions.HostSize(64, 77, Float.NaN, true);
            }
        });
        TestItem scene = first(render("<div style='width:200px'><x-view></x-view></div>"), ElementType.SCENE);
        assertNotNull(scene, "SCENE として描かれる");
        assertEquals(77, scene.height());
        assertEquals(200, scene.width());
    }

    @Test
    void defaultSceneKeepsOldSize() {
        TestItem scene = McTestHostElements.call(() -> first(render("<div style='width:200px'><mc-scene></mc-scene></div>"), ElementType.SCENE));
        assertNotNull(scene);
        assertEquals(120, scene.height());
    }

    @Test
    void invalidPainterIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> reg("x-a", (CustomElementPainter) null));
        assertThrows(IllegalArgumentException.class, () -> reg("x-a", new CustomElementPainter() {
            @Override public ReplacedKind kind() { return null; }
        }));
    }

    @Test
    void measurementPaintAndDispatchNoLongerNameHostTags() throws Exception {
        java.nio.file.Path core = java.nio.file.Path.of("core/src/main/java/io/github/bulixengine/core");
        for (String f : List.of("l3_layout/block_layout/ReplacedFlow.java", "l4_paint/box_painting/ControlPainter.java", "l4_paint/scene_traversal/SceneTraversal.java", "l4_paint/scene_traversal/WalkSupport.java", "l4_paint/scene_building/SceneEmitter.java")) {
            String s = java.nio.file.Files.readString(core.resolve(f));
            for (String t : List.of("\"mc-scene\"", "\"mc-fluid\"", "\"mc-entity\"", "\"fluid:\"", "\"entity:\"")) {
                assertFalse(s.contains(t), f + " が " + t + " を直書きしている（CustomElementPainter 経由にする）");
            }
        }
    }
}
