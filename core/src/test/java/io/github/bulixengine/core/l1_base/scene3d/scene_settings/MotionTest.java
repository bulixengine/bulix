package io.github.bulixengine.core.l1_base.scene3d.scene_settings;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.management.ThreadMXBean;
import io.github.bulixengine.core.l1_base.scene3d.animation.MotionAction;
import io.github.bulixengine.core.l1_base.scene3d.animation.MotionMixer;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DArena;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import java.lang.management.ManagementFactory;
import java.util.List;
import org.junit.jupiter.api.Test;

/** BX-213K: キーの補間（{@link MotionTrack}）と、動きの再生・混ぜ合わせ（{@link MotionMixer}・{@link MotionAction}）。 */
class MotionTest {
    private final Scene3DWorld w = new Scene3DWorld();
    private final int root = w.arena().allocateNode(), arm = w.arena().allocateNode(root);
    private final MotionMixer mixer = new MotionMixer(w, root);

    MotionTest() {
        w.arena().setName(arm, "arm");
        w.arena().setPosition(arm, 0, 5, 0);
    }

    private static MotionTrack slide(float from, float to, float seconds) {
        return new MotionTrack("arm", MotionPath.POSITION, new float[] {0, seconds}, new float[] {from, 0, 0, to, 0, 0}, MotionCurve.LINEAR);
    }

    private static MotionClip clip(MotionTrack... tracks) { return new MotionClip("", -1, List.of(tracks)); }

    private float x() { return w.arena().localTrs().get(arm * Scene3DArena.TRS_STRIDE + Scene3DArena.TRS_POS_X); }

    private float y() { return w.arena().localTrs().get(arm * Scene3DArena.TRS_STRIDE + Scene3DArena.TRS_POS_Y); }

    private static float[] at(MotionTrack t, float time) {
        float[] out = new float[4];
        t.sample(time, out);
        return out;
    }

    @Test
    void keysAreInterpolatedAndTheEndsHold() {
        float[] times = {1, 2, 4}, values = {0, 0, 0, 10, 0, 0, 20, 0, 0};
        MotionTrack line = new MotionTrack("", MotionPath.POSITION, times, values, MotionCurve.LINEAR);
        MotionTrack step = new MotionTrack("", MotionPath.POSITION, times, values, MotionCurve.STEP);
        times[0] = 100; // 渡した配列は写してある
        float[][] want = {{0, 0, 0}, {1, 0, 0}, {1.5f, 5, 0}, {2, 10, 10}, {3, 15, 10}, {4, 20, 20}, {9, 20, 20}};
        for (float[] c : want) {
            assertEquals(c[1], at(line, c[0])[0], 1e-5, "直線 " + c[0]);
            assertEquals(c[2], at(step, c[0])[0], 1e-5, "段 " + c[0]);
        }
        // CUBICSPLINE（入る傾き・値・出る傾き）: 3 次式 x(t) = t^3 はそのまま出る
        MotionTrack cubic = new MotionTrack("", MotionPath.POSITION, new float[] {0, 2},
                new float[] {0, 0, 0, 0, 0, 0, 0, 0, 0, 12, 0, 0, 8, 0, 0, 0, 0, 0}, MotionCurve.CUBIC);
        for (float t = 0; t <= 2; t += 0.25f) assertEquals(t * t * t, at(cubic, t)[0], 1e-5, "3 次 " + t);
    }

    @Test
    void rotationsTakeTheShortestArcAtAnEvenSpeed() {
        float s = (float) Math.sin(Math.toRadians(50)), c = (float) Math.cos(Math.toRadians(50));
        for (float sign : new float[] {1, -1}) { // q と -q は同じ向き
            MotionTrack t = new MotionTrack("", MotionPath.ROTATION, new float[] {0, 1}, new float[] {0, 0, 0, 1, 0, 0, sign * s, sign * c}, MotionCurve.LINEAR);
            for (float u = 0; u <= 1; u += 0.125f) {
                float[] q = at(t, u);
                double angle = Math.toDegrees(2 * Math.atan2(Math.abs(q[2]), Math.abs(q[3])));
                assertEquals(100 * u, angle, 1e-2, "u=" + u + " 符号 " + sign);
            }
        }
    }

    @Test
    void badKeysAreRefused() {
        float[] xyz = new float[6];
        assertThrows(IllegalArgumentException.class, () -> new MotionTrack("", MotionPath.POSITION, new float[] {1, 0}, xyz, MotionCurve.LINEAR));
        assertThrows(IllegalArgumentException.class, () -> new MotionTrack("", MotionPath.POSITION, new float[] {0, Float.NaN}, xyz, MotionCurve.LINEAR));
        assertThrows(IllegalArgumentException.class, () -> new MotionTrack("", MotionPath.POSITION, new float[] {0}, xyz, MotionCurve.LINEAR));
        assertThrows(IllegalArgumentException.class, () -> new MotionTrack("", MotionPath.POSITION, new float[0], new float[0], MotionCurve.STEP));
        assertThrows(IllegalArgumentException.class, () -> new MotionTrack("", MotionPath.POSITION, new float[] {0, 1}, xyz, MotionCurve.CUBIC));
    }

