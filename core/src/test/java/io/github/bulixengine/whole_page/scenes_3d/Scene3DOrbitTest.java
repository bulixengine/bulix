package io.github.bulixengine.whole_page.scenes_3d;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.scene3d.ViewportState;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraOrbit;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraSpec;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import org.junit.jupiter.api.Test;

/** X3-3: {@code <viewport-3d>} のカメラをドラッグで回し、ホイールで寄せる（純粋なカメラ計算と、実際の入力経路）。 */
class Scene3DOrbitTest {

    private static CameraSpec cam() {
        CameraSpec c = new CameraSpec();
        c.lookAt(0, 0, 5, 0, 0, 0, 0, 1, 0);
        return c;
    }

    private static float dist(CameraSpec c) {
        float x = c.eyeX() - c.targetX(), y = c.eyeY() - c.targetY(), z = c.eyeZ() - c.targetZ();
        return (float) Math.sqrt(x * x + y * y + z * z);
    }

    // ------------------------------------------------------------------ カメラ計算

    @Test
    void orbitingKeepsTheDistanceAndTheTarget() {
        CameraSpec c = cam();
        CameraOrbit.orbit(c, 0.7f, 0.3f);
        assertEquals(5f, dist(c), 1e-4f);
        assertEquals(0f, c.targetX(), 0f);
        assertEquals(0f, c.targetY(), 0f);
        assertEquals(0f, c.targetZ(), 0f);
    }

    @Test
    void aPositiveYawMovesTheCameraTowardPlusXAndAPositivePitchUp() {
        CameraSpec a = cam();
        CameraOrbit.orbit(a, (float) Math.toRadians(90), 0f);
        assertEquals(5f, a.eyeX(), 1e-4f);
        assertEquals(0f, a.eyeZ(), 1e-4f);
        CameraSpec b = cam();
        CameraOrbit.orbit(b, 0f, (float) Math.toRadians(30));
        assertEquals(2.5f, b.eyeY(), 1e-4f);
        assertEquals(0f, b.eyeX(), 1e-4f);
    }

    @Test
    void pitchStopsShortOfTheVerticalSoTheViewNeverFlips() {
        CameraSpec c = cam();
        CameraOrbit.orbit(c, 0f, 10f);
        assertTrue(c.eyeY() < 5f && c.eyeY() > 4.9f, "真上の手前で止まる: " + c.eyeY());
        CameraOrbit.orbit(c, 0f, -20f);
        assertTrue(c.eyeY() > -5f && c.eyeY() < -4.9f);
    }

    @Test
    void zoomScalesTheDistanceWithinTheLimits() {
        CameraSpec c = cam();
        CameraOrbit.zoom(c, 0.5f);
        assertEquals(2.5f, dist(c), 1e-4f);
        CameraOrbit.zoom(c, 1e-9f);
        assertEquals(CameraOrbit.MIN_DISTANCE, dist(c), 1e-5f);
        CameraOrbit.zoom(c, 1e12f);
        assertEquals(CameraOrbit.MAX_DISTANCE, dist(c), 1f);
        float before = dist(c);
        CameraOrbit.zoom(c, 0f);
        CameraOrbit.zoom(c, Float.NaN);
        CameraOrbit.zoom(c, -2f);
        assertEquals(before, dist(c), 0f, "不正な倍率は無視");
    }

    // ------------------------------------------------------------------ 入力

    private static final String HTML = "<html><body style='margin:0'>"
            + "<viewport-3d id='s' style='position:absolute;left:100px;top:50px;width:200px;height:100px'></viewport-3d>"
            + "<button id='b' style='position:absolute;left:10px;top:10px;width:60px;height:30px'>x</button>"
            + "</body></html>";

    private static StandaloneHost view(boolean orbit) {
        StandaloneHost v = new StandaloneHost(HTML, 400, 300, FontResolver.FALLBACK);
        ViewportState s = TestScenes.viewport(v, "s");
        s.camera().lookAt(0, 0, 6, 0, 0, 0, 0, 1, 0);
        s.orbitControls(orbit);
        v.frame(1000, new NullBackend(), true);
        return v;
    }

