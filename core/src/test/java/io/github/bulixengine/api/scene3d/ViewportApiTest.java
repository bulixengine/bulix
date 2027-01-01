package io.github.bulixengine.api.scene3d;

import static io.github.bulixengine.api.scene3d.SceneApiTest.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.ErrorReport;
import io.github.bulixengine.api.OfficialExtensions;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.scene3d.camera.OrthographicCamera;
import io.github.bulixengine.api.scene3d.camera.PerspectiveCamera;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** BX-213: 世界 {@link Scene} と窓 {@link Viewport3D} の対応・寿命。1 つの世界を何枚の窓でも映し、窓は世界の寿命を決めない。 */
class ViewportApiTest {
    /** 100 × 100 の窓を横に 2 枚。 */
    private static final String TWO = "<html><body style='margin:0;display:flex'><viewport-3d id='view' style='width:100px;height:100px'></viewport-3d>"
            + "<viewport-3d id='b' style='width:100px;height:100px'></viewport-3d></body></html>";

    private static Viewport3D second(View v) { return api(v).viewport("b").orElseThrow(); }

    private static Element element(View v, String id) { return v.window().getDocument().getElementById(id); }

    private static Mesh flat(Scene s, double size, int rgb) {
        Mesh m = box(s, size, rgb);
        m.getMaterial().setUnlit(true);
        return m;
    }

    @Test
    void anElementAlwaysHasTheSameViewport() {
        try (View v = view(TWO)) {
            assertTrue(api(v).viewport("nope").isEmpty());
            assertTrue(api(v).viewport(null).isEmpty());
            assertTrue(view(PAGE).extensions().require(Scene3D.class).viewport("cover").isEmpty(), "窓の要素でない");
            Viewport3D w = window(v);
            assertSame(w, window(v));
            assertNotSame(w, second(v));
            assertSame(element(v, "view"), w.getElement());
            assertNull(w.getScene());
            assertNull(w.getCamera());
            assertNull(w.pick(50, 50));
            v.frame(0, true);
            assertSame(w, window(v), "描いた後も同じ窓");
            Element e = w.getElement();
            e.remove();
            assertTrue(api(v).viewport("view").isEmpty(), "文書に無い");
            v.frame(16, true);
            v.window().getDocument().getBody().appendChild(e);
            assertSame(w, window(v), "戻しても同じ窓");
        }
    }

    @Test
    void oneSceneInTwoViewportsWithTheirOwnCamerasAndLooks() {
        try (View v = view(TWO)) {
            Scene s = scene(v);
            second(v).setScene(s);
            assertSame(s, second(v).getScene());
            Mesh m = flat(s, 1, 0x808080);
            OrthographicCamera near = s.createOrthographicCamera(2, 0.1, 100), far = s.createOrthographicCamera(8, 0.1, 100);
            for (Camera c : List.of(near, far)) c.setPosition(0, 0, 10);
            window(v).setCamera(near);
            second(v).setCamera(far);
            second(v).setToneMappingExposure(8);
            assertTrue(v.frame(0, true));
            assertEquals(0xFF808080, px(v, 70, 50));
            assertEquals(0xFF000000, px(v, 170, 50), "遠い方の窓では小さい");
            assertEquals(0xFFFFFFFF, px(v, 150, 50), "仕上げは窓ごと");
            assertSame(m, window(v).pick(70, 50).object());
            assertNull(second(v).pick(70, 50), "ほかの窓の中の点");
            assertNull(second(v).pick(170, 50));
            assertSame(m, second(v).pick(150, 50).object());

            m.getMaterial().setColor(0x0000FF);
            assertTrue(v.frame(16, false), "世界の変化は両方の窓を描き直す");
            assertEquals(0xFF0000FF, px(v, 70, 50));
            assertEquals(0xFF0000FF, px(v, 150, 50));
            assertFalse(v.frame(32, false));
            second(v).setCamera(near);
            assertTrue(v.frame(48, false), "カメラの変化は描き直す");
            assertEquals(0xFF0000FF, px(v, 170, 50));
        }
    }

