package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.scene.MotionCurve;
import com.nishiyu.enderframelib.core.paint.scene.MotionFrame;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;

import java.util.Map;

/**
 * テストの道具: 層ごとに決めた姿勢に止まる、property tree の動いている値（{@link MotionFrame}。M3d-5）を作る。曲線は時刻 0 から
 * {@link #ACTIVE_MS} の間「動いている」（カリングで飛ばさない節になる）が、値は渡した姿勢のまま変わらない。
 */
public final class TestMotion {
    /** 曲線が動いている間（時刻 0 からこの時刻の前まで）。 */
    public static final long ACTIVE_MS = 1000L;

    private TestMotion() { }

    /** 姿勢 {@code pose6 = {tx, ty, sx, sy, rotateDeg, skewDeg}} に止まる曲線（時刻 0 に始まり {@link #ACTIVE_MS} まで動いている）。 */
    public static MotionCurve constant(float[] pose6) {
        TestItem el = TestItem.builder("pose", ElementType.NODE).opacity(1f)
                .transform(pose6[0], pose6[1], pose6[2], pose6[3], pose6[4]).skew(pose6[5]).transition((int) ACTIVE_MS).build();
        float[] current = {1f, pose6[0], pose6[1], pose6[2], pose6[3], pose6[4], pose6[5]};
        return MotionCurve.retarget(el, current, el.color(), el.bgColor(), null, 0L, 0L);
    }

    /** 層ごとの姿勢 {@code poses}（層 → {@code {tx, ty, sx, sy, rotateDeg, skewDeg}}）の動いている値（層の節の錨の曲線）。 */
    public static MotionFrame poses(Map<SceneLayer, float[]> poses) {
        MotionFrame.Builder b = new MotionFrame.Builder();
        poses.forEach((layer, pose) -> b.add(layer.node.paintHandle(), layer.node.key(), constant(pose)));
        return b.build();
    }
}
