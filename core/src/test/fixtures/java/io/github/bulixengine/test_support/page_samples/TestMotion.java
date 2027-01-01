package io.github.bulixengine.test_support.page_samples;

import io.github.bulixengine.core.l2_document.css.animation.MotionCurve;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.MotionFrame;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.Transform2D;

import java.util.Arrays;
import java.util.Map;

/**
 * テストの道具: 層ごとに決めた姿勢に止まる、property tree の動いている値（{@link MotionFrame}。BX-281・BX-282）を作る。曲線は時刻 0 から
 * {@link #ACTIVE_MS} の間「動いている」（遅延の間。カリングで飛ばさない節になる）が、値は渡した姿勢のまま変わらない。
 */
public final class TestMotion {
    /** 曲線が動いている間（時刻 0 からこの時刻の前まで）。 */
    public static final long ACTIVE_MS = 1000L;

    private TestMotion() { }

    private static MotionCurve.Values values(float tx, float ty, float sx, float sy, float rot, float skew) {
        return new MotionCurve.Values(1f, io.github.bulixengine.core.l2_document.css.animation.TransformValue.pose(tx, ty, sx, sy, rot, skew), 0, 0);
    }

    /**
     * 層 {@code layer} を姿勢 {@code pose6 = {tx, ty, sx, sy, rotateDeg, skewDeg}} に止める曲線: 層の静的な姿勢を目標、渡した姿勢を始点にし、
     * 遅延を {@link #ACTIVE_MS} にする（遅延の間は始点のまま）。
     */
    public static MotionCurve constant(SceneLayer layer, float[] pose6) {
        Transform2D tr = layer.transform();
        MotionCurve.Values target = tr == null ? values(0f, 0f, 1f, 1f, 0f, 0f) : values(tr.tx(), tr.ty(), tr.sx(), tr.sy(), tr.rotate(), tr.skew());
        MotionCurve.Values start = values(pose6[0], pose6[1], pose6[2], pose6[3], pose6[4], pose6[5]);
        return MotionCurve.of(start, target, 0L, 1, (int) ACTIVE_MS - 1, MotionCurve.ALL_CHANNELS,
                io.github.bulixengine.core.l2_document.css.keyword_types.EasingFunction.LINEAR, null, null, 0L);
    }

    /** 層ごとの姿勢 {@code poses}（層 → {@code {tx, ty, sx, sy, rotateDeg, skewDeg}}）の動いている値（層の節の曲線）。 */
    public static MotionFrame poses(Map<SceneLayer, float[]> poses) {
        int n = poses.size();
        Integer[] order = new Integer[n];
        int[] keys = new int[n];
        MotionCurve[] curves = new MotionCurve[n];
        int i = 0;
        for (var e : poses.entrySet()) {
            keys[i] = e.getKey().motionKey();
            curves[i] = constant(e.getKey(), e.getValue());
            order[i] = i;
            i++;
        }
        Arrays.sort(order, (a, b) -> Integer.compare(keys[a], keys[b]));
        int[] sk = new int[n];
        MotionCurve[] sc = new MotionCurve[n];
        for (int k = 0; k < n; k++) {
            sk[k] = keys[order[k]];
            sc[k] = curves[order[k]];
        }
        return MotionFrame.of(sk, sc, n);
    }
}
