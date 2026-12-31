package io.github.bulixengine.core.l2_document.css.keyword_types;

import java.util.Arrays;

/**
 * CSS のイージング関数（{@code transition-timing-function} / {@code animation-timing-function}）の型付きの値（BX-329 ③）。
 *
 * <p>曲線は 3 種類（CSS Easing 2）: 3 次ベジェ（{@code ease} ほかの語と {@code cubic-bezier()}）・段（{@code steps()}・{@code step-start}・
 * {@code step-end}）・折れ線（{@code linear}・{@code linear()}）。値はスタイルの側（{@code core.l2_document.css.property_values.transform_and_filter.Easings}）が字句の木から 1 度だけ読み、補間の
 * 読み手（論理の側の {@code StyleAnimator}・描画の側の曲線）は {@link #apply} と出力の範囲を読むだけで指定の字句を読み直さない。</p>
 *
 * <p>何が壊れていたか: 以前はこの型が正規表現で {@code cubic-bezier()} だけを読み、{@code steps()} と {@code linear()} を {@code ease} の曲線で
 * 進めた（BX-323B）。</p>
 *
 * <p>等しさは算出値の書き方（{@link #text()}。CSSOM が返す綴り）と曲線の値で比べる（描く項目の比較が、同じ指定を変化と見ない）。</p>
 */
public final class EasingFunction {

    /** {@code steps()} の跳ぶ位置（CSS Easing 2 §2.3）。{@code start}・{@code end} は {@code jump-start}・{@code jump-end}。 */
    public enum Jump { START, END, NONE, BOTH }

    /** 行き過ぎない緩急の出力の範囲（{@link #outputRange} が返す共有の値。書き換えない）。 */
    private static final float[] UNIT = {0f, 1f};
    /** 折れ線でない緩急の折れる点（{@link #knots}）。 */
    private static final float[] NO_KNOTS = {};
    /** 段の境目の判定の許容差（段の幅に対する比）。進みは float の割り算なので、境目の時刻の進みがわずかに小さく出る。 */
    private static final double STEP_EPSILON = 1e-5;

    /** CSS 既定のイージング関数 {@code ease}。 */
    public static final EasingFunction EASE = bezier("ease", 0.25f, 0.1f, 0.25f, 1.0f);
    /** {@code linear}。 */
    public static final EasingFunction LINEAR = new EasingFunction("linear", null, null, 0, null, UNIT);
    public static final EasingFunction EASE_IN = bezier("ease-in", 0.42f, 0.0f, 1.0f, 1.0f),
            EASE_OUT = bezier("ease-out", 0.0f, 0.0f, 0.58f, 1.0f), EASE_IN_OUT = bezier("ease-in-out", 0.42f, 0.0f, 0.58f, 1.0f);

    private final String text;
    /** 3 次ベジェの制御点 {@code {x1, y1, x2, y2}}、折れ線の点の入力（昇順）。段と {@code linear} は null。 */
    private final float[] points;
    /** 折れ線の点の出力（{@link #points} と同じ数。折れ線でなければ null）。 */
    private final float[] outputs;
    /** 段の数（段でなければ 0）と跳ぶ位置。 */
    private final int steps;
    private final Jump jump;
    /** 出力が {@code t} ∈ [0, 1] で取りうる範囲（{@link #outputRange}）。 */
    private final float[] range;

    private EasingFunction(String text, float[] points, float[] outputs, int steps, Jump jump, float[] range) {
        this.text = text;
        this.points = points;
        this.outputs = outputs;
        this.steps = steps;
        this.jump = jump;
        this.range = range != null ? range : outputs != null ? piecewiseRange() : rangeOf(points[0], points[1], points[2], points[3]);
    }

    /** 3 次ベジェ {@code cubic-bezier(x1, y1, x2, y2)}（{@code text} は算出値の書き方）。 */
    public static EasingFunction bezier(String text, float x1, float y1, float x2, float y2) {
        return new EasingFunction(text, new float[]{x1, y1, x2, y2}, null, 0, null, null);
    }

    /** {@code count} 段の {@code steps()}（1 以上。{@code NONE} は 2 以上）。 */
    public static EasingFunction steps(String text, int count, Jump jump) {
        if (count < (jump == Jump.NONE ? 2 : 1)) throw new IllegalArgumentException("steps " + count + " " + jump);
        return new EasingFunction(text, null, null, count, jump, UNIT);
    }

