package io.github.bulixengine.extension.scene3d;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.raster.PngEncoder;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.OfficialExtensions;
import io.github.bulixengine.host.View;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** P6a: 公式の 3D 拡張の Java API の組み立て（物・形・材質・カメラ・ライト・glTF・時刻）と、文書との同居・寿命・描き直し。 */
class SceneApiTest {
    static final String PAGE = "<html><body style='margin:0;background:#202020'>"
            + "<scene-3d id='view' style='position:absolute;left:20px;top:10px;width:120px;height:100px' data-background='#101820'>"
            + "<camera-3d position='0 0 4' look-at='0 0 0'></camera-3d>"
            + "<light-3d type='directional' direction='0 0 -1' intensity='1'></light-3d>"
            + "<light-3d type='ambient' intensity='0.3'></light-3d>"
            + "<mesh-3d id='doc' shape='box' size='1' color='#00ff00' position='-1.4 0 0'></mesh-3d>"
            + "</scene-3d>"
            + "<div id='cover' style='position:absolute;left:150px;top:10px;width:40px;height:40px;background:#f00'></div>"
            + "</body></html>";
    /** ライトもカメラも無い場面（どれも Java から足す）。 */
    static final String EMPTY = "<html><body style='margin:0'>"
            + "<scene-3d id='view' style='display:block;width:100px;height:100px' data-background='#000000'></scene-3d></body></html>";

    static View view(String html) {
        return BulixEngine.html(html).size(200, 130).clearColor(0xFF000000).extension(OfficialExtensions.scene3d()).build();
    }

    static Optional<Scene> find(View v, String id) { return v.extensions().require(Scene3D.class).scene(id); }

    static Scene scene(View v) { return find(v, "view").orElseThrow(); }

    static Mesh box(Scene s, double size, int rgb) {
        Mesh m = s.createMesh(s.createBoxGeometry(size, size, size), s.createMaterial().setColor(rgb));
        s.add(m);
        return m;
    }

    private static int px(View s, int x, int y) { return s.pixels()[y * s.pixelWidth() + x]; }

    private static int r(int c) { return c >> 16 & 0xFF; }

    private static int g(int c) { return c >> 8 & 0xFF; }

    private static int b(int c) { return c & 0xFF; }

    private static void at(double x, double y, double z, Vector3 p) {
        assertEquals(0, p.distanceTo(new Vector3(x, y, z)), 1e-5, p.toString());
    }

    // ---------------------------------------------------------------- 場面を引く

    /**
     * M6f-5C: 拡張を入れないビューの {@code <scene-3d>} は名前の知られていない要素（置換要素でない・3D の世界を作らない・サービスが無い）。
     * 同じエンジンで拡張を入れたビューと入れないビューを並べ、入れた方だけが 3D を描く。
     */
    @Test
    void withoutTheOfficialExtensionSceneThreeDIsAnUnknownElement() {
        try (BulixEngine engine = BulixEngine.builder().build();
             View plain = engine.createView().html(PAGE).size(200, 130).clearColor(0xFF000000).build();
             View with = engine.createView().html(PAGE).size(200, 130).clearColor(0xFF000000).extension(OfficialExtensions.scene3d()).build()) {
            assertTrue(plain.extensions().find(Scene3D.class).isEmpty(), "サービスは拡張を入れたビューだけ");
            assertTrue(with.extensions().find(Scene3D.class).isPresent());
            assertTrue(plain.frame(0, true));
            assertTrue(with.frame(0, true));
            assertEquals(0xFF202020, px(plain, 30, 15), "拡張なしの scene-3d は場面を描かない（本文の背景のまま）");
            assertEquals(0xFF101820, px(with, 30, 15), "拡張ありは 3D の背景を描く");
        }
    }

    @Test
    void oneElementHasOneScene() {
        try (View v = view(PAGE)) {
            assertTrue(find(v, "nope").isEmpty());
            assertTrue(find(v, "cover").isEmpty(), "scene-3d でない要素");
            assertTrue(find(v, null).isEmpty());
            Scene s = scene(v);
            assertSame(s, scene(v));
            assertEquals("view", s.getElement().getId());
            v.frame(0, true);
            assertSame(s, scene(v), "描いた後も同じ場面");
        }
    }

    // ---------------------------------------------------------------- 木

    @Test
    void objectsAreDrawnNextToTheDocumentsOwn() {
        try (View v = view(PAGE)) {
            box(scene(v), 1.2, 0xFF0000).setPosition(1.4, 0, 0);
            assertTrue(v.frame(0, true));
            int left = px(v, 80 - 35, 60), right = px(v, 80 + 35, 60); // 領域は (20,10)-(140,110)
            assertTrue(g(left) > r(left) + 100, "左は文書の緑: " + Integer.toHexString(left));
            assertTrue(r(right) > g(right) + 100, "右は API の赤: " + Integer.toHexString(right));
        }
    }