    private static final class NullBackend implements io.github.bulixengine.core.l4_paint.RenderBackend {
        @Override public void render(io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame frame) { }
        @Override public io.github.bulixengine.core.l1_base.raster.Pixmap pixmap() { throw new UnsupportedOperationException(); }
        @Override public float devicePixelRatio() { return 1f; }
    }

    @Test
    void draggingInsideAnOrbitSceneTurnsTheCamera() {
        StandaloneHost v = view(true);
        ViewportState w = TestScenes.viewport(v, "s");
        assertEquals(6f, w.camera().eyeZ(), 1e-4f);
        v.mouseMove(200, 100);
        v.mouseButton(true, 0);
        v.mouseMove(250, 100); // 右へ 50 px
        v.mouseButton(false, 0);
        assertTrue(w.camera().eyeX() < -1f, "右へドラッグするとカメラは左へ回り込む: " + w.camera().eyeX());
        assertEquals(6f, Math.sqrt(w.camera().eyeX() * w.camera().eyeX() + w.camera().eyeZ() * w.camera().eyeZ()), 1e-3f, "距離は一定");
    }

    @Test
    void dragEndsWhenTheButtonIsReleased() {
        StandaloneHost v = view(true);
        ViewportState w = TestScenes.viewport(v, "s");
        v.mouseMove(200, 100);
        v.mouseButton(true, 0);
        v.mouseMove(220, 100);
        v.mouseButton(false, 0);
        float x = w.camera().eyeX();
        v.mouseMove(260, 100); // 離した後の移動は回さない
        assertEquals(x, w.camera().eyeX(), 0f);
    }

    @Test
    void aSceneWithoutOrbitIgnoresDragAndWheel() {
        StandaloneHost v = view(false);
        ViewportState w = TestScenes.viewport(v, "s");
        v.mouseMove(200, 100);
        v.mouseButton(true, 0);
        v.mouseMove(260, 120);
        v.mouseButton(false, 0);
        assertEquals(0f, w.camera().eyeX(), 0f);
        assertEquals(6f, w.camera().eyeZ(), 1e-4f);
        v.scroll(0, 3);
        assertEquals(6f, w.camera().eyeZ(), 1e-4f);
    }

    @Test
    void aDragThatStartsOutsideTheSceneNeverTurnsIt() {
        StandaloneHost v = view(true);
        ViewportState w = TestScenes.viewport(v, "s");
        v.mouseMove(30, 25); // ボタンの上で押して
        v.mouseButton(true, 0);
        v.mouseMove(200, 100); // シーンの上へ引きずる
        v.mouseMove(260, 100);
        v.mouseButton(false, 0);
        assertEquals(0f, w.camera().eyeX(), 0f);
    }

    @Test
    void theWheelZoomsAnOrbitScene() {
        StandaloneHost v = view(true);
        ViewportState w = TestScenes.viewport(v, "s");
        v.mouseMove(200, 100);
        assertTrue(v.scroll(0, 2));
        assertEquals(6f * 0.81f, w.camera().eyeZ(), 1e-3f, "上へ 2 ノッチで 0.9² 倍へ近づく");
        v.scroll(0, -2);
        assertEquals(6f, w.camera().eyeZ(), 1e-3f);
    }

    @Test
    void anOrbitChangeMakesTheViewRedraw() {
        StandaloneHost v = view(true);
        assertFalse(v.frame(1016, new NullBackend(), false), "静止していれば描かない");
        v.mouseMove(200, 100);
        v.mouseButton(true, 0);
        v.mouseMove(230, 110);
        v.mouseButton(false, 0);
        assertTrue(v.needsFrame(), "回したら次のフレームが要る");
        assertTrue(v.frame(1032, new NullBackend(), false));
    }
}
