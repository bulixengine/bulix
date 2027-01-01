package io.github.bulixengine.api.scene3d;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.OfficialExtensions;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.scene3d.camera.OrthographicCamera;
import io.github.bulixengine.api.scene3d.camera.PerspectiveCamera;
import io.github.bulixengine.api.scene3d.material.BufferAttribute;
import io.github.bulixengine.api.scene3d.material.BufferGeometry;
import io.github.bulixengine.api.scene3d.material.Material;
import io.github.bulixengine.api.scene3d.math.Vector3;
import io.github.bulixengine.spi.Extension;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 3D の物の寿命と持ち主（別の窓・別のビュー・終わった場面）を、公開 API だけで確かめる（rc.11 の前の見直し）。 */
class SceneLifetimeTest {
    private static final String PAGE = "<!DOCTYPE html><body style='margin:0'><viewport-3d id='v' style='display:block;width:200px;height:100px'></viewport-3d>";

    private static View view(Extension extension) {
        return BulixEngine.html(PAGE).size(400, 300).extension(extension).manualTime().build();
    }

    private static View view() { return view(OfficialExtensions.scene3d()); }

    private static Scene3D api(View v) { return v.extensions().require(Scene3D.class); }

    private static Viewport3D window(View v) { return api(v).viewport("v").orElseThrow(); }

    private static Scene scene(View v) {
        Scene s = api(v).createScene();
        window(v).setScene(s);
        OrthographicCamera c = s.createOrthographicCamera(5, 0.1, 5);
        s.add(c);
        window(v).setCamera(c);
        return s;
    }

