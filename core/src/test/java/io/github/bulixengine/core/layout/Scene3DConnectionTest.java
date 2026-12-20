package io.github.bulixengine.core.layout;

import io.github.bulixengine.core.paint.model.ItemContent;
import io.github.bulixengine.core.paint.model.HostSceneContent;
import io.github.bulixengine.core.paint.model.WorldContent;
import io.github.bulixengine.common.TestItems;
import io.github.bulixengine.core.dom.node.ElementRegistry;
import io.github.bulixengine.core.dom.element.ReplacedContent;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.common.StandaloneHost;
import io.github.bulixengine.common.TestItem;
import io.github.bulixengine.core.paint.model.ElementType;
import io.github.bulixengine.core.scene3d.Scene3DTags;
import io.github.bulixengine.core.text.model.FontResolver;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** X3-0: ビルトイン {@code <scene-3d>} の接続（置換要素・測定・識別データ・空シーンの安全性・層の純度）。 */
class Scene3DConnectionTest {

    @AfterEach
    void reset() {
        io.github.bulixengine.core.EngineContext.global().updateHost(h -> h.withReplacedElements(null));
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
        assertTrue(ElementRegistry.of("scene-3d", null).atomic());
        assertTrue((ElementRegistry.of("scene-3d", null).replaced() == ReplacedContent.HOST_SCENE));
        assertFalse((ElementRegistry.of("scene-3d", null).replaced() == ReplacedContent.HOST_IMAGE));
        // ホストの登録を消しても内部の文脈の既定（公式の 3D 拡張と同じ定義。M6f-5C）として残る
        io.github.bulixengine.core.EngineContext.global().updateHost(h -> h.withReplacedElements(null));
        assertTrue((ElementRegistry.of("scene-3d", null).replaced() == ReplacedContent.HOST_SCENE));
        // 記述要素は置換要素ではない
        for (String t : Scene3DTags.CHILDREN) assertFalse(ElementRegistry.of(t, null).atomic(), t);
    }

    @Test
    void emptySceneMeasuresIntrinsic300x150() {
        TestItem s = scene(render("<div><scene-3d></scene-3d></div>"));
        assertNotNull(s, "空の scene-3d でも SCENE 項目が出る（クラッシュしない）");
        assertEquals(300, s.width());
        assertEquals(150, s.height());
    }

    @Test
    void explicitCssSizeWinsOverIntrinsic() {
        TestItem s = scene(render("<div><scene-3d style='width:420px;height:280px'></scene-3d></div>"));
        assertNotNull(s);
        assertEquals(420, s.width());
        assertEquals(280, s.height());
    }

    @Test
    void borderAddsToIntrinsicBox() {
        TestItem s = scene(render("<div><scene-3d style='border:5px solid red'></scene-3d></div>"));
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
        String html = "<scene-3d id='p' style='width:200px;height:100px'>"
                + "<camera-3d position='0 2 5'></camera-3d><light-3d type='directional'></light-3d>"
                + "<mesh-3d id='hero' src='a.glb'></mesh-3d><group-3d><mesh-3d></mesh-3d></group-3d>"
                + "<ui-panel-3d selector='#x'></ui-panel-3d></scene-3d><p>after</p>";
        List<TestItem> items = render(html);
        assertNotNull(scene(items));
        assertEquals(200, scene(items).width());
        for (TestItem i : items) {
            String id = i.id();
            for (String t : Scene3DTags.CHILDREN) assertFalse(id.contains(t), "2D の項目が出ている: " + id);
        }
    }

    @Test
    void sceneItemCarriesWorldIdentity() {
        TestItem a = scene(render("<div><scene-3d id='a'></scene-3d></div>"));
        assertNotNull(a);
        WorldContent world = assertInstanceOf(WorldContent.class, a.content());
        assertTrue(world.world() >= 0);
    }

    @Test
    void twoScenesGetDistinctWorldIds() {
        List<TestItem> items = render("<div><scene-3d id='a'></scene-3d><scene-3d id='b'></scene-3d></div>");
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
        HostSceneContent host = assertInstanceOf(HostSceneContent.class, s.content(), "ホストの場面は属性の写しを持つ（意味はホストが読む）");
        assertEquals("0,0,0:stone", host.attribute("data-blocks"));
        assertEquals("2", host.attribute("slice-y"), "属性の名前を写し直さない（data-slice-y への読み替えは MOD）");
    }

    @Test
    void scene3dPackageHasNoUpperLayerOrGlDependency() throws Exception {
        Path dir = Path.of("src/main/java/io/github/bulixengine/core/scene3d");
        if (!Files.isDirectory(dir)) dir = Path.of("core").resolve(dir);
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                String src = Files.readString(p).replaceAll("(?s)/\\*.*?\\*/", "");
                for (String bad : List.of("core.dom", "core.layout", "core.css", "core.paint", "org.lwjgl", "java.awt", "javax.swing")) {
                    assertFalse(src.contains("import " + bad) || src.contains("import static " + bad),
                            p.getFileName() + " が " + bad + " を参照している");
                }
            }
        }
    }
}