    @Test
    void theTreeKeepsTheOrderAndMovesObjects() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            Group a = s.createGroup(), b = s.createGroup(), c = s.createGroup();
            assertNull(a.getParent());
            s.add(a);
            s.add(b);
            a.add(c);
            assertEquals(List.of(a, b), s.getChildren());
            assertEquals(List.of(c), a.getChildren());
            assertSame(a, c.getParent());
            assertSame(s, a.getParent());
            a.setPosition(1, 0, 0);
            b.setPosition(0, 5, 0);
            c.setPosition(0, 0, 2);
            at(1, 0, 2, c.getWorldPosition(new Vector3()));
            b.add(c);
            assertEquals(List.of(), a.getChildren());
            at(0, 5, 2, c.getWorldPosition(new Vector3()));
            s.add(a); // もう付いている物を足すと最後へ移る
            assertEquals(List.of(b, a), s.getChildren());
            assertThrows(IllegalArgumentException.class, () -> c.add(b), "祖先は子にできない");
            assertThrows(IllegalArgumentException.class, () -> c.add(c));
            a.remove(c); // 子でない
            assertSame(b, c.getParent());
            b.remove(c);
            assertNull(c.getParent());
            assertFalse(c.isDisposed(), "外しただけの物はまた足せる");
            s.add(c);
            c.removeFromParent();
            assertNull(c.getParent());
        }
    }

    @Test
    void disposedObjectsCannotBeUsedEvenAfterTheirSlotIsReused() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            Group g = s.createGroup();
            Mesh m = box(s, 1, 0xFFFFFF);
            g.add(m);
            s.add(g);
            g.dispose();
            g.dispose(); // 2 度目は何もしない
            assertTrue(m.isDisposed(), "子孫も捨てる");
            Mesh next = box(s, 1, 0xFFFFFF), other = box(s, 1, 0xFFFFFF); // 番号を使い回す
            for (Object3D dead : List.of(g, m)) {
                assertTrue(dead.isDisposed());
                assertThrows(IllegalStateException.class, () -> dead.setPosition(1, 2, 3));
                assertThrows(IllegalStateException.class, dead::getName);
                assertThrows(IllegalStateException.class, () -> s.add(dead));
            }
            at(0, 0, 0, next.getPosition(new Vector3()));
            assertEquals(List.of(next, other), s.getChildren());
        }
    }

    /** P6c: HTML の板。大きさの比・姿勢・掃除と、使えない値。 */
    @Test
    void aPanelShowsHtmlInTheSceneAtItsScale() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            OrthographicCamera c = s.createOrthographicCamera(2, 0.1, 10);
            c.setPosition(0, 0, 5);
            s.setCamera(c);
            Panel3D p = s.createPanel();
            assertEquals(100, p.getPixelsPerUnit());
            p.getElement().setInnerHTML("<div style='width:60px;height:40px;background:#00ff00'></div>");
            s.add(p);
            v.frame(0, true);
            v.frame(16, false);
            assertTrue(g(px(v, 50, 50)) > 200, "長さ 1 = 50 画素、板は 0.6 × 0.4: " + Integer.toHexString(px(v, 50, 50)));
            assertEquals(0xFF000000, px(v, 50 + 20, 50));
            p.setPixelsPerUnit(50);
            v.frame(32, false);
            assertTrue(g(px(v, 50 + 20, 50)) > 200, "倍の大きさ");
            p.setPosition(5, 0, 0);
            v.frame(48, false);
            assertEquals(0xFF000000, px(v, 50, 50));
            assertThrows(IllegalArgumentException.class, () -> p.setPixelsPerUnit(0));
            assertThrows(IllegalArgumentException.class, () -> p.setPixelsPerUnit(Double.NaN));
            var element = p.getElement();
            p.dispose();
            v.frame(64, false);
            assertFalse(element.isConnected(), "捨てた板の要素は文書に残らない");
        }
    }

    @Test
    void hidingAParentHidesItsDescendants() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            Group g = s.createGroup();
            s.add(g);
            Mesh m = box(s, 2, 0xFFFFFF);
            g.add(m);
            v.frame(0, true);
            int lit = px(v, 50, 50);
            assertTrue(r(lit) > 30, Integer.toHexString(lit));
            assertNotNull(s.pick(50, 50));
            g.setVisible(false);
            assertTrue(m.isVisible(), "自分の設定はそのまま");
            v.frame(16, false);
            assertEquals(0xFF000000, px(v, 50, 50));
            assertNull(s.pick(50, 50));
            g.setVisible(true);
            v.frame(32, false);
            assertEquals(lit, px(v, 50, 50));
        }
    }

    @Test
    void objectsOfAnotherSceneAreRejected() {
        String two = EMPTY.replace("</body>", "<scene-3d id='other' style='display:block;width:50px;height:20px'></scene-3d></body>");
        try (View v = view(two)) {
            Scene s = scene(v), o = find(v, "other").orElseThrow();
            assertNotSame(s, o);
            assertThrows(IllegalArgumentException.class, () -> s.add(o.createGroup()));
            assertThrows(IllegalArgumentException.class, () -> s.createMesh(o.createBoxGeometry(1, 1, 1), s.createMaterial()));
            assertThrows(IllegalArgumentException.class, () -> s.createMesh(s.createBoxGeometry(1, 1, 1), o.createMaterial()));
            assertThrows(IllegalArgumentException.class, () -> s.setCamera(o.createPerspectiveCamera(50, 0.1, 10)));
            assertThrows(IllegalArgumentException.class, () -> s.createRaycaster().intersect(o));
        }
    }

    // ---------------------------------------------------------------- 文書の物

    @Test
    void documentElementsAreTheSameKindOfObjectButTheDocumentOwnsTheirPlace() {
        try (View v = view(PAGE)) {
            v.frame(0, true);
            Scene s = scene(v);
            Mesh doc = (Mesh) s.getObjectByName("doc");
            assertEquals(List.of(doc), s.getChildren());
            at(-1.4, 0, 0, doc.getPosition(new Vector3()));
            assertEquals(0x00FF00, doc.getMaterial().getColor());
            assertThrows(IllegalStateException.class, doc::dispose);
            assertThrows(IllegalStateException.class, doc::removeFromParent);
            assertThrows(IllegalStateException.class, () -> s.createGroup().add(doc));
            assertThrows(IllegalStateException.class, () -> doc.setGeometry(s.createBoxGeometry(1, 1, 1)));

            Mesh rider = box(s, 0.3, 0xFF0000); // 文書の物に子を足せて、属性が変わっても残る
            doc.add(rider);
            v.window().getDocument().getElementById("doc").setAttribute("position", "1 0 0");
            v.frame(16, false);
            at(1, 0, 0, rider.getWorldPosition(new Vector3()));
            assertSame(doc, rider.getParent());

            v.window().getDocument().getElementById("doc").remove();
            v.frame(32, false);
            assertTrue(doc.isDisposed());
            assertTrue(rider.isDisposed(), "文書の物の子は一緒に消える");
        }
    }

    @Test
    void theSceneEndsWhenItsElementLeavesTheDocument() {
        List<io.github.bulixengine.host.ErrorReport> errors = new ArrayList<>();
        try (View v = BulixEngine.html(EMPTY).size(200, 130).extension(OfficialExtensions.scene3d()).onError(errors::add).build()) {
            Scene s = scene(v);
            Mesh m = box(s, 1, 0xFFFFFF);
            int[] ticks = {0};
            s.setAnimationLoop(t -> ticks[0]++);
            v.frame(0, true);
            v.frame(16, false);
            int before = ticks[0];
            assertTrue(before > 0);
            var element = s.getElement();
            element.remove();
            v.frame(32, false);
            int atEnd = ticks[0];
            v.frame(48, true);
            v.frame(64, true);
            assertEquals(atEnd, ticks[0], "場面が終わると時刻の呼び出しも止まる");
            assertEquals(List.of(), errors, "終わった場面の時計は、例外を残さずに止まる");
            assertTrue(s.isDisposed());
            assertTrue(m.isDisposed());
            assertThrows(IllegalStateException.class, s::createGroup);
            assertThrows(IllegalStateException.class, () -> s.setBackground(0));
            assertThrows(IllegalStateException.class, () -> s.pick(5, 5));
            v.window().getDocument().getBody().appendChild(element);
            v.frame(80, true);
            assertNotSame(s, scene(v), "戻した要素は新しい場面");
            assertEquals(List.of(), scene(v).getChildren());
        }
    }

    // ---------------------------------------------------------------- 姿勢

    @Test
    void transformsComposeLikeTheMathClasses() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            Group p = s.createGroup(), c = s.createGroup();
            s.add(p);
            p.add(c);
            p.setPosition(1, 2, 3);
            p.setRotation(0.3, -0.7, 1.1);
            p.setScale(2);
            c.setPosition(new Vector3(-1, 0.5, 2));
            c.setQuaternion(new Quaternion().setFromAxisAngle(new Vector3(1, 1, 0), 0.8));
            c.setScale(1, 2, 3);
            Matrix4 want = new Matrix4().compose(new Vector3(1, 2, 3), new Quaternion().setFromRotation(0.3, -0.7, 1.1), new Vector3(2, 2, 2))
                    .multiply(new Matrix4().compose(new Vector3(-1, 0.5, 2), new Quaternion().setFromAxisAngle(new Vector3(1, 1, 0), 0.8), new Vector3(1, 2, 3)));
            Matrix4 got = c.getWorldMatrix(new Matrix4());
            for (int i = 0; i < 16; i++) assertEquals(want.get(i % 4, i / 4), got.get(i % 4, i / 4), 1e-5, i + ": " + got);

            c.setQuaternion(new Quaternion());
            c.rotateX(0.4);
            c.rotateY(0.5);
            c.rotateZ(0.6);
            Quaternion turned = new Quaternion().setFromAxisAngle(new Vector3(1, 0, 0), 0.4)
                    .multiply(new Quaternion().setFromAxisAngle(new Vector3(0, 1, 0), 0.5)).multiply(new Quaternion().setFromAxisAngle(new Vector3(0, 0, 1), 0.6));
            assertEquals(1, Math.abs(turned.dot(c.getQuaternion(new Quaternion()))), 1e-6);
            c.setPosition(0, 0, 0);
            c.translate(0, 0, 3);
            Vector3 along = new Vector3(0, 0, 3).applyQuaternion(turned);
            at(along.x(), along.y(), along.z(), c.getPosition(new Vector3()));
            assertThrows(IllegalArgumentException.class, () -> c.setPosition(Double.NaN, 0, 0));
        }
    }

    @Test
    void lookAtAimsTheFrontEvenUnderATurnedParent() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            Group p = s.createGroup();
            s.add(p);
            p.setPosition(3, -1, 2);
            p.setRotation(0.5, 1.2, -0.4);
            Object3D[] things = {s.createGroup(), s.createPerspectiveCamera(50, 0.1, 100), s.createSpotLight(0xFFFFFF, 1, 10, 0.5)};
            for (Object3D o : things) {
                p.add(o);
                o.setPosition(1, 1, 1);
                Vector3 target = new Vector3(-4, 2, 5);
                o.lookAt(target);
                Matrix4 m = o.getWorldMatrix(new Matrix4());
                Vector3 want = target.copy().sub(o.getWorldPosition(new Vector3())).normalize();
                double sign = o instanceof Group && !(o instanceof Camera) && !(o instanceof Light) ? 1 : -1;
                Vector3 front = new Vector3(m.get(0, 2), m.get(1, 2), m.get(2, 2)).multiply(sign).normalize();
                assertEquals(1, front.dot(want), 1e-5, o.getClass().getSimpleName());
                assertTrue(m.get(1, 1) > 0, "上は +Y");
            }
        }
    }

    // ---------------------------------------------------------------- カメラとライト

    @Test
    void aChosenCameraReplacesTheDocumentsAndFallsBackWhenDisposed() {
        try (View v = view(PAGE)) {
            Scene s = scene(v);
            Mesh m = box(s, 1, 0xFF0000);
            v.frame(0, true);
            int doc = px(v, 80, 60);
            assertNull(s.getCamera());
            PerspectiveCamera cam = s.createPerspectiveCamera(40, 0.1, 100);
            cam.setPosition(0, 0, 4);
            cam.lookAt(0, 10, 4.0001); // 真上: 何も写らない
            s.setCamera(cam);
            assertSame(cam, s.getCamera());
            v.frame(16, false);
            assertEquals(0xFF101820, px(v, 80, 60));
            cam.lookAt(0, 0, 0);
            v.frame(32, false);
            assertTrue(r(px(v, 80, 60)) > 100);
            assertSame(m, s.pick(80, 60).object(), "当たりも同じカメラ");
            Group rig = s.createGroup(); // 親に載せたカメラは、親を動かせば動く
            s.add(rig);
            rig.add(cam);
            rig.setPosition(50, 0, 0);
            v.frame(48, false);
            assertEquals(0xFF101820, px(v, 80, 60));
            cam.dispose();
            assertNull(s.getCamera());
            v.frame(64, false);
            assertEquals(doc, px(v, 80, 60), "捨てたカメラは文書のカメラへ戻る");
        }
    }

    @Test
    void anOrthographicCameraKeepsSizesAtAnyDistance() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            Mesh m = s.createMesh(s.createBoxGeometry(1, 1, 1), s.createMaterial().setUnlit(true));
            s.add(m);
            OrthographicCamera cam = s.createOrthographicCamera(4, 0.1, 100);
            cam.setPosition(0, 0, 10);
            s.setCamera(cam);
            int[] widths = new int[2];
            for (int i = 0; i < 2; i++) {
                m.setPosition(0, 0, i * -40);
                v.frame(i * 16, true);
                for (int x = 0; x < 100; x++) if (r(px(v, x, 50)) > 128) widths[i]++;
            }
            assertEquals(25, widths[0], 1, "4 のうち 1 = 100 px の 1/4");
            assertEquals(widths[0], widths[1]);
            assertNotNull(s.pick(50, 50));
            assertNull(s.pick(65, 50));
            cam.dolly(0.5);
            assertEquals(2, cam.getHeight(), 1e-6);
            assertNotNull(s.pick(65, 50));
        }
    }

    @Test
    void orbitTurnsACameraAroundThePointItLooksAt() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            PerspectiveCamera cam = s.createPerspectiveCamera(40, 0.1, 100);
            cam.setPosition(1, 2, 8);
            cam.lookAt(1, 2, 3);
            cam.orbit(Math.PI / 2, 0);
            at(6, 2, 3, cam.getWorldPosition(new Vector3()));
            cam.dolly(2);
            at(11, 2, 3, cam.getWorldPosition(new Vector3()));
            assertEquals(40, cam.getFov(), 1e-4);
            cam.setFov(60);
            cam.setClipping(1, 50);
            assertEquals(60, cam.getFov(), 1e-4);
            assertEquals(1, cam.getNear());
            assertEquals(50, cam.getFar());
            assertThrows(IllegalArgumentException.class, () -> cam.setFov(180));
            assertThrows(IllegalArgumentException.class, () -> cam.setClipping(0, 1));
        }
    }

    @Test
    void lightsJoinTheDocumentsAndReplaceTheDefault() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            box(s, 2, 0xFFFFFF);
            v.frame(0, true);
            assertTrue(r(px(v, 50, 50)) > 30, "ライトが 1 つも無ければ既定のライト");
            AmbientLight ambient = s.createAmbientLight(0xFF0000, 0.5);
            assertEquals(0xFF0000, ambient.getColor());
            s.add(ambient);
            v.frame(16, false);
            int red = px(v, 50, 50);
            assertTrue(r(red) > 60 && g(red) == 0, "環境光だけ: " + Integer.toHexString(red));
            DirectionalLight sun = s.createDirectionalLight(0x00FF00, 1);
            s.add(sun);
            v.frame(32, false);
            assertEquals(0, g(px(v, 50, 50)), "真下への光は手前の面に当たらない");
            sun.setDirection(0, 0, -1);
            v.frame(48, false);
            assertTrue(g(px(v, 50, 50)) > 100, "手前から照らす");
            sun.setVisible(false);
            PointLight lamp = s.createPointLight(0x0000FF, 6, 8);
            lamp.setPosition(0, 0, 2.5);
            s.add(lamp);
            v.frame(64, false);
            int blue = px(v, 50, 50);
            assertTrue(b(blue) > 60 && g(blue) == 0, Integer.toHexString(blue));
            lamp.removeFromParent();
            SpotLight spot = s.createSpotLight(0x0000FF, 6, 8, 0.2);
            spot.setPosition(0, 0, 3);
            spot.setDirection(0, 0, -1);
            spot.setPenumbra(0.5);
            assertEquals(0.2, spot.getAngle(), 1e-6);
            assertEquals(0.5, spot.getPenumbra(), 1e-6);
            s.add(spot);
            v.frame(80, false);
            assertTrue(b(px(v, 50, 50)) > 60, "円錐の中");
            spot.lookAt(3, 0, 1);
            v.frame(96, false);
            assertEquals(0, b(px(v, 50, 50)), "そっぽを向いた円錐の外");
            assertThrows(IllegalArgumentException.class, () -> spot.setAngle(2));
            assertThrows(IllegalArgumentException.class, () -> spot.setIntensity(-1));
        }
    }

    // ---------------------------------------------------------------- 形と材質

    @Test
    void aCustomGeometryGetsNormalsAndFollowsItsArrays() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            s.setBackground(0xFF101820);
            BufferGeometry g = s.createBufferGeometry();
            assertThrows(IllegalStateException.class, () -> s.createMesh(g, s.createMaterial()), "position が無い");
            assertThrows(IllegalArgumentException.class, () -> g.setAttribute("position", new BufferAttribute(new float[4], 2)));
            assertThrows(IllegalArgumentException.class, () -> g.setAttribute("weight", new BufferAttribute(new float[3], 3)));
            float[] at = {-1, -1, 0, 1, -1, 0, 1, 1, 0, -1, 1, 0};
            int[] index = {0, 1, 2, 0, 2, 9};
            g.setAttribute("position", new BufferAttribute(at, 3)).setIndex(index);
            assertThrows(IllegalArgumentException.class, () -> s.createMesh(g, s.createMaterial()), "範囲の外の番号");
            index[5] = 3;
            Mesh m = s.createMesh(g, s.createMaterial());
            assertSame(g, m.getGeometry());
            assertFalse(g.isFrozen());
            assertSame(index, g.getIndex());
            assertNull(g.getAttribute("normal"));
            s.add(m);
            DirectionalLight front = s.createDirectionalLight(0xFFFFFF, 1);
            front.setDirection(0, 0, -1);
            s.add(front);
            v.frame(0, true);
            assertTrue(r(px(v, 50, 50)) > 100, "求めた法線で照らされる");
            assertSame(m, s.pick(50, 50).object());

            for (int i = 0; i < at.length; i += 3) at[i] += 5; // 配列を書き換えただけでは変わらない
            assertFalse(v.frame(16, false));
            g.update();
            assertTrue(v.frame(32, false), "取り込むと描き直す");
            assertEquals(0xFF101820, px(v, 50, 50));
            assertNull(s.pick(50, 50), "当たりも新しい形");
            for (int i = 0; i < at.length; i += 3) at[i] -= 5;
            at[1] = Float.NaN;
            assertThrows(IllegalArgumentException.class, g::update);
            assertFalse(v.frame(48, false), "断ったら前のまま");
            at[1] = -1;
            g.update(4, 3); // 頭の三角形だけ（右下の半分）
            v.frame(64, false);
            assertTrue(r(px(v, 60, 60)) > 100);
            assertEquals(0xFF101820, px(v, 40, 40));
            g.update(0, 0);
            v.frame(80, false);
            assertEquals(0xFF101820, px(v, 60, 60), "空の形は何も描かない");
            g.setAttribute("uv", new BufferAttribute(new float[2], 2));
            assertThrows(IllegalArgumentException.class, g::update, "頂点の数が揃わない");

            BufferGeometry box = s.createBoxGeometry(1, 1, 1);
            m.setGeometry(box);
            assertSame(box, m.getGeometry());
            assertTrue(box.isFrozen());
            assertThrows(IllegalStateException.class, box::update);
            assertThrows(IllegalStateException.class, () -> box.setIndex(null));
            assertEquals(24, box.getAttribute("position").getCount());
            assertEquals(36, box.getIndex().length);
            assertEquals(1, box.getAttribute("color").getArray()[0]);
        }
    }

    @Test
    void disposedAssetsLeaveTheirUsersBehindAndNeverComeBack() {
        try (View v = view("<scene-3d id=\"view\" style=\"width:100px;height:100px\"><mesh-3d id=\"doc\" position=\"9 0 0\"></mesh-3d></scene-3d>")) {
            v.frame(0, true);
            Scene s = scene(v);
            s.setBackground(0xFF101820);
            BufferGeometry g = s.createBoxGeometry(2, 2, 2);
            Material red = s.createMaterial().setColor(0xFF0000).setUnlit(true);
            Mesh m = s.createMesh(g, red);
            s.add(m);
            v.frame(16, false);
            assertEquals(0xFFFF0000, px(v, 50, 50));
            g.dispose();
            g.dispose();
            assertNull(m.getGeometry());
            v.frame(32, false);
            assertEquals(0xFF101820, px(v, 50, 50));
            assertThrows(IllegalStateException.class, () -> m.setGeometry(g));
            assertThrows(IllegalStateException.class, () -> g.getAttribute("position"));
            BufferGeometry next = s.createBoxGeometry(2, 2, 2); // 番号を使い回しても、前の取っ手は生き返らない
            assertThrows(IllegalStateException.class, () -> m.setGeometry(g));
            m.setGeometry(next);
            red.dispose();
            red.dispose();
            assertNull(m.getMaterial());
            assertThrows(IllegalStateException.class, () -> red.setColor(1));
            Material green = s.createMaterial().setColor(0x00FF00).setUnlit(true);
            assertThrows(IllegalStateException.class, red::getColor);
            m.setMaterial(green);
            v.frame(48, false);
            assertEquals(0xFF00FF00, px(v, 50, 50));
            Mesh doc = (Mesh) s.getObjectByName("doc");
            assertThrows(IllegalStateException.class, () -> doc.getGeometry().dispose(), "文書の形");
            assertThrows(IllegalStateException.class, () -> doc.getMaterial().dispose(), "文書の材質");
        }
    }

    /** 画面いっぱいの板（+Z 向き）。値の配列は {@code null} でよい。 */
    private static BufferGeometry quad(Scene s, float[] uv, float[] color, float[] light) {
        BufferGeometry g = s.createBufferGeometry()
                .setAttribute("position", new BufferAttribute(new float[] {-3, -3, 0, 3, -3, 0, 3, 3, 0, -3, 3, 0}, 3)).setIndex(new int[] {0, 1, 2, 0, 2, 3});
        if (uv != null) g.setAttribute("uv", new BufferAttribute(uv, 2));
        if (color != null) g.setAttribute("color", new BufferAttribute(color, color.length / 4));
        if (light != null) g.setAttribute("light", new BufferAttribute(light, 2));
        return g;
    }

    @Test
    void vertexColorsAndLightLevelsShadeTheSurface() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            float c = 0x80 / 255f;
            float[] color = {1, c, 0, 1, c, 0, 1, c, 0, 1, c, 0}, light = new float[8];
            Material paint = s.createMaterial().setUnlit(true);
            BufferGeometry g = quad(s, null, color, light);
            s.add(s.createMesh(g, paint));
            v.frame(0, true);
            assertEquals(0xFFFF8000, px(v, 50, 50), "頂点の色は sRGB のまま出る");
            paint.setUnlit(false).setRoughness(1);
            s.add(s.createAmbientLight(0xFFFFFF, 1));
            v.frame(16, false);
            assertEquals(0xFF000000, px(v, 50, 50), "空の光もブロックの光も届かない所");
            for (int i = 0; i < 8; i += 2) light[i] = 1;
            g.update();
            v.frame(32, false);
            int sky = px(v, 50, 50);
            assertTrue(r(sky) > 230 && b(sky) < 60, Integer.toHexString(sky));
            for (int i = 0; i < 8; i++) light[i] = i % 2;
            g.update();
            v.frame(48, false);
            assertEquals(sky, px(v, 50, 50), "ブロックの光は初めは白・1");
            s.setBlockLight(0xFF0000, 1);
            v.frame(64, false);
            assertTrue(r(px(v, 50, 50)) > 230 && g(px(v, 50, 50)) == 0, "ブロックの光の色");
        }
    }

    @Test
    void toneMappingCompressesBrightColors() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            Mesh m = box(s, 2, 0x808080);
            m.getMaterial().setUnlit(true);
            s.add(m);
            v.frame(0, true);
            assertEquals(0xFF808080, px(v, 50, 50), "既定は値のまま");
            s.setToneMappingExposure(8);
            v.frame(16, false);
            assertEquals(0xFFFFFFFF, px(v, 50, 50), "1 を超えた値は頭打ち");
            s.setToneMapping(ToneMapping.ACES);
            v.frame(32, false);
            int aces = r(px(v, 50, 50));
            assertTrue(aces > 200 && aces < 255, "ACES は 1 を超えた値も白の手前へ収める: " + aces);
            s.setToneMapping(ToneMapping.NONE);
            s.setToneMappingExposure(1);
            v.frame(48, false);
            assertEquals(0xFF808080, px(v, 50, 50));
        }
    }

    @Test
    void fogFadesObjectsButNotTheBackground() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            s.setBackground(0xFF101820);
            Mesh m = box(s, 2, 0xFF0000);
            m.getMaterial().setUnlit(true);
            s.add(m);
            s.setFog(0x4080C0, 1, 2);
            v.frame(0, true);
            assertEquals(0xFF4080C0, px(v, 50, 50), "far より遠い物は霧の色");
            assertEquals(0xFF101820, px(v, 2, 2), "背景はそのまま");
            s.setFog(0x4080C0, 50, 60);
            v.frame(16, false);
            assertEquals(0xFFFF0000, px(v, 50, 50));
            s.setFog(0x4080C0, 1, 2);
            s.clearFog();
            v.frame(32, false);
            assertEquals(0xFFFF0000, px(v, 50, 50));
            assertThrows(IllegalArgumentException.class, () -> s.setFog(0, 5, 5));
            assertThrows(IllegalArgumentException.class, () -> s.setToneMappingExposure(-1));
            s.setToneMappingExposure(0);
            v.frame(48, false);
            assertEquals(0xFF000000, px(v, 50, 50), "倍率 0 は真っ暗");
        }
    }

    @Test
    void anAtlasTileFillsItsFaceWithoutBleeding() {
        TextureAtlas atlas = new TextureAtlas(2, 3);
        int[] tiles = new int[3];
        int[] fill = {0xFFFF0000, 0xFF00FF00, 0x00000000};
        for (int i = 0; i < 3; i++) {
            int[] t = new int[4];
            java.util.Arrays.fill(t, fill[i]);
            tiles[i] = atlas.add(t);
        }
        assertThrows(IllegalStateException.class, () -> atlas.add(new int[4]));
        assertThrows(IllegalArgumentException.class, () -> new TextureAtlas(1024, 100));
        for (TextureFilter filter : TextureFilter.values()) {
            for (int i = 0; i < 3; i++) {
                try (View v = view(EMPTY)) {
                    Scene s = scene(v);
                    s.setBackground(0xFF101820);
                    int t = tiles[i];
                    float[] uv = {atlas.u(t, 0), atlas.v(t, 1), atlas.u(t, 1), atlas.v(t, 1), atlas.u(t, 1), atlas.v(t, 0), atlas.u(t, 0), atlas.v(t, 0)};
                    Texture image = atlas.createTexture(s).withFilter(filter);
                    assertEquals(filter, image.getFilter());
                    assertSame(image, image.withFilter(filter));
                    s.add(s.createMesh(quad(s, uv, null, null), s.createMaterial().setUnlit(true).setMap(image).setAlphaTest(0.5)));
                    v.frame(0, true);
                    int expected = i == 2 ? 0xFF101820 : fill[i];
                    for (int y = 1; y < 100; y += 7) for (int x = 1; x < 100; x += 7) assertEquals(expected, px(v, x, y), filter + " " + i + " " + x + "," + y);
                }
            }
        }
    }

    @Test
    void materialsAreSharedAndEditedInPlace() throws Exception {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            Material red = s.createMaterial().setColor(0xFF0000).setUnlit(true);
            Mesh m = s.createMesh(s.createBoxGeometry(2, 2, 2), red);
            s.add(m);
            v.frame(0, true);
            assertEquals(0xFFFF0000, px(v, 50, 50));
            red.setColor(new Color(0, 0, 1));
            assertTrue(v.frame(16, false), "材質の変更で描き直す");
            assertEquals(0xFF0000FF, px(v, 50, 50));
            red.setTransparent(true).setOpacity(0.5);
            assertEquals(0.5, red.getOpacity(), 0.01);
            v.frame(32, false);
            assertEquals(188, b(px(v, 50, 50)), 1, "黒い背景と光の量で半分ずつ");
            red.setTransparent(false).setAlphaTest(0.6);
            assertEquals(0.6, red.getAlphaTest(), 1e-6);
            v.frame(40, false);
            assertEquals(0, b(px(v, 50, 50)), "不透明さ 0.5 は切り抜かれる");
            red.setAlphaTest(0).setColor(0xFFFFFF);
            Texture t = s.createTexture(PngEncoder.encode(1, 1, new int[] {0xFF00FF00}));
            assertEquals(1, t.getWidth());
            red.setMap(t);
            assertSame(t, red.getMap());
            v.frame(48, false);
            assertEquals(0xFF00FF00, px(v, 50, 50));
            red.setMap(null).setMetalness(0.3).setRoughness(0.7).setEmissive(0x112233).setEmissiveIntensity(2).setDoubleSided(true).setMapRepeat(true);
            assertNull(red.getMap());
            assertEquals(0.3, red.getMetalness(), 1e-6);
            assertEquals(0.7, red.getRoughness(), 1e-6);
            assertEquals(0x112233, red.getEmissive());
            assertEquals(2, red.getEmissiveIntensity());
            assertTrue(red.isDoubleSided() && red.isMapRepeat() && red.isUnlit() && !red.isTransparent());
            assertSame(red, m.getMaterial());
            assertThrows(IllegalArgumentException.class, () -> red.setOpacity(1.5));
            assertThrows(IllegalArgumentException.class, () -> red.setEmissiveIntensity(5));
            assertThrows(IllegalArgumentException.class, () -> s.createTexture(new byte[] {1, 2, 3}));
            assertThrows(IllegalArgumentException.class, () -> s.createTexture(2, 2, new int[3]));
        }
    }

    // ---------------------------------------------------------------- glTF

    /** 名前のある節 2 つ（親子）と、三角形 1 つの .gltf。 */
    static byte[] gltf() {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(36).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        for (float f : new float[] {-1, -1, 0, 1, -1, 0, 0, 1, 0}) b.putFloat(f);
        String uri = "data:application/octet-stream;base64," + java.util.Base64.getEncoder().encodeToString(b.array());
        return ("{\"asset\":{\"version\":\"2.0\"},\"buffers\":[{\"byteLength\":36,\"uri\":\"" + uri + "\"}],"
                + "\"bufferViews\":[{\"buffer\":0,\"byteLength\":36}],"
                + "\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"}],"
                + "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0}}]}],"
                + "\"nodes\":[{\"name\":\"body\",\"children\":[1]},{\"name\":\"wing\",\"mesh\":0,\"translation\":[0,0,1]}],"
                + "\"scenes\":[{\"nodes\":[0]}]}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    @Test
    void aGltfModelIsAGroupOfNamedObjects() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            Group model = s.loadGltf(gltf());
            assertNull(model.getParent(), "読んだだけでは付かない");
            v.frame(0, true);
            assertNull(s.pick(50, 50));
            s.add(model);
            v.frame(16, false);
            Object3D wing = s.getObjectByName("wing");
            assertInstanceOf(Mesh.class, wing);
            assertSame(s.getObjectByName("body"), wing.getParent());
            assertSame(wing, s.pick(50, 50).object());
            assertNull(model.getObjectByName("tail"));
            wing.dispose(); // Java が読んだ物は 1 つずつ捨てられる
            assertNull(s.getObjectByName("wing"));
            model.dispose();
            assertEquals(List.of(), s.getChildren());
        }
    }

    @Test
    void replacingTheModelOfAnElementDropsItsShapes() {
        String uri = "data:model/gltf+json;base64," + java.util.Base64.getEncoder().encodeToString(gltf());
        try (View v = view("<scene-3d id='view' style='display:block;width:100px;height:100px'><mesh-3d id='m' src='" + uri + "'></mesh-3d></scene-3d>")) {
            v.frame(0, true);
            Scene s = scene(v);
            BufferGeometry old = ((Mesh) s.getObjectByName("wing")).getGeometry();
            assertThrows(IllegalStateException.class, old::dispose, "文書のモデルの形");
            Mesh mine = s.createMesh(old, s.createMaterial());
            s.add(mine);
            v.window().getDocument().getElementById("m").setAttribute("src", uri + "#2");
            v.frame(16, false);
            assertNull(s.getObjectByName("wing"), "読めない src は何も出さない");
            assertNull(mine.getGeometry(), "文書のモデルの形は、モデルと一緒に捨てる");
            assertThrows(IllegalStateException.class, () -> mine.setGeometry(old));
            v.window().getDocument().getElementById("m").setAttribute("src", uri);
            v.frame(32, false);
            BufferGeometry again = ((Mesh) s.getObjectByName("wing")).getGeometry();
            assertNotSame(old, again);
            assertEquals(3, again.getAttribute("position").getCount());
            assertThrows(IllegalStateException.class, old::getIndex, "番号を使い回しても、前の取っ手は生き返らない");
        }
    }

    @Test
    void aBadGltfIsRejectedAndTheSceneIsUntouched() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            assertThrows(IllegalArgumentException.class, () -> s.loadGltf(new byte[] {1, 2, 3, 4}));
            assertThrows(IllegalArgumentException.class, () -> s.loadGltf("{}".getBytes()));
            assertEquals(List.of(), s.getChildren());
            v.frame(0, true);
            assertNull(s.pick(50, 50));
        }
    }

    // ---------------------------------------------------------------- 当たり・時刻・描き直し

    @Test
    void pickRespectsTwoDElementsAboveTheScene() {
        String covered = PAGE.replace("left:150px", "left:85px").replace("top:10px;width:40px", "top:50px;width:40px");
        try (View v = view(covered)) {
            Scene s = scene(v);
            Mesh m = box(s, 1.2, 0xFF0000);
            v.frame(0, true);
            Intersection hit = s.pick(75, 60);
            assertSame(m, hit.object());
            assertEquals(0.6, hit.z(), 1e-3, "手前の面");
            assertNull(s.pick(90, 60), "2D の要素が上にある");
            assertNull(s.pick(25, 15), "角は外れ");
            assertNull(s.pick(180, 120), "場面の外");
        }
    }

    @Test
    void aRaycasterFindsEveryObjectOnTheRayInOrder() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            Mesh near = box(s, 1, 0xFFFFFF), far = box(s, 1, 0xFFFFFF), aside = box(s, 1, 0xFFFFFF);
            Group g = s.createGroup();
            s.add(g);
            g.add(far);
            far.setPosition(0, 0, -5);
            aside.setPosition(4, 0, 0);
            Raycaster ray = s.createRaycaster().set(new Vector3(0, 0, 10), new Vector3(0, 0, -2));
            List<Intersection> hits = ray.intersect(s);
            assertEquals(List.of(near, far), hits.stream().map(Intersection::object).toList());
            assertEquals(9.5, hits.get(0).distance(), 1e-5, "向きの長さは距離に効かない");
            assertEquals(14.5, hits.get(1).distance(), 1e-5);
            assertEquals(List.of(far), ray.intersect(g).stream().map(Intersection::object).toList(), "部分木だけ");
            assertEquals(1, ray.setFar(12).intersect(s).size());
            v.frame(0, true);
            assertSame(near, s.createRaycaster().setFromCamera(0, 0).intersect(s).getFirst().object());
            assertThrows(IllegalArgumentException.class, () -> ray.set(new Vector3(), new Vector3()));
            s.getElement().setAttribute("style", "display:none");
            v.frame(16, false);
            assertThrows(IllegalStateException.class, () -> s.createRaycaster().setFromCamera(0, 0), "配置されていない");
        }
    }

    @Test
    void theAnimationLoopRunsOnTheViewsClock() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            List<Double> times = new ArrayList<>();
            Mesh m = box(s, 1, 0xFFFFFF);
            s.setAnimationLoop(t -> {
                times.add(t);
                m.setRotation(0, t / 1000, 0);
            });
            v.frame(0, true);
            for (int i = 1; i <= 4; i++) assertTrue(v.frame(i * 100, false), "回している間は描き直す");
            assertTrue(times.size() >= 4, times.toString());
            for (int i = 1; i < times.size(); i++) assertEquals(100, times.get(i) - times.get(i - 1), 1e-6, times.toString());
            s.setAnimationLoop(null);
            int n = times.size();
            v.frame(500, false);
            assertFalse(v.frame(600, false), "やめたら静止する");
            assertEquals(n, times.size());
        }
    }

    @Test
    void aStaticSceneIsNotRedrawnButAnApiChangeIs() {
        try (View v = view(PAGE)) {
            Scene s = scene(v);
            assertTrue(v.frame(0, false));
            assertFalse(v.frame(16, false), "静止した 3D は描き直さない");
            assertNotEquals(0, v.untilNextFrameMs());
            Mesh m = box(s, 1, 0xFFFFFF);
            List<Runnable> changes = List.of(() -> m.setRotation(0, 0.5, 0), () -> m.setVisible(false), () -> s.setBackground(0xFF0000FF),
                    () -> s.setBloom(0.8, 0.5, 6), s::clearBloom, () -> m.getMaterial().setColor(0x123456),
                    () -> s.add(s.createAmbientLight(0xFFFFFF, 1)), () -> m.setVisible(true), m::dispose);
            assertEquals(0, v.untilNextFrameMs(), "足したら次のフレームが要る");
            assertTrue(v.frame(32, false));
            long t = 48;
            for (int i = 0; i < changes.size(); i++) {
                assertFalse(v.frame(t += 16, false), "変更の間は静止 " + i);
                changes.get(i).run();
                assertEquals(0, v.untilNextFrameMs(), "変更 " + i);
                assertTrue(v.frame(t += 16, false), "変更 " + i);
            }
        }
    }
}