    @Test
    void theClockAdvancesOncePerFrameForAnyNumberOfViewports() {
        try (View v = view(TWO)) {
            Scene s = scene(v);
            Group g = s.createGroup();
            s.add(g);
            List<Double> times = new ArrayList<>();
            s.setAnimationLoop(t -> {
                times.add(t);
                g.rotateY(0.1);
            });
            second(v).setScene(s);
            v.frame(0, true);
            for (int i = 1; i <= 5; i++) assertTrue(v.frame(i * 100, false) || i > 0);
            assertEquals(times.size(), times.stream().distinct().count(), "1 フレームに 1 度: " + times);
            int before = times.size();
            element(v, "view").remove();
            element(v, "b").remove();
            for (int i = 6; i <= 9; i++) v.frame(i * 100, false);
            assertEquals(before + 4, times.size(), "窓が 1 枚も無くても進む");
            assertFalse(s.isDisposed());
        }
    }

    @Test
    void aViewportThatComesBackShowsTheSameWorld() {
        try (View v = view(TWO)) {
            Scene s = scene(v);
            Viewport3D w = window(v);
            Mesh m = flat(s, 2, 0xFF0000);
            PerspectiveCamera camera = s.createPerspectiveCamera(40, 0.1, 100);
            camera.setPosition(0, 0, 6);
            w.setCamera(camera);
            v.frame(0, true);
            assertEquals(0xFFFF0000, px(v, 50, 50));
            Element e = w.getElement();
            e.remove();
            v.frame(16, false);
            assertFalse(m.isDisposed());
            assertNull(w.pick(50, 50));
            m.getMaterial().setColor(0x00FF00); // 外れている間も世界と窓を変えられる
            w.setToneMappingExposure(1);
            assertSame(camera, w.getCamera());
            v.window().getDocument().getBody().prepend(e);
            assertTrue(v.frame(32, false));
            assertEquals(0xFF00FF00, px(v, 50, 50));
            assertSame(m, w.pick(50, 50).object());
        }
    }

    @Test
    void createdViewportsKeepTheirSettingsUntilTheyAreMounted() {
        try (View v = view("<html><body style='margin:0'><div id='at'></div></body></html>")) {
            Scene s = api(v).createScene();
            s.setBackground(0xFF101820);
            Mesh m = flat(s, 2, 0xFF0000);
            m.addEventListener("click", e -> m.getMaterial().setColor(0x0000FF));
            Viewport3D w = api(v).createViewport();
            w.setScene(s);
            v.frame(0, true);
            assertEquals(0xFF000000, px(v, 50, 50), "文書に入れるまで映らない");
            element(v, "at").appendChild(w.getElement());
            v.frame(16, false);
            assertEquals(0xFF101820, px(v, 2, 2));
            assertEquals(0xFFFF0000, px(v, 150, 75), "大きさの既定は 300 × 150");
            v.input().dispatch(HostInput.pointerMove(150, 75));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            assertEquals(0x0000FF, m.getMaterial().getColor(), "受け手を先に足してあった窓も届く");
            Viewport3D other = api(v).mount(element(v, "at"));
            assertSame(element(v, "at"), other.getElement().getParentElement());
            assertThrows(NullPointerException.class, () -> api(v).mount(null));
        }
    }

