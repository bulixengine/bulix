package io.github.bulixengine.core.l2_document.css.computed_style;

import io.github.bulixengine.core.l2_document.css.at_rule_types.MotionList;

/** 値の群 {@link VisualStyle} が補間を宣言しているか（{@code animation}・{@code transition}）を、その群だけから決める純粋関数。 */
public final class DeclaredMotion {
    private DeclaredMotion() {}
    /** 合わせた長さを持ち得る {@code transition-*} を宣言しているか（長さか遅れの列がある）。 */
    public static boolean transitions(VisualStyle v) {
        return v.transitionDuration != null || v.transitionDelay != null;
    }

    /** 宣言した組のどれかが遷移を始め得るか（{@code none}・長さと遅れの和が 0 以下の組だけなら偽）。 */
    public static boolean mayTransition(VisualStyle v) {
        if (!transitions(v)) return false;
        MotionList names = v.transitionProperty;
        for (int i = 0, n = names == null ? 1 : names.size(); i < n; i++) {
            if (Math.max(0, MotionList.milliseconds(v.transitionDuration, i)) + (long) MotionList.milliseconds(v.transitionDelay, i) > 0
                    && !"none".equals(MotionList.property(names, i))) return true;
        }
        return false;
    }

    /** {@code animation-name} が {@code none} でない名前を挙げるか。 */
    public static boolean animations(VisualStyle v) {
        MotionList names = v.animationName;
        for (int i = 0, n = names == null ? 0 : names.size(); i < n; i++) if (MotionList.name(names, i) != null) return true;
        return false;
    }
}
