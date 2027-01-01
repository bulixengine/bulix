package io.github.bulixengine.api.scene3d;

import static io.github.bulixengine.api.scene3d.SceneApiTest.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.api.View;
import io.github.bulixengine.api.scene3d.camera.PerspectiveCamera;
import io.github.bulixengine.api.scene3d.material.BufferGeometry;
import io.github.bulixengine.api.scene3d.material.Material;
import io.github.bulixengine.api.scene3d.math.Box3;
import io.github.bulixengine.api.scene3d.math.Ray;
import io.github.bulixengine.api.scene3d.math.Vector3;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** BX-213 の順 4: 座標の変換（物 ↔ ワールド ↔ 正規化した座標 ↔ 文書の CSS px）・箱・レイの近い順と範囲・量の問い合わせ。 */
class SceneSpaceTest {
    /** 余白・枠線・変形・スクロールのある所に置いた窓。 */
    private static final String PLACED = "<html><body style='margin:0'><div id='scroll' style='width:300px;height:200px;overflow:auto'><div style='height:60px'></div>"
            + "<div style='transform:rotate(20deg) scale(0.8);width:220px'><viewport-3d id='view' style='width:200px;height:100px;padding:6px;border:3px solid red;margin-left:10px'>"
            + "</viewport-3d></div><div style='height:400px'></div></div></body></html>";

    private static void near(Vector3 want, Vector3 got, double within) {
        assertTrue(want.distanceTo(got) <= within, "want " + want + " got " + got);
    }

    @Test
    void localAndWorldPointsRoundTrip() {
        try (View v = view(PAGE)) {
            Scene s = scene(v);
            Group g = s.createGroup();
            Mesh m = box(s, 1, 0xff0000);
            s.add(g);
            g.add(m);
            g.setPosition(3, 4, 5);
            g.setRotation(0, Math.PI / 2, 0);
            m.setPosition(0, 0, 2);
            m.setScale(2);
            near(new Vector3(5, 4, 5), m.localToWorld(new Vector3()), 1e-5);
            near(new Vector3(7, 4, 5), m.localToWorld(new Vector3(0, 0, 1)), 1e-5);
            near(new Vector3(1, 0, 0), m.getWorldDirection(new Vector3()), 1e-5);
            Vector3 p = new Vector3(0.3, -2, 7);
            near(p, m.localToWorld(m.worldToLocal(p.copy())), 1e-4);
            m.setScale(0);
            assertThrows(ArithmeticException.class, () -> m.worldToLocal(new Vector3()));
            PerspectiveCamera c = s.createPerspectiveCamera(50, 0.1, 100);
            c.setPosition(0, 0, 5);
            c.lookAt(0, 0, 0);
            near(new Vector3(0, 0, -1), c.getWorldDirection(new Vector3()), 1e-5);
        }
    }

    @Test
    void theBoundingBoxHoldsTheWholeSubtree() {
        try (View v = view(PAGE)) {
            Scene s = scene(v);
            Group g = s.createGroup();
            assertTrue(g.getBoundingBox(new Box3()).isEmpty(), "形が無い");
            Mesh a = box(s, 2, 0xff0000), b = box(s, 1, 0x00ff00);
            g.add(a);
            a.add(b);
            b.setPosition(5, 0, 0);
            g.setPosition(0, 10, 0);
            b.setVisible(false);
            Box3 box = g.getBoundingBox(new Box3());
            near(new Vector3(-1, 9, -1), box.getMin(new Vector3()), 1e-5);
            near(new Vector3(5.5, 11, 1), box.getMax(new Vector3()), 1e-5);
            near(new Vector3(5, 10, 0), b.getBoundingBox(new Box3()).getCenter(new Vector3()), 1e-5);
        }
    }

    /** ワールド → 正規化 → ワールド、ワールド → 文書 → ワールドが戻り、文書の点の当たりが同じ物になる（変形・スクロール・余白・枠線の下で）。 */
    @Test
    void pointsRoundTripThroughTheViewportAndTheDocument() {
        Random r = new Random(5);
        for (boolean orthographic : new boolean[] {false, true}) {
            try (View v = view(PLACED)) {
                Scene s = scene(v);
                Viewport3D w = window(v);
                w.setScene(s);
                assertThrows(IllegalArgumentException.class, () -> w.setCamera(api(v).createScene().createPerspectiveCamera(40, 1, 2)));
                Camera c = orthographic ? s.createOrthographicCamera(6, 0.5, 60) : s.createPerspectiveCamera(50, 0.5, 60);
                c.setPosition(3, 4, 9);
                c.lookAt(0, 0, 0);
                w.setCamera(c);
                Mesh m = box(s, 0.4, 0xff0000);
                s.add(m);
                v.frame(0, true);
                v.window().getDocument().getElementById("scroll").setScrollTop(35);
                v.frame(16, true);
                near(new Vector3(0, 0, 0), new Vector3(w.project(new Vector3()).x(), w.project(new Vector3()).y(), 0), 1e-4);
                for (int i = 0; i < 40; i++) {
                    Vector3 p = new Vector3(r.nextDouble() * 4 - 2, r.nextDouble() * 2 - 1, r.nextDouble() * 4 - 2);
                    near(p, w.unproject(w.project(p.copy())), 2e-2);
                    Vector3 at = w.worldToDocument(p.copy());
                    near(p, w.documentToWorld(at.copy()), 2e-2);
                    m.setPosition(p);
                    v.frame(32 + i * 16, true);
                    if (Math.abs(w.project(p.copy()).x()) > 0.95 || Math.abs(w.project(p.copy()).y()) > 0.95) continue;
                    Intersection hit = w.pick(at.x(), at.y());
                    if (at.x() < 0 || at.y() < 0 || at.x() >= 300 || at.y() >= 200) continue; // スクロールの箱の外は切り取られる
                    assertNotNull(hit, "点 " + at + " の下に物がある");
                    assertSame(m, hit.object());
                }
                assertTrue(w.project(new Vector3(6, 8, 18)).z() > 1 || orthographic, "視点の後ろは 1 を超える");
            }
        }
    }

