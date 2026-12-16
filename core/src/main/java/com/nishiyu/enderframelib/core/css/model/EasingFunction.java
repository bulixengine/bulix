package com.nishiyu.enderframelib.core.css.model;


import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CSS のイージング関数（{@code transition-timing-function} / {@code animation-timing-function}）の型付きの値（M9-4 ③）。
 *
 * <p>{@code cubic-bezier(x1, y1, x2, y2)} の任意制御点と標準プリセット（{@code ease}, {@code linear}, {@code ease-in}, {@code ease-out},
 * {@code ease-in-out}）を読み、読めない指定は CSS の既定の {@code ease}（{@code cubic-bezier(0.25, 0.1, 0.25, 1.0)}）にする。値は
 * スタイルの側（{@code AnimationParser}）が 1 度だけ読み、補間の読み手（論理の側の {@code StyleAnimator}・描画の側の曲線）は制御点と出力の範囲を
 * 読むだけで指定の字句を読み直さない（以前は描画が文字列を受け取る {@code controlPoints(String)}・{@code outputRange(String)} を呼んだ）。</p>
 *
 * <p>等しさは指定の字句（{@link #text()}。CSSOM が返す綴り）で比べる（描く項目の比較が、同じ指定を変化と見ない）。</p>
 */
public final class EasingFunction {

    private static final Pattern CUBIC_BEZIER_PATTERN = Pattern.compile(
            "cubic-bezier\\(\\s*(-?[0-9.]+)\\s*,\\s*(-?[0-9.]+)\\s*,\\s*(-?[0-9.]+)\\s*,\\s*(-?[0-9.]+)\\s*\\)",
            Pattern.CASE_INSENSITIVE
    );

    /** 行き過ぎない緩急の出力の範囲（{@link #outputRange} が返す共有の値。書き換えない）。 */
    private static final float[] UNIT = {0f, 1f};

    /** CSS 既定のイージング関数 {@code ease}。 */
    public static final EasingFunction EASE = new EasingFunction("ease", new float[]{0.25f, 0.1f, 0.25f, 1.0f});
    /** {@code linear}。 */
    public static final EasingFunction LINEAR = new EasingFunction("linear", null);
    private static final EasingFunction EASE_IN = new EasingFunction("ease-in", new float[]{0.42f, 0.0f, 1.0f, 1.0f}),
            EASE_OUT = new EasingFunction("ease-out", new float[]{0.0f, 0.0f, 0.58f, 1.0f}),
            EASE_IN_OUT = new EasingFunction("ease-in-out", new float[]{0.42f, 0.0f, 0.58f, 1.0f});

    private final String text;
    /** 3 次ベジェの制御点 {@code {x1, y1, x2, y2}}（{@code linear} は null）。 */
    private final float[] points;
    /** 出力が {@code t} ∈ [0, 1] で取りうる範囲（{@link #outputRange}）。 */
    private final float[] range;

    private EasingFunction(String text, float[] points) {
        this.text = text;
        this.points = points;
        this.range = points == null ? UNIT : rangeOf(points[0], points[1], points[2], points[3]);
    }

    /**
     * 指定 {@code spec}（{@code null}・空は {@code ease}）を読む。キーワードは共有の値を返す。{@code cubic-bezier()} は制御点を読み、読めない指定は
     * 字句を保ったまま {@code ease} の曲線にする（CSSOM は書いた綴りを返す）。
     */
    public static EasingFunction of(String spec) {
        if (spec == null || spec.isBlank()) return EASE;
        String t = spec.trim();
        switch (t.toLowerCase(Locale.ROOT)) {
            case "ease": return t.equals("ease") ? EASE : new EasingFunction(t, EASE.points);
            case "linear": return t.equals("linear") ? LINEAR : new EasingFunction(t, null);
            case "ease-in": return t.equals("ease-in") ? EASE_IN : new EasingFunction(t, EASE_IN.points);
            case "ease-out": return t.equals("ease-out") ? EASE_OUT : new EasingFunction(t, EASE_OUT.points);
            case "ease-in-out": return t.equals("ease-in-out") ? EASE_IN_OUT : new EasingFunction(t, EASE_IN_OUT.points);
            default: break;
        }
        Matcher m = CUBIC_BEZIER_PATTERN.matcher(t);
        if (m.find()) {
            try {
                return new EasingFunction(t, new float[]{Float.parseFloat(m.group(1)), Float.parseFloat(m.group(2)),
                        Float.parseFloat(m.group(3)), Float.parseFloat(m.group(4))});
            } catch (NumberFormatException ignored) {
                // 下の ease
            }
        }
        return new EasingFunction(t, EASE.points);
    }

    /** 指定の字句（CSSOM の綴り）。 */
    public String text() {
        return text;
    }

    /** 進行度 {@code t}（0.0〜1.0）に緩急を掛けた出力。 */
    public float apply(float t) {
        if (t <= 0.0f) return 0.0f;
        if (t >= 1.0f) return 1.0f;
        return points == null ? t : cubicBezier(t, points[0], points[1], points[2], points[3]);
    }

    /**
     * 出力が {@code t} ∈ [0, 1] で取りうる範囲 {@code {lo ≤ 0, hi ≥ 1}}（{@code cubic-bezier} の y が 0〜1 を出る行き過ぎ。M3g-5）。行き過ぎない
     * 緩急は共有の {@code {0, 1}}（書き換えない）。作るときに 1 度だけ求めるので、毎フレーム呼んでよい。
     */
    public float[] outputRange() {
        return range;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof EasingFunction e && e.text.equals(text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }

    @Override
    public String toString() {
        return text;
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