    /** 親の板の要素を外すと、子の板も {@code dispose} と同じに片付き、番号を使い回した別の物を後から巻き込まない。 */
    @Test
    void removingAPanelElementNeverDisposesAnUnrelatedObject() {
        try (View v = view()) {
            Scene s = scene(v);
            Panel3D parent = s.createPanel(), child = s.createPanel();
            HTMLElement pe = (HTMLElement) parent.getElement(), ce = (HTMLElement) child.getElement();
            pe.setInnerHTML("<div>parent</div>");
            ce.setInnerHTML("<div>child</div>");
            s.add(parent);
            parent.add(child);
            v.frame(0, true);
            pe.remove();
            v.frame(16, true);
            assertTrue(parent.isDisposed());
            assertTrue(child.isDisposed());
            assertNull(ce.getParentNode(), "子の板の要素も外れる");
            List<Group> others = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                others.add(s.createGroup());
                s.add(others.get(i));
            }
            ce.remove();
            v.frame(32, true);
            v.frame(48, true);
            for (Group g : others) assertFalse(g.isDisposed(), "番号を使い回した別の物");
        }
    }

    /** カメラの遠い面より奥の物は描かれないので、選べず、クリックも届かない。 */
    @Test
    void whatIsBeyondTheFarPlaneCannotBePicked() {
        try (View v = view()) {
            Scene s = scene(v);
            Mesh m = s.createMesh(s.createBoxGeometry(1, 1, 1), s.createMaterial());
            s.add(m);
            int[] clicks = {0};
            m.addEventListener("click", e -> clicks[0]++);
            for (boolean perspective : new boolean[] {false, true}) {
                if (perspective) {
                    PerspectiveCamera c = s.createPerspectiveCamera(50, 0.1, 5);
                    s.add(c);
                    window(v).setCamera(c);
                }
                clicks[0] = 0;
                int t = perspective ? 1000 : 0;
                for (int z : new int[] {-2, -10, -4}) {
                    m.setPosition(0, 0, z);
                    v.frame(t += 16, true);
                    assertEquals(z != -10, window(v).pick(100, 50) != null, "z=" + z);
                    click(v);
                }
                assertEquals(2, clicks[0]);
            }
        }
    }

    private static void click(View v) {
        v.input().dispatch(HostInput.pointerMove(100, 50));
        v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
        v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
    }

    /** 別のビューの窓を渡すと断り、渡した側の窓は何も変わらない。 */
    @Test
    void aViewportOfAnotherViewIsRefusedAndLeftAlone() {
        try (View a = view(); View b = view()) {
            Scene s = scene(b);
            Viewport3D shown = window(b);
            b.frame(0, true);
            Raycaster foreign = api(a).createScene().createRaycaster();
            assertThrows(IllegalArgumentException.class, () -> foreign.setFromCamera(shown, 0, 0));
            assertSame(shown, window(b));
            assertSame(s, window(b).getScene());
        }
    }

    /** 1 つの拡張の実体を 2 つのビューに渡しても、サービスはそれぞれのビューのもの。 */
    @Test
    void oneExtensionCanServeTwoViews() {
        Extension shared = OfficialExtensions.scene3d();
        try (View a = view(shared); View b = view(shared)) {
            assertNotSame(window(a).getElement(), window(b).getElement());
            assertSame(a.window().getDocument().getElementById("v"), window(a).getElement());
            assertSame(b.window().getDocument().getElementById("v"), window(b).getElement());
        }
    }

    /** 場面を終えると、形・材質・動きの取っ手も終わる（書いても黙って捨てられることはない）。 */
    @Test
    void assetsEndWithTheirScene() {
        try (View v = view()) {
            Scene s = scene(v);
            Group g = s.createGroup();
            s.add(g);
            BufferGeometry box = s.createBoxGeometry(1, 1, 1), own = s.createBufferGeometry();
            own.setAttribute("position", new BufferAttribute(new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0}, 3)).update();
            Material red = s.createMaterial();
            AnimationMixer mixer = s.createAnimationMixer(g);
            assertNotNull(s.createTexture(1, 1, new int[] {-1}));
            s.dispose();
            assertThrows(IllegalStateException.class, () -> own.setIndex(new int[] {0, 1, 2}));
            assertThrows(IllegalStateException.class, own::update);
            assertThrows(IllegalStateException.class, () -> box.getAttribute("position"));
            assertThrows(IllegalStateException.class, () -> red.setColor(0xFF0000));
            assertThrows(IllegalStateException.class, () -> s.createTexture(1, 1, new int[] {-1}));
            assertThrows(IllegalStateException.class, () -> mixer.setTimeScale(2));
            own.dispose();
            red.dispose();
        }
    }

    /** 座標の変換を断るときは、渡された点を書き換えない。 */
    @Test
    void aRefusedConversionLeavesThePointAlone() {
        try (View v = view()) {
            v.frame(0, true);
            Vector3 p = new Vector3(20, 30, 0.5);
            assertThrows(IllegalStateException.class, () -> window(v).documentToWorld(p));
            assertThrows(IllegalStateException.class, () -> window(v).worldToDocument(p));
            assertEquals(new Vector3(20, 30, 0.5), p);
        }
    }

    /** 閉じたビューの取っ手をホストが持っていても、最後に読んだフレームの写しは残らない。 */
    @Test
    void aClosedViewLetsGoOfTheLastFrame() throws InterruptedException {
        View v = view();
        scene(v);
        v.frame(0, true);
        List<java.lang.ref.WeakReference<Object>> frames = List.of(new java.lang.ref.WeakReference<>(v.frames().committed().orElseThrow()),
                new java.lang.ref.WeakReference<>(v.frames().drawn().orElseThrow()));
        v.close();
        for (int i = 0; i < 50 && frames.stream().anyMatch(f -> f.get() != null); i++) {
            System.gc();
            Thread.sleep(5);
        }
        for (var f : frames) assertNull(f.get());
        assertTrue(v.frames().committed().isEmpty());
    }

    /** 終わった場面の取っ手を持っていても、形の置き場（ヒープの外のメモリ）は残らない。 */
    @Test
    void aDisposedSceneReleasesItsGeometryMemory() throws InterruptedException {
        try (View v = view()) {
            List<Scene> kept = new ArrayList<>();
            long before = directMemory(); // 同じ JVM のほかの試験が使っている分は数えない
            for (int i = 0; i < 64; i++) {
                Scene s = api(v).createScene();
                s.createSphereGeometry(1, 512, 256); // 約 10 MB
                kept.add(s);
                s.dispose();
            }
            long grown = directMemory() - before;
            for (int i = 0; i < 100 && grown >= 200L << 20; i++) { // 手放したメモリは、GC の後に別のスレッドが返す
                Thread.sleep(10);
                grown = directMemory() - before;
            }
            assertTrue(grown < 200L << 20, kept.size() + " 個の終わった場面で " + (grown >> 20) + " MB 増えた");
        }
    }

    private static long directMemory() {
        System.gc();
        return java.lang.management.ManagementFactory.getPlatformMXBeans(java.lang.management.BufferPoolMXBean.class).stream()
                .filter(b -> b.getName().equals("direct")).mapToLong(java.lang.management.BufferPoolMXBean::getMemoryUsed).sum();
    }
}
