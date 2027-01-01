package io.github.bulixengine.whole_page.scenes_3d;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.ToneMap3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.ViewportState;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;


import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import java.util.Arrays;
import java.util.function.Supplier;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * 回帰: DOM が変わらなくても、{@code <viewport-3d>} の中身（ノード・カメラ・ライト）が変われば描き直す。
 * 以前は {@link StandaloneHost#frame} が「変化なし」と判断して、タイマーで回している 3D が止まって見えた。
 * 逆に、何も変わらない静止シーンは描き直さない（毎フレーム GPU / CPU を使わない）。
 */
class Scene3DRedrawTest {

    private static final String HTML =
            "<body style=\"margin:0\"><viewport-3d id=\"s\" style=\"width:100px;height:100px;display:block\"></viewport-3d></body>";

    private static ViewportState populate(StandaloneHost v, int[] nodeOut) {
        ViewportState view = TestScenes.viewport(v, "s");
        Scene3DWorld w = view.world();
        view.camera().lookAt(0, 0, 4, 0, 0, 0, 0, 1, 0);
        view.camera().setPerspective(0.8f, 1f, 0.1f, 20f);
        MeshHandle b = w.geometry().createBox(1.5f, 1.5f, 1.5f);
        int n = w.arena().allocateNode();
        w.arena().setMesh(n, b.meshId());
        w.arena().setRotationEulerRadians(n, 0.3f, 0.4f, 0f);
        nodeOut[0] = n;
        return view;
    }

    private static void spinsAndRests(Supplier<RenderBackend> backendFactory) {
        StandaloneHost v = new StandaloneHost(HTML, 100, 100);
        int[] node = new int[1];
        ViewportState view = populate(v, node);
        Scene3DWorld w = view.world();
        try (RenderBackend be = backendFactory.get()) {
            be.getClass(); // 生成の失敗はここで例外
            // ワールドは渡さない: フレームの値がワールドの写しを持つ（BX-248B）

            assertTrue(v.frame(1000, be, true));
            int first = Arrays.hashCode(be.pixmap().pixels());

            // 静止: 何も変えなければ描き直さない
            assertFalse(v.frame(1016, be, false), "変化が無いのに描き直した");
            assertFalse(v.needsFrame());

            // 回す（DOM は不変）: 描き直され、絵が変わる
            int prev = first;
            for (int i = 1; i <= 5; i++) {
                w.arena().setRotationEulerRadians(node[0], 0.3f, 0.4f + i * 0.3f, 0f);
                assertTrue(v.needsFrame(), "3D が変わったのに needsFrame が false");
                assertTrue(v.frame(1000 + i * 50L, be, false), "回転したのに描き直していない (i=" + i + ")");
                int h = Arrays.hashCode(be.pixmap().pixels());
                assertNotEquals(prev, h, "絵が変わっていない (i=" + i + ")");
                prev = h;
            }
            // カメラ・ライトでも描き直す
            view.camera().lookAt(1, 0, 4, 0, 0, 0, 0, 1, 0);
            assertTrue(v.frame(2000, be, false), "カメラの変更で描き直す");
            w.light().setColor(0.2f, 0.2f, 0.2f, 1f);
            assertTrue(v.frame(2050, be, false), "ライトの変更で描き直す");
            assertFalse(v.frame(2100, be, false), "また静止");
        }
    }

    @Test
    void softwareRedrawsOnlyWhenTheSceneChanges() {
        spinsAndRests(() -> new SoftwareRenderBackend(100, 100, 1f));
    }

    @Test
    void glRedrawsOnlyWhenTheSceneChanges() {
        Supplier<RenderBackend> f = () -> {
            try {
                return GpuBackends.gl(100, 100, 1f);
            } catch (Throwable t) {
                Assumptions.abort("GL unavailable: " + t);
                return null;
            }
        };
        spinsAndRests(f);
    }

    @Test
    void worldsAndViewportsReportOnlyTheFirstChangeAfterEachSnapshot() {
        Scene3DWorld w = new Scene3DWorld();
        ViewportState view = TestScenes.of(w);
        int[] world = {0}, window = {0};
        w.onChange(() -> world[0]++);
        view.onChange(() -> window[0]++);
        ViewportSnapshot first = view.snapshot();
        assertSame(first, view.snapshot(), "変わらなければ同じ写し");
        assertEquals(0, world[0] + window[0], "読むだけでは知らせない");
        int n = w.arena().allocateNode();
        w.arena().setPosition(n, 1, 2, 3);
        w.light().setAmbient(0.3f, 0.3f, 0.3f);
        assertEquals(1, world[0], "写しの後の最初の変更だけ");
        view.camera().lookAt(0, 0, 1, 0, 0, 0, 0, 1, 0);
        view.bloom(true);
        assertEquals(1, window[0]);
        assertNotSame(first, view.snapshot());
        Runnable[] ofWorld = {() -> w.light().setAmbient(0.1f, 0.1f, 0.1f), () -> w.arena().setVisible(n, false), () -> w.clearColorArgb(0xFF112233)};
        for (int i = 0; i < ofWorld.length; i++) {
            ViewportSnapshot before = view.snapshot();
            ofWorld[i].run();
            assertEquals(i + 2, world[0], "変更 " + i);
            assertNotSame(before.world(), view.snapshot().world(), "変更 " + i);
        }
        Runnable[] ofView = {() -> view.camera().lookAt(0, 0, 2, 0, 0, 0, 0, 1, 0), () -> view.bloom(false), () -> view.toneMap(ToneMap3D.ACES, 2f), () -> view.msaaSamples(4)};
        for (int i = 0; i < ofView.length; i++) {
            ViewportSnapshot before = view.snapshot();
            ofView[i].run();
            assertEquals(i + 2, window[0], "窓の変更 " + i);
            assertNotSame(before, view.snapshot(), "窓の変更 " + i);
            assertSame(before.world(), view.snapshot().world(), "窓の変更は世界の写しを作り直さない " + i);
        }
        assertEquals(ofWorld.length + 1, world[0]);
        w.close();
        w.arena().setVisible(n, true);
        assertEquals(ofWorld.length + 1, world[0], "終わった世界は知らせない");
        assertNull(view.snapshot(), "終わった世界は映らない");
    }
}
