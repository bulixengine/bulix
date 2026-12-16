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
 * テストの道具: 描く項目の値の列から曲線（{@link MotionCurve}）を作って引く。曲線の数式（遷移の途中の値・キーフレームの回数・向き・
 * {@code fill-mode}）を、文書を組まずに項目の値だけで確かめるために使う。
 *
 * <p>同じ ID の項目を初めて渡した時刻にキーフレームを始め、次に渡した項目の値が前と違えば、その時刻に前の値から遷移を始める。本体の補間は
 * スタイルの解決の段の新旧のスタイルから始まる（{@code StyleMotion}。M3d-6）ので、本体の始まり方の検査にはビュー（{@code StandaloneHost}）を使う。</p>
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

    /** 項目の {@code transition-property} の写し（カンマ区切りの名前。null は全部）をチャネルのビットにする（{@code none} は 0）。 */
    private static int mask(String names) {
        if (names == null || names.isBlank()) return MotionCurve.ALL_CHANNELS;
        int m = 0;
        for (String n : names.split(",")) {
            String p = n.trim().toLowerCase(java.util.Locale.ROOT);
            if (p.equals("none")) return 0;
            if (p.equals("all")) return MotionCurve.ALL_CHANNELS;
            m |= com.nishiyu.enderframelib.core.css.PropertyRegistry.motionChannel(p);
        }
        return m;
    }

    /** 項目 {@code el} の時刻 {@code now} の値（必要なら曲線を始める・替える）。 */
    public AnimatedValues valuesAt(PaintItem el, long now) {
        String id = el.id() != null ? el.id() : "";
        State st = states.get(id);
        MotionCurve.Values target = valuesOf(el);
        AnimationSpec spec = el.animDef() != null ? el.animDef() : AnimationSpec.NONE;
        if (st == null) {
            st = new State(MotionCurve.of(null, target, now, 0, 0, 0, null, timingOf(spec), spec, now), target, spec);
            states.put(id, st);
        } else if (!st.target.same(target) || !st.spec.equals(spec)) {
            MotionCurve cur = st.curve;
            MotionCurve.Values current = cur != null ? cur.valuesAt(now) : st.target;
            long animStart = cur != null && st.spec.equals(spec) ? cur.animStartTime() : now;
            st = new State(MotionCurve.of(current, target, now, el.transitionDuration(), el.transitionDelayMs(),
                    mask(el.transitionProperty()), el.transitionEasing(), timingOf(spec), spec, animStart), target, spec);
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
