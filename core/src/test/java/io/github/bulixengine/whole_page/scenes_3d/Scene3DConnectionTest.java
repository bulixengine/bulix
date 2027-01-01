package io.github.bulixengine.whole_page.scenes_3d;

import io.github.bulixengine.core.l4_paint.paint_item.item_content.ItemContent;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.WorldContent;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRegistry;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ReplacedContent;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.McTestHostElements;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** X3-0: {@code <viewport-3d>} の接続（置換要素・測定・識別データ・空シーンの安全性・層の純度）。 */
class Scene3DConnectionTest {

    @AfterEach
    void reset() {
        io.github.bulixengine.core.l5_host.engine_context.EngineContext.global().updateHost(h -> h.document(d -> d.withReplacedElements(null)));
    }

    private static List<TestItem> render(String html) {
        StandaloneHost view = new StandaloneHost(html, 640, 480, FontResolver.FALLBACK);
        view.ui().flushInvalidation();
        return TestItems.of(view.ui());
    }

    private static TestItem scene(List<TestItem> items) {
        return items.stream().filter(i -> i.type() == ElementType.SCENE).findFirst().orElse(null);
    }

    @Test
    void sceneTagIsBuiltInReplacedElement() {
        assertTrue(ElementRegistry.of("viewport-3d", null).atomic());
        assertTrue((ElementRegistry.of("viewport-3d", null).replaced() == ReplacedContent.HOST_SCENE));
        assertFalse((ElementRegistry.of("viewport-3d", null).replaced() == ReplacedContent.HOST_IMAGE));
        // ホストの登録を消しても内部の文脈の既定（公式の 3D 拡張と同じ定義。BX-363C）として残る
        io.github.bulixengine.core.l5_host.engine_context.EngineContext.global().updateHost(h -> h.document(d -> d.withReplacedElements(null)));
        assertTrue((ElementRegistry.of("viewport-3d", null).replaced() == ReplacedContent.HOST_SCENE));
    }

    @Test
    void emptySceneMeasuresIntrinsic300x150() {
        TestItem s = scene(render("<div><viewport-3d></viewport-3d></div>"));
        assertNotNull(s, "空の viewport-3d でも SCENE 項目が出る（クラッシュしない）");
        assertEquals(300, s.width());
        assertEquals(150, s.height());
    }

    @Test
    void explicitCssSizeWinsOverIntrinsic() {
        TestItem s = scene(render("<div><viewport-3d style='width:420px;height:280px'></viewport-3d></div>"));
        assertNotNull(s);
        assertEquals(420, s.width());
        assertEquals(280, s.height());
    }

    @Test
    void borderAddsToIntrinsicBox() {
        TestItem s = scene(render("<div><viewport-3d style='border:5px solid red'></viewport-3d></div>"));
        assertNotNull(s);
        assertEquals(300, s.width(), "内容は固有サイズのまま（枠は外側へ足される）");
    }

    @Test
    void hostSceneStillFillsParentWidth() {
        TestItem s = McTestHostElements.call(() -> scene(render("<div style='width:200px'><mc-scene></mc-scene></div>")));
        assertNotNull(s);
        assertEquals(200, s.width(), "ホストの SCENE は従来どおり親の幅へ広がる");
        assertEquals(120, s.height());
    }

    @Test
    void sceneChildrenProduceNoBoxesButSceneStillRenders() {
        List<TestItem> items = render("<viewport-3d id='p' style='width:200px;height:100px'><p id='inside'>text</p></viewport-3d><p>after</p>");
        assertEquals(200, scene(items).width());
        for (TestItem i : items) assertFalse(i.id().startsWith("inside"), "2D の項目が出ている: " + i.id());
    }

    @Test
    void sceneItemCarriesViewportIdentity() {
        TestItem a = scene(render("<div><viewport-3d id='a'></viewport-3d></div>"));
        assertNotNull(a);
        WorldContent world = assertInstanceOf(WorldContent.class, a.content());
        assertTrue(world.viewport() > 0);
    }

    @Test
    void twoViewportsGetDistinctIds() {
        List<TestItem> items = render("<div><viewport-3d id='a'></viewport-3d><viewport-3d id='b'></viewport-3d></div>");
        List<ItemContent> ids = items.stream().filter(i -> i.type() == ElementType.SCENE)
                .map(TestItem::content).toList();
        assertEquals(2, ids.size());
        assertNotEquals(ids.get(0), ids.get(1));
    }

    @Test
    void hostSceneHasNoWorldIdentity() {
        TestItem s = McTestHostElements.call(() -> scene(render("<div><mc-scene data-blocks='0,0,0:stone' slice-y='2'></mc-scene></div>")));
        assertNotNull(s);
        assertFalse(s.content() instanceof WorldContent, "ホストの場面はコアの世界を持たない");
        assertNull(s.content(), "固有の大きさだけの要素は中身を持たない（描き手を持つ要素だけが描き手と属性の写しを持つ。BX-365F）");
    }

    @Test
    void scene3dPackageHasNoUpperLayerOrGlDependency() throws Exception {
        Path dir = Path.of("src/main/java/io/github/bulixengine/core/l1_base/scene3d");
        if (!Files.isDirectory(dir)) dir = Path.of("core").resolve(dir);
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                String src = Files.readString(p).replaceAll("(?s)/\\*.*?\\*/", "");
                for (String bad : List.of("core.l2_document.dom", "core.l3_layout", "core.l2_document.css", "core.l4_paint", "org.lwjgl", "java.awt", "javax.swing")) {
                    assertFalse(src.contains("import " + bad) || src.contains("import static " + bad),
                            p.getFileName() + " が " + bad + " を参照している");
                }
            }
        }
    }
}
