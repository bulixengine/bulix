package io.github.bulixengine.common.host;
import io.github.bulixengine.core.paint.gpu.GpuBackends;


import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.paint.RenderBackend;
import io.github.bulixengine.core.paint.gpu.GpuRenderBackend;
import io.github.bulixengine.core.paint.software.SoftwareRenderBackend;
import io.github.bulixengine.core.scene3d.MeshHandle;
import io.github.bulixengine.core.scene3d.Scene3DSnapshot;
import io.github.bulixengine.core.scene3d.Scene3DWorld;
import java.util.Arrays;
import java.util.function.Supplier;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * 回帰: DOM が変わらなくても、{@code <scene-3d>} の中身（ノード・カメラ・ライト）が変われば描き直す。
 * 以前は {@link StandaloneHost#frame} が「変化なし」と判断して、タイマーで回している 3D が止まって見えた。
 * 逆に、何も変わらない静止シーンは描き直さない（毎フレーム GPU / CPU を使わない）。
 */
class Scene3DRedrawTest {

    private static final String HTML =
            "<body style=\"margin:0\"><scene-3d id=\"s\" style=\"width:100px;height:100px;display:block\"></scene-3d></body>";

    private static Scene3DWorld populate(StandaloneHost v, int[] nodeOut) {
        Scene3DWorld w = v.scene3d().byElementId("s");
        w.camera().lookAt(0, 0, 4, 0, 0, 0, 0, 1, 0);
        w.camera().setPerspective(0.8f, 1f, 0.1f, 20f);
        MeshHandle b = w.geometry().createBox(1.5f, 1.5f, 1.5f);
        int n = w.arena().allocateNode();
        w.arena().setMesh(n, b.meshId());
        w.arena().setRotationEulerRadians(n, 0.3f, 0.4f, 0f);
        nodeOut[0] = n;
        return w;
    }

    private static void spinsAndRests(Supplier<RenderBackend> backendFactory) {
        StandaloneHost v = new StandaloneHost(HTML, 100, 100);
        int[] node = new int[1];
        Scene3DWorld w = populate(v, node);
        try (RenderBackend be = backendFactory.get()) {
            be.getClass(); // 生成の失敗はここで例外
            // ワールドは渡さない: フレームの値がワールドの写しを持つ（M4-5b）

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
            w.camera().lookAt(1, 0, 4, 0, 0, 0, 0, 1, 0);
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
    void aWorldReportsOnlyTheFirstChangeAfterEachSnapshot() {
        Scene3DWorld w = new Scene3DWorld();
        int[] told = {0};
        w.onChange(() -> told[0]++);
        Scene3DSnapshot first = w.snapshot();
        assertSame(first, w.snapshot(), "変わらなければ同じ写し");
        assertEquals(0, told[0], "読むだけでは知らせない");
        int n = w.arena().allocateNode();
        w.arena().setPosition(n, 1, 2, 3);
        w.camera().lookAt(0, 0, 1, 0, 0, 0, 0, 1, 0);
        assertEquals(1, told[0], "写しの後の最初の変更だけ");
        assertNotSame(first, w.snapshot());
        Runnable[] changes = {() -> w.camera().lookAt(0, 0, 2, 0, 0, 0, 0, 1, 0), () -> w.light().setAmbient(0.1f, 0.1f, 0.1f),
                () -> w.arena().setVisible(n, false), () -> w.clearColorArgb(0xFF112233), () -> w.bloom(true)};
        for (int i = 0; i < changes.length; i++) {
            Scene3DSnapshot before = w.snapshot();
            changes[i].run();
            assertEquals(i + 2, told[0], "変更 " + i);
            assertNotSame(before, w.snapshot(), "変更 " + i);
        }
        w.close();
        w.arena().setVisible(n, true);
        assertEquals(changes.length + 1, told[0], "終わった世界は知らせない");
    }
}
