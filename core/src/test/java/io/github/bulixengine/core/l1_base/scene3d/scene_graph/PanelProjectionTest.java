package io.github.bulixengine.core.l1_base.scene3d.scene_graph;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraSpec;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** BX-213J: 板の点 ↔ 画面の点（レイ → UV → 板の座標）の対応の不変条件。 */
class PanelProjectionTest {
    private static final double W = 320, H = 200;

    private static Scene3DWorld world(float x, float y, float z, float rx, float ry, float rz) {
        Scene3DWorld w = new Scene3DWorld();
        int n = w.arena().allocateNode();
        w.arena().setPosition(n, x, y, z);
        w.arena().setRotationEulerRadians(n, rx, ry, rz);
        w.panels().add(n, 7, new Object());
        w.panels().fit(0, 240, 120);
        return w;
    }

    @Test
    void screenAndPanelPointsAreInversesAndLieOnThePickRay() {
        Random random = new Random(6);
        double[] at = new double[2], back = new double[2];
        float[] ray = new float[6];
        int seen = 0;
        for (int i = 0; i < 2000; i++) {
            Scene3DWorld w = world(random.nextFloat() * 4 - 2, random.nextFloat() * 4 - 2, -random.nextFloat() * 6,
                    random.nextFloat() * 6, random.nextFloat() * 6, random.nextFloat() * 6);
            ViewportSnapshot view = TestScenes.of(w).snapshot();
            Scene3DSnapshot s = view.world();
            CameraSpec camera = view.cameraInto(new CameraSpec(), (int) W, (int) H);
            int node = s.panelNode(0);
            PanelProjection p = new PanelProjection(s, node, camera, W, H);
            double x = random.nextDouble() * 240, y = random.nextDouble() * 120;
            if (!p.toScreen(x, y, at) || Math.abs(at[0]) > 5000 || Math.abs(at[1]) > 5000 || !p.toPanel(at[0], at[1], back)) continue;
            if (p.density() < 0.02) continue;
            // 真横に近い板は 1 画素が板の広い範囲に当たるので、画面へ戻して比べる
            double[] again = new double[2];
            assertTrue(p.toScreen(back[0], back[1], again));
            assertEquals(at[0], again[0], 1e-3);
            assertEquals(at[1], again[1], 1e-3);
            assertTrue(camera.ray(at[0] / W * 2 - 1, 1 - at[1] / H * 2, ray) > 0f);
            float t = p.along(x, y, ray);
            double lx = (x - 120) / 100, ly = (60 - y) / 100, off = 0;
            for (int k = 0; k < 3; k++) {
                double world = s.matrix(node, k) * lx + s.matrix(node, 4 + k) * ly + s.matrix(node, 12 + k);
                off = Math.max(off, Math.abs(ray[k] + t * ray[3 + k] - world));
            }
            assertEquals(0, off, 2e-3, "レイの上の点");
            seen++;
        }
        assertTrue(seen > 600, "確かめた板 " + seen);
    }

    @Test
    void aPanelSeenEdgeOnHasNoPoint() {
        ViewportSnapshot view = TestScenes.of(world(0, 0, 0, 0, (float) (Math.PI / 2), 0)).snapshot();
        Scene3DSnapshot s = view.world();
        CameraSpec camera = view.cameraInto(new CameraSpec(), (int) W, (int) H);
        PanelProjection p = new PanelProjection(s, s.panelNode(0), camera, W, H);
        double[] out = new double[2];
        if (p.toPanel(W / 2 + 40, H / 2, out)) assertTrue(Math.abs(out[0] - 120) > 240, "真横の板の外: " + out[0]);
    }
}
