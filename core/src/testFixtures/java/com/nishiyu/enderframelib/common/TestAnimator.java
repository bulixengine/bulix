package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.css.AnimationTiming;
import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.paint.AnimatedValues;
import com.nishiyu.enderframelib.core.paint.model.PaintItem;
import com.nishiyu.enderframelib.core.paint.model.TransformValue;
import com.nishiyu.enderframelib.core.paint.scene.MotionCurve;

import java.util.HashMap;
import java.util.Map;

/**
 * テストの道具: 描く項目の値の列から曲線（{@link MotionCurve}）を作って引く。キーフレームの数式（回数・向き・{@code fill-mode}・段の補間）を、
 * 文書を組まずに項目の値だけで確かめるために使う。
 *
 * <p>同じ ID の項目を初めて渡した時刻にキーフレームを始め、次に渡した項目の値が前と違えば目標へ移る（同じ定義のキーフレームは開始時刻を保つ）。
 * 遷移は扱わない: 遷移の時間・緩急・対象のプロパティは項目に載らず（M9-4 ③）、本体の曲線がスタイルの組（{@code TransitionStarts}）から持つので、
 * 遷移の検査はビュー（{@code StandaloneHost}）で行う。</p>
 */
public final class TestAnimator {
    private record State(MotionCurve curve, MotionCurve.Values target, AnimationSpec spec) { }

    private final Map<String, State> states = new HashMap<>();

    private static MotionCurve.Values valuesOf(PaintItem el) {
        return new MotionCurve.Values(el.opacity(), TransformValue.pose(el.translateX(), el.translateY(), el.scaleX(), el.scaleY(), el.rotate(),
                el.skew()), el.color(), el.bgColor());
    }

    private static AnimationTiming timingOf(AnimationSpec spec) {
        return spec == null || spec.isEmpty() ? null : new AnimationTiming("test", spec.durationMs(), spec.delayMs(), spec.iterationCount(),
                spec.direction(), spec.fillMode(), spec.easing());
    }

    /** 項目 {@code el} の時刻 {@code now} の値（必要なら曲線を始める・替える）。 */
    public AnimatedValues valuesAt(PaintItem el, long now) {
        String id = el.id() != null ? el.id() : "";
        State st = states.get(id);
        MotionCurve.Values target = valuesOf(el);
        AnimationSpec spec = el.animDef() != null ? el.animDef() : AnimationSpec.NONE;
        if (st == null || !st.target.same(target) || !st.spec.equals(spec)) {
            long animStart = st != null && st.curve != null && st.spec.equals(spec) ? st.curve.animStartTime() : now;
            st = new State(MotionCurve.of(null, target, now, 0, 0, 0, null, timingOf(spec), spec, animStart), target, spec);
            states.put(id, st);
        }
        AnimatedValues out = new AnimatedValues();
        if (st.curve != null) {
            st.curve.sample(now, el.opacity(), el.translateX(), el.translateY(), el.scaleX(), el.scaleY(), el.rotate(), el.skew(), el.color(),
                    el.bgColor(), el.width(), el.height(), spec, true, true, out);
        } else {
            out.set(el.opacity(), el.translateX(), el.translateY(), el.scaleX(), el.scaleY(), el.rotate(), el.skew(), el.color(), el.bgColor());
        }
        return out;
    }
}