    /** 折れ線 {@code linear()}: 点の入力 {@code inputs}（昇順。0〜1 を出てよい）と出力 {@code outputs}（同じ数。2 つ以上）。配列は渡した後に変えない。 */
    public static EasingFunction piecewise(String text, float[] inputs, float[] outputs) {
        if (inputs.length < 2 || inputs.length != outputs.length) throw new IllegalArgumentException("linear() は 2 点以上");
        return new EasingFunction(text, inputs, outputs, 0, null, null);
    }

    /** 算出値の書き方（CSSOM の綴り）。 */
    public String text() {
        return text;
    }

    /**
     * 進行度 {@code t}（0.0〜1.0）に緩急を掛けた出力。始まる前（遅れの間）の値は呼び手が決める（CSS Easing 2 の before flag。{@code steps(n, start)}
     * の {@code t = 0} は 1 段目に跳んだ値）。
     */
    public float apply(float t) {
        if (steps > 0) return stepped(t);
        if (outputs != null) return piecewiseAt(t);
        if (t <= 0.0f) return 0.0f;
        if (t >= 1.0f) return 1.0f;
        return points == null ? t : cubicBezier(t, points[0], points[1], points[2], points[3]);
    }

    /** 段の出力（CSS Easing 2 §2.3.1）。 */
    private float stepped(float t) {
        int jumps = jump == Jump.NONE ? steps - 1 : jump == Jump.BOTH ? steps + 1 : steps;
        int current = (int) Math.floor(t * (double) steps + STEP_EPSILON);
        if (jump == Jump.START || jump == Jump.BOTH) current++;
        return Math.clamp(current, 0, jumps) / (float) jumps;
    }

    /** 折れ線の出力（CSS Easing 2 §2.2.1）: 入力が {@code t} 以下の最後の点とその次の点を結ぶ直線（端の外は端の直線を延ばす）。 */
    private float piecewiseAt(float t) {
        int a = 0;
        while (a + 2 < points.length && points[a + 1] <= t) a++;
        float from = points[a], to = points[a + 1];
        if (from == to) return outputs[a + 1];
        // 最後の点から先: 最後の 2 点が同じ入力なら上で最後の出力、違えば直線を延ばす
        return outputs[a] + (outputs[a + 1] - outputs[a]) * ((t - from) / (to - from));
    }

    /**
     * 出力が {@code t} ∈ [0, 1] で取りうる範囲 {@code {lo ≤ 0, hi ≥ 1}}（{@code cubic-bezier} の y・{@code linear()} の出力が 0〜1 を出る行き過ぎ。
     * BX-301）。行き過ぎない緩急は共有の {@code {0, 1}}（書き換えない）。作るときに 1 度だけ求めるので、毎フレーム呼んでよい。
     */
    public float[] outputRange() {
        return range;
    }

    /**
     * 出力の傾きが折れる入力（{@code linear()} の点。滑らかな曲線と段は空。共有の配列で、書き換えない）。値の範囲を刻んで見積もる読み手が、
     * 刻みの間の尖った行き過ぎを落とさないように引く。
     */
    public float[] knots() {
        return outputs != null ? points : NO_KNOTS;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof EasingFunction e && e.text.equals(text) && e.steps == steps && e.jump == jump
                && Arrays.equals(e.points, points) && Arrays.equals(e.outputs, outputs);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }

    @Override
    public String toString() {
        return text;
    }

    /** 折れ線の [0, 1] の出力の範囲（中の点と両端の出力）。0〜1 を出なければ {@link #UNIT}。 */
    private float[] piecewiseRange() {
        float lo = Math.min(0f, Math.min(piecewiseAt(0f), piecewiseAt(1f))), hi = Math.max(1f, Math.max(piecewiseAt(0f), piecewiseAt(1f)));
        for (int i = 0; i < points.length; i++) {
            if (points[i] < 0f || points[i] > 1f) continue;
            lo = Math.min(lo, outputs[i]);
            hi = Math.max(hi, outputs[i]);
        }
        return lo == 0f && hi == 1f ? UNIT : new float[]{lo, hi};
    }

