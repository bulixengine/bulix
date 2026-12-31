package io.github.bulixengine.core.l2_document.css.keyword_types;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.Easings;
import org.junit.jupiter.api.Test;

/**
 * 緩急の出力の範囲（BX-301。保つ層の動く範囲の見積もりに使う）: 導関数の根で求めた範囲が、{@link EasingFunction#apply} を細かく引いた値を
 * 全部覆い、余裕（1%）を除けば引いた極値に近い。行き過ぎない緩急は確保せずに同じ {@code {0, 1}} を返す。
 */
class EasingOutputRangeTest {
    private static final String[] OVERSHOOTS = {
            "cubic-bezier(.5,2.5,.5,1)", "cubic-bezier(.5,0,.5,-1.5)", "cubic-bezier(0.68,-0.55,0.265,1.55)",
            "cubic-bezier(.3,-.8,.7,1.8)", "cubic-bezier(0, 1.5, 1, 1.5)", "cubic-bezier(1, -0.4, 0, -0.4)", "CUBIC-BEZIER( .1 , 3 , .9 , 3 )",
            "linear(0, 1.4 30%, 0.9 60%, 1)", "linear(-0.5, 2, 1)", "linear(0, 3 50%, 0 50%, 1)",
    };

    @Test
    void theRangeCoversEverySampleAndIsTight() {
        for (String e : OVERSHOOTS) {
            float lo = 0f, hi = 1f;
            for (int i = 0; i <= 20_000; i++) {
                float y = Easings.of(e).apply(i / 20_000f);
                lo = Math.min(lo, y);
                hi = Math.max(hi, y);
            }
            float[] r = Easings.of(e).outputRange();
            assertTrue(r[0] <= lo + 1e-4f && r[1] >= hi - 1e-4f, e + ": " + r[0] + ".." + r[1] + " が引いた " + lo + ".." + hi + " を覆わない");
            float pad = 0.03f * (hi - lo) + 1e-3f;
            assertTrue(r[0] >= lo - pad && r[1] <= hi + pad, e + ": " + r[0] + ".." + r[1] + " が引いた " + lo + ".." + hi + " より広すぎる");
            assertTrue(r[0] < 0f || r[1] > 1f, e + " は行き過ぎる");
        }
    }

    @Test
    void curvesThatStayInsideShareOneUnitRange() {
        float[] unit = Easings.of((String) null).outputRange();
        assertArrayEquals(new float[]{0f, 1f}, unit);
        for (String e : new String[]{"ease", "linear", "ease-in-out", "steps(3, jump-both)", "step-start", "linear(0, 0.2, 1)", "cubic-bezier(.4,0,.2,1)", "cubic-bezier(1,1,0,0)",
                "cubic-bezier(oops)"}) {
            assertSame(unit, Easings.of(e).outputRange(), e);
        }
    }
}
