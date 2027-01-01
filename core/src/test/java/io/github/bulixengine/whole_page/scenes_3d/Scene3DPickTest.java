package io.github.bulixengine.whole_page.scenes_3d;

import io.github.bulixengine.core.l1_base.scene3d.ViewportState;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.Scene3DWorlds;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DArena;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import org.junit.jupiter.api.Test;

/** X3-3: 2D のヒットテスト（SceneHit）を通して、画面の点から {@code <viewport-3d>} 内のメッシュを選ぶ。 */
class Scene3DPickTest {
    private static final String HTML = "<html><body style='margin:0'>"
            + "<viewport-3d id='s' style='position:absolute;left:100px;top:50px;width:200px;height:100px'></viewport-3d>"
            + "%s</body></html>";

    private static StandaloneHost view(String extra) {
        StandaloneHost v = new StandaloneHost(String.format(HTML, extra), 400, 300, FontResolver.FALLBACK);
        v.frame(1000, new NullBackend(), true);
        ViewportState view = TestScenes.viewport(v, "s");
        Scene3DWorld w = view.world();
        int cube = w.geometry().createCube(2f).meshId();
        Scene3DArena a = w.arena();
        int n = a.allocateNode();
        a.setMesh(n, cube);
        a.setEntityTag(n, 42);
        view.camera().lookAt(0, 0, 8, 0, 0, 0, 0, 1, 0);
        view.camera().setPerspective((float) Math.toRadians(60), 2f, 0.1f, 100f);
        return v;
    }

    @Test
    void pickingThroughTheSceneElementFindsTheMesh() {
        StandaloneHost v = view("");
        Scene3DWorlds.Pick p = v.scene3d().pick(200, 100); // シーンの中心（left 100 + 100, top 50 + 50）
        assertNotNull(p);
        assertEquals(42, p.hit().entityTag);
        assertEquals(1f, p.hit().z, 1e-3f);
        assertNull(v.scene3d().pick(110, 55), "シーンの隅は立方体の外");
        assertNull(v.scene3d().pick(350, 250), "シーンの外は 3D ではない");
    }

    @Test
    void anOverlappingTwoDElementWinsOverTheScene() {
        // 立方体は画面で x 188〜212・y 88〜112。右半分（x ≥ 205）だけを 2D の要素で覆う
        StandaloneHost v = view("<div style='position:absolute;left:205px;top:75px;width:50px;height:50px;background:#f00'></div>");
        assertNull(v.scene3d().pick(208, 100), "上に重なった 2D の要素が先に当たる");
        assertNotNull(v.scene3d().pick(195, 100), "覆われていない所は 3D まで届く");
    }

    @Test
    void paddingIsOutsideTheScene() {
        StandaloneHost v = view("<style>#s{box-sizing:border-box;padding-left:60px}</style>"); // 描く範囲は x 160〜300 で、中心は 230
        assertNotNull(v.scene3d().pick(230, 100), "描いた物の中心");
        assertNull(v.scene3d().pick(200, 100), "余白を含む箱の中心には物が無い");
        assertNull(v.scene3d().pick(130, 100), "余白は 3D ではない");
    }

    private static final class NullBackend implements io.github.bulixengine.core.l4_paint.RenderBackend {
        @Override public void render(io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame frame) { }
        @Override public io.github.bulixengine.core.l1_base.raster.Pixmap pixmap() { throw new UnsupportedOperationException(); }
        @Override public float devicePixelRatio() { return 1f; }
    }
}