    /** 制御点の y が 0〜1 を出る曲線の出力の範囲（導関数の根で極値を求め、1% の余裕を足す）。出なければ {@link #UNIT}。 */
    private static float[] rangeOf(float x1, float y1, float x2, float y2) {
        if (y1 >= 0f && y1 <= 1f && y2 >= 0f && y2 <= 1f) return UNIT;
        float lo = 0f, hi = 1f;
        if (x1 < 0f || x1 > 1f || x2 < 0f || x2 > 1f) {
            // x が単調でない（仕様の外）: apply と同じ解き方で引く
            for (int i = 1; i < 64; i++) {
                float y = cubicBezier(i / 64f, x1, y1, x2, y2);
                if (Float.isFinite(y)) {
                    lo = Math.min(lo, y);
                    hi = Math.max(hi, y);
                }
            }
        } else {
            // y(u) = ((ay·u + by)·u + cy)·u の極値: y'(u) = 3ay·u² + 2by·u + cy = 0 の (0, 1) の根
            float cy = 3f * y1, by = 3f * (y2 - y1) - cy, ay = 1f - cy - by;
            double a = 3.0 * ay, b = 2.0 * by, c = cy;
            double r1 = Double.NaN, r2 = Double.NaN;
            if (Math.abs(a) < 1e-9) {
                if (Math.abs(b) > 1e-12) r1 = -c / b;
            } else {
                double disc = b * b - 4 * a * c;
                if (disc >= 0) {
                    double sq = Math.sqrt(disc);
                    r1 = (-b - sq) / (2 * a);
                    r2 = (-b + sq) / (2 * a);
                }
            }
            for (double r : new double[]{r1, r2}) {
                if (!(r > 0 && r < 1)) continue;
                float y = sampleCurve(ay, by, cy, (float) r);
                lo = Math.min(lo, y);
                hi = Math.max(hi, y);
            }
        }
        float pad = 0.01f * (hi - lo);
        return new float[]{lo < 0f ? lo - pad : 0f, hi > 1f ? hi + pad : 1f};
    }

    /**
     * 3 次ベジェ曲線 P0=(0,0), P1=(x1,y1), P2=(x2,y2), P3=(1,1) について、
     * X(u) = x となるパラメータ u を Newton-Raphson 法＋二分法で解き、Y(u) を返す。
     */
    public static float cubicBezier(float x, float x1, float y1, float x2, float y2) {
        if (x <= 0.0f) return 0.0f;
        if (x >= 1.0f) return 1.0f;
        if (x1 == y1 && x2 == y2) return x;

        float cx = 3.0f * x1;
        float bx = 3.0f * (x2 - x1) - cx;
        float ax = 1.0f - cx - bx;

        float cy = 3.0f * y1;
        float by = 3.0f * (y2 - y1) - cy;
        float ay = 1.0f - cy - by;

        // 1. Newton-Raphson 法で u を高速に求める
        float u = x;
        for (int i = 0; i < 8; i++) {
            float xEst = sampleCurve(ax, bx, cx, u) - x;
            if (Math.abs(xEst) < 1e-6f) {
                return sampleCurve(ay, by, cy, u);
            }
            float d = sampleCurveDerivative(ax, bx, cx, u);
            if (Math.abs(d) < 1e-6f) break;
            u -= xEst / d;
        }

        // 2. 導関数が 0 に近い領域では二分法にフォールバックして確実に収束させる
        float u0 = 0.0f;
        float u1 = 1.0f;
        u = Math.clamp(u, 0.0f, 1.0f);
        for (int i = 0; i < 12; i++) {
            float xEst = sampleCurve(ax, bx, cx, u);
            if (Math.abs(xEst - x) < 1e-6f) break;
            if (x > xEst) {
                u0 = u;
            } else {
                u1 = u;
            }
            u = (u0 + u1) * 0.5f;
        }

        return sampleCurve(ay, by, cy, u);
    }

    private static float sampleCurve(float a, float b, float c, float u) {
        return ((a * u + b) * u + c) * u;
    }

    private static float sampleCurveDerivative(float a, float b, float c, float u) {
        return (3.0f * a * u + 2.0f * b) * u + c;
    }
}