    @Test
    void aViewportCanSwitchScenes() {
        try (View v = view(TWO)) {
            Scene s = scene(v), t = api(v).createScene();
            List<String> log = new ArrayList<>();
            flat(s, 2, 0xFF0000).addEventListener("click", e -> log.add("s"));
            flat(t, 2, 0x00FF00).addEventListener("click", e -> log.add("t"));
            Viewport3D w = window(v);
            w.setCamera(s.createPerspectiveCamera(20, 0.1, 100));
            w.setScene(t);
            assertNull(w.getCamera(), "別の場面のカメラは使えない");
            v.frame(0, true);
            assertEquals(0xFF00FF00, px(v, 50, 50));
            v.input().dispatch(HostInput.pointerMove(50, 50));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            assertEquals(List.of("t"), log);
            w.setScene(null);
            assertNull(w.getScene());
            assertTrue(v.frame(16, false));
            assertEquals(0xFF000000, px(v, 50, 50));
            assertFalse(t.isDisposed());
            Camera camera = t.createPerspectiveCamera(20, 0.1, 100);
            assertThrows(IllegalArgumentException.class, () -> w.setCamera(camera), "映していない場面のカメラ");
            w.setCamera(null);
        }
    }

    @Test
    void aSceneEndsOnlyWhenItIsDisposed() {
        List<ErrorReport> errors = new ArrayList<>();
        try (View v = BulixEngine.html(TWO).size(200, 130).clearColor(0xFF000000).extension(OfficialExtensions.scene3d()).onError(errors::add).build()) {
            Scene s = scene(v);
            second(v).setScene(s);
            Mesh m = flat(s, 2, 0xFF0000);
            m.addEventListener("pointerenter", e -> { });
            Panel3D p = s.createPanel();
            s.add(p);
            Element inPanel = p.getElement();
            int[] ticks = {0};
            s.setAnimationLoop(t -> {
                if (++ticks[0] == 3) s.dispose(); // 自分の時計の中からも終えられる
            });
            for (int i = 0; i < 6; i++) v.frame(i * 16, i == 0);
            assertEquals(3, ticks[0], "終えると止まる");
            assertEquals(List.of(), errors);
            assertTrue(s.isDisposed() && m.isDisposed() && p.isDisposed());
            assertFalse(inPanel.isConnected(), "板の要素も片付ける");
            assertNull(window(v).getScene());
            assertNull(second(v).getScene());
            assertEquals(0xFF000000, px(v, 50, 50));
            s.dispose();
            assertThrows(IllegalStateException.class, s::createGroup);
            assertThrows(IllegalStateException.class, () -> s.setBackground(0));
            assertThrows(IllegalStateException.class, () -> window(v).setScene(s));
        }
    }

    @Test
    void replacingTheDocumentEndsItsScenes() {
        try (View v = view(TWO)) {
            Scene s = scene(v);
            Viewport3D old = window(v);
            int[] ticks = {0};
            s.setAnimationLoop(t -> ticks[0]++);
            v.frame(0, true);
            v.frame(16, false);
            v.load(EMPTY);
            int before = ticks[0];
            v.frame(32, true);
            v.frame(48, true);
            assertEquals(before, ticks[0]);
            assertTrue(s.isDisposed());
            assertNull(old.getScene());
            assertNotSame(old, window(v));
            flat(scene(v), 2, 0xFF0000);
            v.frame(64, false);
            assertEquals(0xFFFF0000, px(v, 50, 50));
        }
    }

    @Test
    void scenesAndViewportsOfAnotherViewAreRejected() {
        try (View v = view(TWO); View o = view(TWO)) {
            assertThrows(IllegalArgumentException.class, () -> window(v).setScene(scene(o)));
            assertThrows(IllegalArgumentException.class, () -> window(v).setSampleCount(0));
            window(v).setSampleCount(4);
        }
    }

    /** HTML を渡さないビューの空の文書でも、世界を作って窓を足せる。 */
    @Test
    void aViewWithoutHtmlCanStillMountAViewport() {
        try (View v = BulixEngine.builder().build().createView().size(50, 50).extension(OfficialExtensions.scene3d()).build()) {
            Scene s = api(v).createScene();
            Viewport3D w = api(v).mount(v.window().getDocument().getBody());
            w.setScene(s);
            v.frame(0, true);
            assertSame(s, w.getScene());
            assertSame(v.window().getDocument().getBody(), w.getElement().getParentNode());
        }
    }
}
