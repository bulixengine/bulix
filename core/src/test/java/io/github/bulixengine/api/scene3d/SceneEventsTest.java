package io.github.bulixengine.api.scene3d;

import static io.github.bulixengine.api.scene3d.SceneApiTest.EMPTY;
import static io.github.bulixengine.api.scene3d.SceneApiTest.box;
import static io.github.bulixengine.api.scene3d.SceneApiTest.scene;
import static io.github.bulixengine.api.scene3d.SceneApiTest.view;
import static io.github.bulixengine.api.scene3d.SceneApiTest.window;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.OfficialExtensions;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.scene3d.camera.PerspectiveCamera;
import io.github.bulixengine.api.scene3d.math.Vector3;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** BX-213A: 3D の物のイベント（当たり・泡立ち・文書への続き・停止・出入り・カメラを回すドラッグ）。 */
class SceneEventsTest {
    private final List<String> log = new ArrayList<>();

    private static void move(View v, double x, double y) { v.input().dispatch(HostInput.pointerMove(x, y)); }

    private static void click(View v, double x, double y) {
        move(v, x, y);
        v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
        v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
    }

    private Object3DListener log(String who) { return e -> log.add(who + ":" + e.getType()); }

    private List<String> drain() {
        List<String> out = List.copyOf(log);
        log.clear();
        return out;
    }