    @Test
    void weightsBlendAndTheRestFillsWhatIsMissing() {
        MotionAction a = mixer.action(clip(slide(10, 10, 1))), b = mixer.action(clip(slide(20, 20, 1)));
        a.play();
        a.setWeight(0.25);
        mixer.update(0.1);
        assertEquals(2.5, x(), 1e-5, "足りない重みは動かす前の値");
        assertEquals(3.75, y(), 1e-5);
        a.setWeight(1);
        b.play();
        b.setWeight(3);
        mixer.update(0.1);
        assertEquals(17.5, x(), 1e-5, "合計で割る");
        a.stop();
        mixer.update(0.1);
        assertEquals(20, x(), 1e-5);
        b.stop();
        assertEquals(0, x(), 0, "最後の動きを止めると、動かす前へ戻る");
        assertEquals(5, y(), 0);
        assertSame(a, mixer.action(a.clip()));
    }

    @Test
    void loopsPingPongsAndFinishes() {
        MotionAction a = mixer.action(clip(slide(0, 10, 1)));
        a.play();
        double[] want = {4, 8, 2, 6};
        for (double v : want) {
            mixer.update(0.4);
            assertEquals(v, x(), 1e-4, "繰り返し");
        }
        a.reset();
        a.loopPingPong(Double.POSITIVE_INFINITY);
        for (double v : new double[] {4, 8, 8, 4, 0, 4}) {
            mixer.update(0.4);
            assertEquals(v, x(), 1e-4, "行き来");
        }
        a.reset();
        a.loopRepeat(2);
        a.setClampWhenFinished(true);
        for (int i = 0; i < 6; i++) mixer.update(0.4);
        assertEquals(10, x(), 1e-5, "2 回で終わり、最後の姿勢に留まる");
        assertFalse(a.isRunning());
        a.reset();
        a.loopOnce();
        a.setClampWhenFinished(false);
        mixer.update(0.5);
        assertEquals(5, x(), 1e-5);
        assertTrue(a.isRunning());
        mixer.update(0.6);
        assertEquals(0, x(), 0, "終わると動かす前へ戻る");
        assertEquals(5, y(), 0);
        a.reset();
        a.loopRepeat(Double.POSITIVE_INFINITY);
        a.setTimeScale(-1);
        mixer.update(0.25);
        assertEquals(7.5, x(), 1e-5, "逆向き");
    }

    @Test
    void crossFadeMovesFromOneToTheOther() {
        MotionAction a = mixer.action(clip(slide(10, 10, 1))), b = mixer.action(clip(slide(20, 20, 1)));
        a.play();
        mixer.update(0.1);
        b.play();
        a.fade(false, 1);
        b.fade(true, 1);
        assertEquals(10, x(), 1e-5);
        for (int i = 1; i <= 4; i++) {
            mixer.update(0.25);
            assertEquals(10 + 2.5 * i, x(), 1e-4);
        }
        assertEquals(0, a.effectiveWeight());
        assertEquals(1, b.effectiveWeight(), 1e-9);
    }

    @Test
    void onlyRealMovementAsksForANewPictureAndNothingIsAllocated() {
        int[] asked = {0};
        w.onChange(() -> asked[0]++);
        MotionAction a = mixer.action(clip(slide(0, 10, 1)));
        a.play();
        for (int i = 0; i < 5; i++) {
            w.snapshot();
            mixer.update(0.01);
        }
        assertEquals(5, asked[0], "動いているフレームごとに 1 回");
        a.setPaused(true);
        mixer.update(0.01);
        w.snapshot();
        asked[0] = 0;
        for (int i = 0; i < 5; i++) mixer.update(0.01);
        assertEquals(0, asked[0], "止まっている間は描き直しを頼まない");
        a.setPaused(false);

        ThreadMXBean mx = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long id = Thread.currentThread().threadId();
        for (int i = 0; i < 20_000; i++) mixer.update(0.003);
        long t0 = mx.getThreadAllocatedBytes(id);
        for (int i = 0; i < 5_000; i++) mixer.update(0.003);
        long bytes = mx.getThreadAllocatedBytes(id) - t0;
        assertTrue(bytes < 5_000, "5,000 回で " + bytes + " B");
    }

    @Test
    void removedAndUnknownNodesAreSkipped() {
        MotionTrack ghost = new MotionTrack("ghost", MotionPath.SCALE, new float[] {0}, new float[] {2, 2, 2}, MotionCurve.STEP);
        MotionAction a = mixer.action(clip(slide(0, 10, 1), ghost));
        a.play();
        mixer.update(0.5);
        assertEquals(5, x(), 1e-5);
        w.arena().freeNode(arm);
        int other = w.arena().allocateNode(root);
        assertEquals(arm, other, "番号は使い回される");
        mixer.update(0.1);
        assertEquals(0, x(), 0, "別の物は動かさない");
        a.stop();
        assertEquals(0, y(), 0);
    }
}