    /**
     * 近い面と遠い面の比が大きい・視点が原点から遠いカメラでも、映っている物に当たり、座標が戻る（以前は、描くための float の行列の逆から求めたので、
     * 奥行きが失われて何にも当たらず、{@code unproject} は無限遠になった）。
     */
    @Test
    void picksAndPointsWorkWithWideClippingRangesAndFarCameras() {
        try (View v = view(PAGE)) {
            Scene s = scene(v);
            Viewport3D w = window(v);
            Mesh m = box(s, 1, 0xff0000);
            s.add(m);
            PerspectiveCamera c = s.createPerspectiveCamera(50, 0.1, 1000);
            s.add(c);
            w.setScene(s);
            w.setCamera(c);
            int time = 0;
            for (double near : new double[] {0.1, 0.001}) {
                for (double far : new double[] {1000, 100000}) {
                    for (int z : new int[] {0, 1000, 100000}) {
                        c.setClipping(near, far);
                        c.setPosition(0, 0, z);
                        m.setPosition(0, 0, z - 2);
                        v.frame(time += 16, true);
                        String what = "near=" + near + " far=" + far + " z=" + z;
                        Vector3 p = new Vector3(0.25, -0.25, z - 1.5), at = w.worldToDocument(p.copy());
                        near(p, w.documentToWorld(at.copy()), 1e-3);
                        near(p, w.unproject(w.project(p.copy())), 1e-3);
                        Intersection hit = w.pick(at.x(), at.y());
                        assertNotNull(hit, what);
                        assertSame(m, hit.object(), what);
                        near(p, new Vector3(hit.x(), hit.y(), hit.z()), 0.02);
                        assertSame(m, s.createRaycaster().setFromCamera(w, 0, 0).intersectFirst(s).object(), what);
                    }
                }
            }
        }
    }

    @Test
    void aViewportThatIsNotPlacedHasNoCoordinates() {
        try (View v = view(PAGE)) {
            Viewport3D w = api(v).createViewport();
            assertThrows(IllegalStateException.class, () -> w.project(new Vector3()));
            w.setScene(scene(v));
            assertThrows(IllegalStateException.class, () -> w.worldToDocument(new Vector3()));
            assertEquals(new ViewportStats(0, 0, 0, 0), w.getStats());
        }
    }

    @Test
    void theRaycasterFindsTheFirstTheAnyAndTheRange() {
        try (View v = view(PAGE)) {
            Scene s = scene(v);
            Group back = s.createGroup();
            Mesh near = box(s, 2, 0xff0000), far = box(s, 2, 0x00ff00);
            s.add(near);
            s.add(back);
            back.add(far);
            back.setPosition(0, 0, -5);
            Raycaster ray = s.createRaycaster().set(new Vector3(0, 0, 10), new Vector3(0, 0, -3));
            assertSame(near, ray.intersectFirst(s).object());
            assertEquals(ray.intersect(s).get(0), ray.intersectFirst(s));
            assertSame(far, ray.intersectFirst(back).object(), "部分木だけ");
            assertTrue(ray.intersectsAny(back));
            assertEquals(List.of(near, far), ray.intersect(s).stream().map(Intersection::object).toList());
            ray.setNear(12);
            assertSame(far, ray.intersectFirst(s).object());
            assertFalse(ray.intersectsAny(near));
            ray.setFar(13);
            assertNull(ray.intersectFirst(s));
            assertThrows(IllegalArgumentException.class, () -> ray.setNear(-1));
            near(new Vector3(0, 0, -1), ray.getRay(new Ray()).getDirection(new Vector3()), 1e-6);
            Raycaster other = s.createRaycaster().set(new Vector3(0, 0, 10), new Vector3(0, 0, -1));
            int rebuilt = s.getStats().boundsTreeRebuilds();
            assertSame(near, other.intersectFirst(s).object());
            assertEquals(rebuilt, s.getStats().boundsTreeRebuilds(), "同じ場面の 2 つ目の道具も、同じ木を使う");
        }
    }

    @Test
    void theStatsCountTheSceneOnceAndEachViewportSeparately() {
        try (View v = view("<html><body style='margin:0'><viewport-3d id='view' style='width:100px;height:100px'></viewport-3d>"
                + "<viewport-3d id='b' style='width:100px;height:100px'></viewport-3d></body></html>")) {
            Scene s = scene(v);
            Viewport3D a = window(v), b = api(v).viewport("b").orElseThrow();
            a.setScene(s);
            b.setScene(s);
            BufferGeometry shape = s.createBoxGeometry(0.2, 0.2, 0.2);
            Material look = s.createMaterial();
            for (int i = 0; i < 10; i++) {
                Mesh m = s.createMesh(shape, look);
                m.setPosition(i * 100, 0, 0);
                s.add(m);
            }
            s.createMesh(shape, look);
            v.frame(0, true);
            SceneStats all = s.getStats();
            assertEquals(11, all.objects());
            assertEquals(10, all.drawable());
            assertEquals(120, all.triangles());
            assertTrue(all.geometryBytes() > 0);
            assertEquals(new ViewportStats(1, 9, 1, 12), a.getStats());
            PerspectiveCamera away = s.createPerspectiveCamera(50, 0.1, 10);
            away.setPosition(0, 0, 5);
            away.lookAt(0, 0, 9);
            b.setCamera(away);
            assertEquals(new ViewportStats(0, 10, 0, 0), b.getStats());
        }
    }
}