    @Test
    void aClickBubblesFromTheObjectToTheSceneToTheDocument() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            v.window().getDocument().getBody().addEventListener("click", e -> log.add("body"));
            window(v).getElement().addEventListener("click", e -> log.add("element")); // 物の受け手より先に足しても、後に呼ばれる
            Mesh m = box(s, 2, 0xFFFFFF);
            Group g = s.createGroup();
            s.add(g);
            g.add(m);
            Object3DEvent[] seen = {null};
            m.addEventListener("click", e -> {
                seen[0] = e;
                assertSame(m, e.getTarget());
                assertSame(m, e.getCurrentTarget());
                assertEquals(1, e.getIntersection().z(), 1e-4);
                assertEquals(50, e.getMouseEvent().getClientX());
                assertSame(window(v), e.getViewport());
                log.add("mesh");
            });
            g.addEventListener("click", e -> {
                assertSame(m, e.getTarget());
                assertSame(g, e.getCurrentTarget());
                log.add("group");
            });
            s.addEventListener("click", log("scene"));
            v.frame(0, true);
            click(v, 50, 50);
            assertEquals(List.of("mesh", "group", "scene:click", "element", "body"), drain());
            assertNotNull(seen[0]);
            click(v, 3, 3);
            assertEquals(List.of("element", "body"), drain(), "物の無い所は文書だけ");
        }
    }

    @Test
    void stopPropagationEndsTheWalkAndPreventDefaultReachesTheDomEvent() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            Mesh m = box(s, 2, 0xFFFFFF);
            s.addEventListener("click", log("scene"));
            window(v).getElement().addEventListener("click", e -> log.add("element"));
            m.addEventListener("click", e -> {
                e.stopPropagation();
                log.add("a");
            });
            m.addEventListener("click", log("b"));
            m.addEventListener("wheel", e -> {
                e.preventDefault();
                assertTrue(e.isDefaultPrevented() && e.getMouseEvent().isDefaultPrevented());
                log.add("wheel");
            });
            v.frame(0, true);
            click(v, 50, 50);
            assertEquals(List.of("a", "b:click"), drain());
            v.input().dispatch(HostInput.wheel(0, 1));
            assertEquals(List.of("wheel"), drain());
        }
    }

    @Test
    void listenersCanBeRemovedAndUnknownTypesAreRejected() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            Mesh m = box(s, 2, 0xFFFFFF);
            Object3DListener l = log("m");
            m.addEventListener("click", l);
            m.addEventListener("click", l);
            v.frame(0, true);
            click(v, 50, 50);
            assertEquals(List.of("m:click"), drain(), "同じ受け手は 1 度だけ");
            m.removeEventListener("click", l);
            click(v, 50, 50);
            assertEquals(List.of(), drain());
            m.addEventListener("pointerdown", l);
            m.addEventListener("pointerup", l);
            click(v, 50, 50);
            assertEquals(List.of("m:pointerdown", "m:pointerup"), drain());
            m.dispose();
            click(v, 50, 50);
            assertEquals(List.of(), drain());
            assertThrows(IllegalArgumentException.class, () -> s.addEventListener("keydown", l));
            assertThrows(IllegalArgumentException.class, () -> s.addEventListener("pointerenter", l), "場面の出入りは要素の受け手で足りる");
        }
    }

    @Test
    void enterAndLeaveFollowThePointerAndMovingObjects() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            Group g = s.createGroup();
            s.add(g);
            Mesh left = box(s, 1, 0xFFFFFF), right = box(s, 1, 0xFFFFFF);
            g.add(left);
            g.add(right);
            left.setPosition(-0.8, 0, 0);
            right.setPosition(0.8, 0, 0);
            v.frame(0, true);
            for (Object3D o : List.of(g, left, right)) {
                String who = o == g ? "g" : o == left ? "left" : "right";
                o.addEventListener("pointerenter", log(who));
                o.addEventListener("pointerleave", log(who));
            }
            double lx = 0, rx = 0; // 2 つの箱の真ん中の画素
            for (int x = 1; x < 100; x++) {
                Intersection h = window(v).pick(x, 50);
                if (h != null && h.object() == left && lx == 0) lx = x + 5;
                if (h != null && h.object() == right) rx = x - 5;
            }
            assertTrue(lx > 0 && rx > lx, lx + " " + rx);
            move(v, lx, 50);
            assertEquals(List.of("g:pointerenter", "left:pointerenter"), drain(), "外側から入る");
            move(v, lx + 1, 50);
            assertEquals(List.of(), drain());
            move(v, rx, 50);
            assertEquals(List.of("left:pointerleave", "right:pointerenter"), drain(), "共通の親は出入りしない");
            move(v, 2, 2);
            assertEquals(List.of("right:pointerleave", "g:pointerleave"), drain(), "内側から出る");

            v.frame(16, false);
            g.setPosition(0, 3, 0); // 物の方が動く
            move(v, lx, 50);
            assertEquals(List.of(), drain());
            g.setPosition(0, 0, 0);
            v.frame(32, false);
            assertEquals(List.of("g:pointerenter", "left:pointerenter"), drain(), "ポインタが止まっていても次のフレームで入る");
            left.setVisible(false);
            v.frame(48, false);
            assertEquals(List.of("left:pointerleave", "g:pointerleave"), drain());
            left.setVisible(true);
            v.frame(64, false);
            drain();
            v.input().dispatch(HostInput.pointerLeave());
            assertEquals(List.of("left:pointerleave", "g:pointerleave"), drain(), "ビューの外へ出た");
        }
    }

    @Test
    void aStillPointerOverAStillSceneDoesNotAskForFrames() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            Mesh m = box(s, 2, 0xFFFFFF);
            m.addEventListener("pointerenter", e -> m.getMaterial().setColor(0xFF0000));
            v.frame(0, true);
            move(v, 50, 50);
            assertEquals(0xFF0000, m.getMaterial().getColor());
            assertTrue(v.frame(16, false), "受け手が変えた色を描く");
            v.frame(32, false);
            assertFalse(v.frame(48, false));
            assertNotEquals(0, v.untilNextFrameMs());
        }
    }

    @Test
    void aDragThatOrbitsTheCameraIsNotAClick() {
        try (View v = view(EMPTY)) {
            Scene s = scene(v);
            Mesh m = box(s, 2, 0xFFFFFF);
            m.addEventListener("click", log("m"));
            window(v).setOrbitControls(true);
            PerspectiveCamera cam = s.createPerspectiveCamera(50, 0.1, 100);
            cam.setPosition(0, 0, 5);
            cam.lookAt(0, 0, 0);
            window(v).setCamera(cam);
            v.frame(0, true);
            click(v, 50, 50);
            assertEquals(List.of("m:click"), drain(), "動かさなければクリック");
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            move(v, 60, 50);
            move(v, 50, 50); // 元の点へ戻っても、引いた長さで見る
            move(v, 56, 50);
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            assertEquals(List.of(), drain());
            Vector3 at = cam.getPosition(new Vector3());
            assertNotEquals(0, at.x(), 1e-3, "カメラが回った");
            assertEquals(5, at.length(), 1e-4, "中心との距離は変わらない");
            click(v, 50, 50);
            assertEquals(List.of("m:click"), drain(), "次の押下は数え直す");
            v.input().dispatch(HostInput.wheel(0, 1));
            assertNotEquals(5, cam.getPosition(new Vector3()).length(), 1e-3, "ホイールで寄せる");
        }
    }

    @Test
    void aThrowingListenerIsReportedAndTheRestStillRun() {
        List<String> errors = new ArrayList<>();
        try (View v = BulixEngine.html(EMPTY).size(200, 130).extension(OfficialExtensions.scene3d())
                .onError(r -> errors.add(r.source() + " " + r.detail())).build()) {
            Scene s = scene(v);
            Mesh m = box(s, 2, 0xFFFFFF);
            for (String type : List.of("click", "pointerenter")) {
                m.addEventListener(type, e -> {
                    throw new IllegalStateException("x");
                });
                m.addEventListener(type, log("m"));
            }
            v.frame(0, true);
            click(v, 50, 50);
            assertEquals(List.of("m:pointerenter", "m:click"), drain());
            assertEquals(List.of("EVENT_LISTENER pointerenter", "EVENT_LISTENER click"), errors);
        }
    }
}
